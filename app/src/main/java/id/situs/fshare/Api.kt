package id.situs.fshare

import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** What the server said about a request it refused. */
open class Refused(message: String) : IOException(message)

/** Nobody is logged in, or the session has ended. */
class LoggedOut(message: String) : Refused(message)

/** The fshare server (../fshare-web/src/main.rs). [base] is e.g. http://mf-asus.local:3004. With [private] it is about the files of the account. */
class Api(val base: String, val private: Boolean = false, private val token: String? = null) {
    private val space = if (private) "/me" else ""

    /** What Android's downloader and players have to send along. */
    val headers: Map<String, String> = if (private && token != null) mapOf("Authorization" to "Bearer $token") else emptyMap()

    fun fileUrl(id: String) = "$base$space/files/$id"
    fun previewUrl(id: String) = "$base$space/preview/$id"

    /** Gives the token of a new session. */
    suspend fun login(name: String, password: String): String = request("/api/login") { conn ->
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { it.write(JSONObject().put("name", name).put("password", password).toString().toByteArray()) }
        conn.expect(200)
        try {
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getString("token")
        } catch (e: JSONException) {
            throw IOException("not a token", e)
        }
    }

    suspend fun logout(): Unit = request("/api/logout") { conn ->
        conn.requestMethod = "POST"
        conn.expect(204)
    }

    suspend fun list(): List<SharedFile> = request("$space/api/files", timeout = 4_500) { conn ->
        conn.expect(200)
        try {
            parseFiles(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (e: JSONException) {
            throw IOException("not a file list", e)
        }
    }

    suspend fun remove(id: String): Unit = request("$space/api/files/$id") { conn ->
        conn.requestMethod = "DELETE"
        // somebody else may have removed it already
        if (conn.responseCode != 404) conn.expect(204)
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

    /** [size] is -1 when it is not known. [onProgress] gets the bytes sent so far, on another thread. */
    suspend fun upload(name: String, size: Long, content: InputStream, onProgress: (Long) -> Unit): SharedFile =
        request("$space/api/files?name=" + Uri.encode(name), timeout = 60_000) { conn ->
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            if (size >= 0) conn.setFixedLengthStreamingMode(size) else conn.setChunkedStreamingMode(0)
            try {
                conn.outputStream.use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        val n = content.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        sent += n
                        onProgress(sent)
                    }
                }
            } catch (e: IOException) {
                // the server may have refused it before the end, and says why
                runCatching { conn.expect(201) }.exceptionOrNull()?.let { if (it is Refused) throw it }
                throw e
            }
            conn.expect(201)
            parseFile(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
        }

    private fun HttpURLConnection.expect(vararg codes: Int) {
        if (responseCode in codes) return
        val text = errorStream?.bufferedReader()?.use { it.readText() }?.trim()
        val message = if (text.isNullOrEmpty() || text.length > 200) "The server answered $responseCode" else text
        throw if (responseCode == 401) LoggedOut(message) else Refused(message)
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
