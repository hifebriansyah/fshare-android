package id.situs.fshare

import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What the server said about a request it refused. */
open class Refused(message: String, val status: Int = 0) : IOException(message)

/** Nobody is logged in, or the session has ended. */
class LoggedOut(message: String) : Refused(message, 401)

/** Cloudflare takes at most 100 MB in one request, so through the tunnel a bigger file goes in parts. */
private const val PART = 50L * 1024 * 1024

/** The fshare server (../fshare-web/src/main.rs). [base] is e.g. http://mf-asus.local:3004. With [private] it is about the files of the account. */
class Api(val base: String, val private: Boolean = false, private val token: String? = null) {
    private val space = if (private) "/me" else ""

    /** From outside also the shared files need a login. */
    val outside = base.startsWith("https://")
    val needsLogin = private || outside

    /** What Android's downloader and players have to send along. */
    val headers: Map<String, String> = if (needsLogin && token != null) mapOf("Authorization" to "Bearer $token") else emptyMap()

    fun fileUrl(id: String) = "$base$space/files/$id"
    fun previewUrl(id: String) = "$base$space/preview/$id"

    /** Changes the code of a login (see [SignIn]) for the token of a new session. */
    suspend fun token(code: String, verifier: String): String = request("/api/token") { conn ->
        conn.send("POST", JSONObject().put("code", code).put("verifier", verifier))
        conn.expect(200)
        try {
            JSONObject(conn.text()).getString("token")
        } catch (e: JSONException) {
            throw IOException("not a token", e)
        }
    }

    suspend fun logout(): Unit = request("/api/logout") { conn ->
        conn.requestMethod = "POST"
        conn.expect(204)
    }

    /** What is in a [place], or what has [search] in its name. Gives [known] back when nothing changed. */
    suspend fun items(place: Place, search: String, known: Listed?): Listed {
        val folder = place.folder
        val which = if (place.trash) "?trash=true" else if (place.person != null) "?person=${place.person}" else if (search.isNotEmpty()) "?search=" + Uri.encode(search) else if (folder != null) "?folder=$folder" else ""
        return request("$space/api/items$which", timeout = 9_000) { conn ->
            known?.tag?.let { conn.setRequestProperty("If-None-Match", it) }
            conn.expect(200, 304)
            if (known != null && conn.responseCode == 304) known
            else try {
                parseListed(conn.text(), conn.getHeaderField("ETag"))
            } catch (e: JSONException) {
                throw IOException("not a file list", e)
            }
        }
    }

    /** The ids of all folders and their paths. */
    suspend fun folders(): List<Pair<String, String>> = request("$space/api/folders") { conn ->
        conn.expect(200)
        val list = JSONArray(conn.text())
        List(list.length()) { i -> list.getJSONObject(i).let { it.getString("id") to it.getString("path") } }
    }

    suspend fun newFolder(name: String, folder: String?): Unit = request("$space/api/folders") { conn ->
        conn.send("POST", JSONObject().put("name", name).putOpt("folder", folder))
        conn.expect(201)
    }

    suspend fun rename(id: String, name: String) = change(id, JSONObject().put("name", name))
    suspend fun move(id: String, folder: String?) = change(id, JSONObject().put("folder", folder.orEmpty()))
    suspend fun putBack(id: String) = change(id, JSONObject().put("trashed", false))

    private suspend fun change(id: String, what: JSONObject): Unit = request("$space/api/files/$id") { conn ->
        conn.send("PATCH", what)
        conn.expect(200)
    }

    suspend fun trash(id: String) = delete("/api/files/$id")
    suspend fun deleteForGood(id: String) = delete("/api/trash/$id")
    suspend fun emptyTrash() = delete("/api/trash")

    private suspend fun delete(path: String): Unit = request(space + path, timeout = 60_000) { conn ->
        conn.requestMethod = "DELETE"
        // somebody else may have done it already
        if (conn.responseCode != 404) conn.expect(204)
    }

    /** Who was found in the photos, those with a name first. */
    suspend fun people(): List<Person> = request("$space/api/people") { conn ->
        conn.expect(200)
        parsePeople(conn.text())
    }

    /** Gives the id of the person: another one when the name was taken, because then the two became one. */
    suspend fun namePerson(id: String, name: String): String = request("$space/api/people/$id") { conn ->
        conn.send("PATCH", JSONObject().put("name", name))
        conn.expect(200)
        JSONObject(conn.text()).getString("id")
    }

    suspend fun face(person: Person): ByteArray = request(space + person.face) { conn ->
        conn.expect(200)
        conn.inputStream.use { it.readBytes() }
    }

    /** What is said in a recording, and whether that is all of it. The first time the server starts to write it down. */
    suspend fun transcript(id: String): Pair<String, Boolean> = request("$space/transcript/$id") { conn ->
        conn.expect(200)
        JSONObject(conn.text()).let { it.getString("text") to it.getBoolean("done") }
    }

