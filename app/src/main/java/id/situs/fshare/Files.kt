package id.situs.fshare

import java.io.IOException
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class Kind { IMAGE, VIDEO, AUDIO, PDF, TEXT, OTHER }

/** A file or a folder on the server. [previewType] is the type the server shows it as, null when it has no preview. */
data class SharedFile(
    val id: String, val name: String, val size: Long, val addedAt: Instant, val previewType: String?,
    /** the id of the folder it is in, null at the top */
    val folder: String? = null,
    val isFolder: Boolean = false,
    val inTrash: Boolean = false,
) {
    val kind: Kind
        get() = when {
            previewType == null -> Kind.OTHER
            previewType == "application/pdf" -> Kind.PDF
            else -> Kind.entries.find { previewType.startsWith(it.name.lowercase(Locale.ROOT) + "/") } ?: Kind.OTHER
        }

    /** the server has small pictures of these only; the one of a HEIC comes from the phone that sent it */
    val hasThumbnail get() = previewType in setOf("image/jpeg", "image/png", "image/heic")
}

fun parseFile(o: JSONObject) = SharedFile(
    o.getString("id"), o.getString("name"), o.getLong("size"), Instant.parse(o.getString("addedAt")), if (o.has("previewType")) o.getString("previewType") else null,
    if (o.has("folder")) o.getString("folder") else null, o.optBoolean("isFolder"), o.has("trashedAt"),
)

private fun parseFiles(list: JSONArray) = List(list.length()) { parseFile(list.getJSONObject(it)) }

/** What is in a place: [path] are the folders from the top down to it, [files] the newest first. With [tag] the server can tell that nothing changed. */
data class Listed(val path: List<SharedFile>, val folders: List<SharedFile>, val files: List<SharedFile>, val tag: String? = null)

fun parseListed(json: String, tag: String? = null): Listed = JSONObject(json).let { Listed(parseFiles(it.getJSONArray("path")), parseFiles(it.getJSONArray("folders")), parseFiles(it.getJSONArray("files")), tag) }

/** Whether a photo or video was taken with the camera or is a screenshot, from where it is kept. Everything else came from another app. */
fun isOwnPhoto(path: String): Boolean {
    val folders = path.lowercase(Locale.ROOT).split('/').dropLast(1)
    return "screenshots" in folders || folders.zipWithNext().any { it == "dcim" to "camera" }
}

/** Whether a sound is of a voice recorder, from where it is kept. Recorded phone calls are left out: the other person did not agree. */
fun isVoiceRecording(path: String): Boolean {
    val folders = path.lowercase(Locale.ROOT).split('/').dropLast(1)
    if (folders.any { it == "call" || it == "calls" || it == "call_rec" || it.startsWith("call record") }) return false
    return folders.any { it in setOf("recordings", "sound_recorder", "soundrecorder", "voice recorder", "voice recordings", "sound recordings") }
}

/** A row of the history: the name of a day, or a file. */
sealed interface Row {
    data class Day(val date: LocalDate, val label: String) : Row
    data class Item(val file: SharedFile) : Row
}

/** The history from the newest to the oldest, as the list draws it from the bottom up: the name of a day comes after its files. */
fun timeline(files: List<SharedFile>, query: String, today: LocalDate, zone: ZoneId, locale: Locale): List<Row> {
    val wanted = query.trim()
    return files.filter { it.name.contains(wanted, ignoreCase = true) }.groupBy { it.addedAt.atZone(zone).toLocalDate() }.flatMap { (date, group) ->
        val label = when (date) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
        }
        group.map { Row.Item(it) } + Row.Day(date, label)
    }
}

fun sizeLabel(bytes: Long, locale: Locale = Locale.getDefault()): String {
    var size = bytes.toDouble()
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var unit = 0
    while (size >= 1024 && unit < units.lastIndex) {
        size /= 1024
        unit++
    }
    return NumberFormat.getInstance(locale).apply { maximumFractionDigits = 1 }.format(size) + " " + units[unit]
}

fun durationLabel(millis: Long): String {
    val s = millis / 1000
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

private const val MAX_NAME = 512 // bytes, on the server

/** A name the server takes: no slashes or control characters, not empty and not too long (the end, with the extension, stays). */
fun uploadName(name: String?): String {
    val clean = name.orEmpty().map { if (it == '/' || it == '\\' || it.isISOControl()) '_' else it }.joinToString("").trim().ifEmpty { "Shared file" }
    if (clean.toByteArray().size <= MAX_NAME) return clean
    val end = clean.substringAfterLast('.', "").let { if (it.isEmpty() || it.length > 16) "" else ".$it" }
    var start = clean.dropLast(end.length)
    while ((start + end).toByteArray().size > MAX_NAME) start = start.dropLast(if (start.last().isLowSurrogate()) 2 else 1)
    return start + end
}

/** A name every Android folder takes. */
fun saveName(name: String) = name.map { if (it in "\\/:*?\"<>|" || it.isISOControl()) '_' else it }.joinToString("").trimStart('.').ifBlank { "file" }

const val DEFAULT_SERVER = "http://mf-asus.local:3004"

/** The same server from anywhere, through a Cloudflare Tunnel. Everything there needs a login, also the shared files. */
const val TUNNEL = "https://fshare.situs.id"

/** "mf-asus.local" or "http://192.168.1.5:3004/" as the start of every address; null when it is not one. Without a port it is 3004. */
fun serverAddress(text: String): String? {
    val typed = text.trim().trimEnd('/')
    val scheme = if (typed.startsWith("https://", ignoreCase = true)) "https" else "http"
    val rest = typed.substringAfter("://")
    val (host, port) = Regex("""([A-Za-z0-9.-]+|\[[0-9A-Fa-f:.]+])(?::([0-9]{1,5}))?""").matchEntire(rest)?.destructured ?: return null
    if (port.isNotEmpty() && port.toInt() !in 1..65535) return null
    return "$scheme://${host.lowercase(Locale.ROOT)}" + if (port.isNotEmpty()) ":$port" else if (scheme == "https" || "://" in typed) "" else ":3004"
}

/** "mf-asus" for http://mf-asus.local:3004; an IP address stays whole. */
fun serverName(address: String): String {
    val host = address.substringAfter("://").replace(Regex(":[0-9]+$"), "")
    return if (host.any { it.isLetter() } && !host.startsWith("[")) host.substringBefore('.') else host
}

/** Somebody in the photos. [face] is the address of a picture of them. */
data class Person(val id: String, val name: String, val count: Int, val face: String)

fun parsePeople(json: String): List<Person> = try {
    val list = JSONArray(json)
    List(list.length()) { i -> list.getJSONObject(i).let { Person(it.getString("id"), it.getString("name"), it.getInt("count"), it.getString("face")) } }
} catch (e: JSONException) {
    throw IOException("not a list of people", e)
}
