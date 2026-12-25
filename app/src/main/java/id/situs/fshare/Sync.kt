package id.situs.fshare

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(Locale.ROOT, it) }

/** Copies the photos, videos and voice recordings of this phone to My files, one way: it never deletes or changes anything, here or there. */
class Sync(private val app: Application, private val settings: Settings) {
    private val scope = MainScope()
    private var job: Job? = null

    /** The one it is sending and how many there are, null when it is not sending. */
    var sending by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** How it went, or what it waits for. */
    var state by mutableStateOf("")
        private set
    var failed by mutableIntStateOf(0)
        private set

    val on get() = settings.sync && settings.token != null

    fun turn(on: Boolean) {
        settings.sync = on
        if (on) start(visible = true)
        else {
            stop()
            SyncJob.cancel(app)
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** Looks for what is new and sends it. While the app is [visible] a notification keeps it going after the app is left. */
    fun start(visible: Boolean): Job? {
        if (!on) return null
        SyncJob.schedule(app)
        job?.takeIf { it.isActive }?.let {
            if (visible && sending != null) UploadService.start(app, emptyList())
            return it
        }
        return scope.launch {
            try {
                state = run(visible)
            } catch (_: LoggedOut) {
                state = "Log in again to go on"
            } catch (e: Refused) {
                state = e.message.orEmpty()
            } catch (_: IOException) {
                state = "Waiting for the server"
            } finally {
                sending = null
            }
        }.also { job = it }
    }

    private suspend fun run(visible: Boolean): String {
        if (!mayRead(app)) return "Allow fshare to see your photos in the phone's settings"
        if (!onWifi()) return "Waiting for Wi-Fi"
        state = "Looking for new photos…"
        failed = 0
        val api = Api(settings.server, true, settings.token)
        // what this phone has sent to this account before
        val account = MessageDigest.getInstance("SHA-256").digest("${api.base} ${settings.token?.substringBefore('.')}".toByteArray())
        val log = File(app.filesDir, "synced-" + hex(account).take(16))
        val new = withContext(Dispatchers.IO) {
            val sent = if (log.exists()) log.readLines().toHashSet() else emptySet()
            media().filter { it.key !in sent }.sortedByDescending { it.taken }
        }
        var refusedInARow = 0
        var number = 0
        for (some in new.chunked(20)) {
            val hashes = withContext(Dispatchers.IO) { some.associateWith { ensureActive(); hash(it) } }
            val known = api.known(hashes.values.filterNotNull()).toMutableSet()
            for (item in some) {
                sending = ++number to new.size
                if (number == 1 && visible) UploadService.start(app, emptyList())
                if (!onWifi()) return "Waiting for Wi-Fi"
                val hash = hashes[item]
                if (hash == null) {
                    failed++
                    continue
                }
                if (hash !in known) try {
                    send(api, item, hash)
                    known += hash
                    refusedInARow = 0
                } catch (e: LoggedOut) {
                    throw e
                } catch (e: Refused) { // go on with the others, unless the server takes nothing at all
                    failed++
                    if (++refusedInARow == 3) throw e
                    continue
                }
                withContext(Dispatchers.IO) { log.appendText(item.key + "\n") }
            }
        }
        return if (failed == 0) "Everything is on the server" else "$failed could not be sent. It tries again later."
    }

    private suspend fun send(api: Api, item: Media, hash: String) {
        val month = MONTH.format(Instant.ofEpochMilli(item.taken).atZone(ZoneId.systemDefault()))
        val to = mapOf("path" to "${item.folder}/$month", "at" to Instant.ofEpochMilli(item.taken).toString(), "sha256" to hash)
        val file = withContext(Dispatchers.IO) { open(item).use { api.upload(uploadName(item.name), item.size, it, to) } }
        sendThumbnail(app, api, file, item.uri)
    }

    private fun open(item: Media): InputStream = app.contentResolver.openInputStream(original(item.uri)) ?: throw IOException("cannot open")

    /** Android takes out where a photo was made, unless the app may know and asks for it. */
    private fun original(uri: Uri): Uri {
        val may = Build.VERSION.SDK_INT >= 29 && ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= 29 && may && "/audio/" !in uri.path.orEmpty()) MediaStore.setRequireOriginal(uri) else uri
    }

    /** Null when it cannot be read, or is not as big as Android said: it is still being written. */
    private fun hash(item: Media): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        open(item).use { stream ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                size += n
            }
        }
        if (size == item.size) hex(digest.digest()) else null
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) { // no longer allowed, or another app's fault
        null
    }

    private class Media(val uri: Uri, val name: String, val size: Long, val taken: Long, val folder: String, val key: String)

    @SuppressLint("InlinedApi") // the columns are older than their names
    private fun media(): List<Media> {
        val found = mutableListOf<Media>()
        for ((collection, folder) in COLLECTIONS) {
            val columns = arrayOf(
                MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATA,
                if (folder == "Photos") MediaStore.MediaColumns.DATE_TAKEN else MediaStore.MediaColumns.DATE_ADDED,
            )
            app.contentResolver.query(collection, columns, null, null, null)?.use { row ->
                while (row.moveToNext()) {
                    val path = row.getString(4).orEmpty()
                    if (!(if (folder == "Photos") isOwnPhoto(path) else isVoiceRecording(path))) continue
                    val id = row.getLong(0)
                    val size = row.getLong(2)
                    val modified = row.getLong(3)
                    if (size <= 0) continue
                    val taken = (if (folder == "Photos") row.getLong(5) else 0).takeIf { it > 0 } ?: (modified * 1000)
                    found += Media(ContentUris.withAppendedId(collection, id), row.getString(1) ?: path.substringAfterLast('/'), size, taken, folder, "$id:$modified:$size")
                }
            }
        }
        return found
    }

    private fun onWifi(): Boolean {
        val networks = app.getSystemService(ConnectivityManager::class.java)
        return networks.getNetworkCapabilities(networks.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    companion object {
        private val MONTH = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT)
        internal val COLLECTIONS = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "Photos", MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "Photos", MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "Recordings",
        )

        /** What to ask for before it is turned on. */
        val PERMISSIONS = buildList {
            if (Build.VERSION.SDK_INT >= 33) addAll(listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
            else add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }.toTypedArray()

        /** All photos. With "Select photos" in Android 14 and later the app would only see a few, which looks like it works. */
        fun mayRead(context: Context) = ContextCompat.checkSelfPermission(context, PERMISSIONS[0]) == PackageManager.PERMISSION_GRANTED
    }
}