    /** Which of these contents (their SHA-256) the server has already. */
    suspend fun known(hashes: Collection<String>): Set<String> = request("$space/api/known", timeout = 60_000) { conn ->
        conn.send("POST", JSONObject().put("sha256", JSONArray(hashes)))
        conn.expect(200)
        val list = JSONArray(conn.text())
        List(list.length()) { list.getString(it) }.toSet()
    }

    /** The small picture of a file that the server cannot read itself. */
    suspend fun sendThumbnail(id: String, jpeg: ByteArray): Unit = request("$space/thumbnail/$id") { conn ->
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "image/jpeg")
        conn.outputStream.use { it.write(jpeg) }
        conn.expect(204)
    }

    suspend fun thumbnail(id: String): ByteArray = request("$space/thumbnail/$id", timeout = 30_000) { conn ->
        conn.expect(200)
        conn.inputStream.use { it.readBytes() }
    }

    /** The start of a text file. */
    suspend fun text(id: String, max: Int): String = request("$space/preview/$id") { conn ->
        conn.setRequestProperty("Range", "bytes=0-${max - 1}")
        conn.expect(200, 206)
        String(conn.inputStream.use { it.readBytes() })
    }

    suspend fun save(id: String, to: File): Unit = request("$space/preview/$id") { conn ->
        conn.expect(200)
        to.parentFile?.mkdirs()
        conn.inputStream.use { from -> to.outputStream().use { from.copyTo(it) } }
    }

    /** [size] is -1 when it is not known. [to] says where it goes: folder, path, at and sha256, as the server knows them. [onProgress] gets the bytes sent so far, on another thread. */
    suspend fun upload(name: String, size: Long, content: InputStream, to: Map<String, String> = emptyMap(), onProgress: (Long) -> Unit = {}): SharedFile {
        val which = to + ("name" to name)
        if (!outside || size in 0..PART) return add(which) { it.sendContent(content, size, Long.MAX_VALUE, onProgress) }
        val id = UUID.randomUUID().toString().replace("-", "")
        var at = 0L
        while (size < 0 || at < size) {
            val length = if (size < 0) -1 else minOf(PART, size - at)
            val sent = request("$space/api/parts/$id?at=$at", timeout = 60_000) { conn ->
                conn.sendContent(content, length, PART) { onProgress(at + it) }.also { conn.expect(204) }
            }
            at += sent
            if (sent < PART) break
        }
        return add(which + mapOf("parts" to id, "size" to "$at")) { it.sendContent(ByteArrayInputStream(ByteArray(0)), 0, 0) {} }
    }

    private suspend fun add(which: Map<String, String>, send: (HttpURLConnection) -> Unit): SharedFile =
        request("$space/api/files?" + which.entries.joinToString("&") { "${it.key}=${Uri.encode(it.value)}" }, timeout = 90_000) { conn ->
            send(conn)
            conn.expect(201)
            parseFile(JSONObject(conn.text()))
        }

    /** Sends at most [max] bytes and gives how many it were. [size] is -1 when that is not known before. */
    private fun HttpURLConnection.sendContent(content: InputStream, size: Long, max: Long, onProgress: (Long) -> Unit): Long {
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Content-Type", "application/octet-stream")
        if (size >= 0) setFixedLengthStreamingMode(size) else setChunkedStreamingMode(0)
        var sent = 0L
        try {
            outputStream.use { out ->
                val buffer = ByteArray(64 * 1024)
                val end = if (size >= 0 && max != Long.MAX_VALUE) size else max
                while (sent < end) {
                    val n = content.read(buffer, 0, minOf(buffer.size.toLong(), end - sent).toInt())
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    sent += n
                    onProgress(sent)
                }
            }
        } catch (e: IOException) {
            // the server may have refused it before the end, and says why
            runCatching { expect(201, 204) }.exceptionOrNull()?.let { if (it is Refused) throw it }
            throw e
        }
        return sent
    }

    private fun HttpURLConnection.send(method: String, json: JSONObject) {
        requestMethod = method
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
        outputStream.use { it.write(json.toString().toByteArray()) }
    }

    private fun HttpURLConnection.text() = inputStream.bufferedReader().use { it.readText() }

    private fun HttpURLConnection.expect(vararg codes: Int) {
        if (responseCode in codes) return
        val text = errorStream?.bufferedReader()?.use { it.readText() }?.trim()
        val message = if (text.isNullOrEmpty() || text.length > 200) "The server answered $responseCode" else text
        throw if (responseCode == 401) LoggedOut(message) else Refused(message, responseCode)
    }

    /** Cancelling the coroutine closes the connection, which ends a read or a write that is waiting. */
    private suspend fun <T> request(path: String, timeout: Int = 15_000, use: (HttpURLConnection) -> T): T = withContext(Dispatchers.IO) {
        val conn = URL(base + path).openConnection() as HttpURLConnection
        conn.connectTimeout = timeout.coerceAtMost(15_000)
        conn.readTimeout = timeout
        conn.useCaches = false
        headers.forEach(conn::setRequestProperty)
        val closer = launch {
            try {
                awaitCancellation()
            } finally {
                conn.disconnect()
            }
        }
        try {
            use(conn)
        } catch (e: IOException) {
            ensureActive()
            throw e
        } finally {
            closer.cancel()
        }
    }
}