/** The server cannot read a HEIC, so the phone sends its small picture along. Nothing is lost without it. */
suspend fun sendThumbnail(context: Context, api: Api, file: SharedFile, uri: Uri) {
    if (file.previewType != "image/heic" || Build.VERSION.SDK_INT < 28) return
    try {
        val jpeg = withContext(Dispatchers.IO) {
            val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 640).coerceAtLeast(1))
            }
            ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
        }
        api.sendThumbnail(file.id, jpeg)
    } catch (_: IOException) {
    } catch (_: SecurityException) {
    }
}

/** Android starts it on Wi-Fi: soon after a new photo, and every hour for what was missed. Nothing stays running in between. */
class SyncJob : JobService() {
    private val scope = MainScope()

    override fun onStartJob(params: JobParameters): Boolean {
        val job = (application as FshareApp).sync.start(visible = false) ?: return false
        scope.launch {
            job.join()
            jobFinished(params, false)
            schedule(applicationContext)
        }
        return true
    }

    /** The time is up or the Wi-Fi is gone. What was sent is written down, so the next one goes on from there. */
    override fun onStopJob(params: JobParameters): Boolean {
        val sync = (application as FshareApp).sync
        scope.cancel()
        sync.stop()
        return true
    }

    companion object {
        private const val HOURLY = 1
        private const val NEW_PHOTO = 2

        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            val service = ComponentName(context, SyncJob::class.java)
            if (jobs.getPendingJob(HOURLY) == null) jobs.schedule(JobInfo.Builder(HOURLY, service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPeriodic(3_600_000).setPersisted(true).build())
            if (jobs.getPendingJob(NEW_PHOTO) == null) {
                val job = JobInfo.Builder(NEW_PHOTO, service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setTriggerContentUpdateDelay(10_000).setTriggerContentMaxDelay(120_000)
                for ((collection, _) in Sync.COLLECTIONS) job.addTriggerContentUri(JobInfo.TriggerContentUri(collection, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                jobs.schedule(job.build())
            }
        }

        fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancelAll()
    }
}
