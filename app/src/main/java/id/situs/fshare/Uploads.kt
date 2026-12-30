package id.situs.fshare

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FshareApp : Application() {
    val settings by lazy { Settings(this) }
    val uploads by lazy { Uploads(this, settings) }
    val sync by lazy { Sync(this, settings) }
}

/** Something to send: a file another app gave access to, or a piece of text. */
sealed interface Source {
    data class Content(val uri: Uri) : Source
    data class Text(val name: String, val text: String) : Source
}

/** [api] and [folder] are where it goes: what is shown may have changed when its turn comes. */
class Upload(val id: Int, val source: Source, val api: Api, val folder: String?, name: String) {
    var name by mutableStateOf(name)
    var started by mutableStateOf(false)
    var progress by mutableFloatStateOf(-1f) // -1 while the size is not known
    var error by mutableStateOf<String?>(null)
}

/** The files on their way to the server, one at a time. They belong to the app, not to a screen, so they go on when it is left. */
class Uploads(private val app: Application, private val settings: Settings) {
    private val scope = MainScope()
    private var last = 0
    private var job: Job? = null

    /** waiting, being sent, or failed; in the order they were chosen */
    val list = mutableStateListOf<Upload>()
    val waiting get() = list.filter { it.error == null }
    val finished = MutableSharedFlow<Pair<Api, SharedFile>>(extraBufferCapacity = 64)

    fun add(sources: List<Source>, folder: String?) {
        if (sources.isEmpty()) return
        val api = settings.api
        val added = sources.map { Upload(++last, it, api, folder, if (it is Source.Text) it.name else "Shared file") }
        list += added
        scope.launch { // the names, before it is their turn
            for (upload in added) if (upload.source is Source.Content) withContext(Dispatchers.IO) { nameOf(upload.source.uri) }?.let { upload.name = uploadName(it) }
        }
        UploadService.start(app, sources.mapNotNull { (it as? Source.Content)?.uri })
        if (job?.isActive != true) job = scope.launch {
            while (true) send(waiting.firstOrNull() ?: break)
        }
    }

    /** Takes a failed one off the list, or stops one that is waiting or being sent. */
    fun drop(upload: Upload) {
        list -= upload
        if (upload.started && upload.error == null) {
            job?.cancel()
            job = scope.launch { while (true) send(waiting.firstOrNull() ?: break) }
        }
        forget(upload)
    }

    private fun forget(upload: Upload) {
        (upload.source as? Source.Content)?.let { Camera.forget(app, it.uri) }
    }

    private suspend fun send(upload: Upload) {
        upload.started = true
        try {
            val file = withContext(Dispatchers.IO) {
                val (name, size, stream) = open(upload.source)
                upload.name = name
                val to = upload.folder?.let { mapOf("folder" to it) }.orEmpty()
                stream.use { content -> upload.api.upload(name, size, content, to) { if (size > 0) upload.progress = it.toFloat() / size } }
            }
            (upload.source as? Source.Content)?.let { sendThumbnail(app, upload.api, file, it.uri) }
            if (!upload.api.private) settings.sent += file.id
            finished.emit(upload.api to file)
            list -= upload
            forget(upload)
        } catch (e: Refused) {
            upload.error = e.message
        } catch (_: IOException) {
            upload.error = "Upload failed. Check the connection and try again."
        } catch (_: SecurityException) {
            upload.error = "The app this file came from no longer allows reading it."
        }
    }

    private fun open(source: Source): Triple<String, Long, InputStream> = when (source) {
        is Source.Text -> source.text.toByteArray().let { Triple(uploadName(source.name), it.size.toLong(), ByteArrayInputStream(it)) }
        is Source.Content -> {
            val file = app.contentResolver.openAssetFileDescriptor(source.uri, "r") ?: throw IOException("cannot open")
            Triple(uploadName(nameOf(source.uri)), file.length, file.createInputStream())
        }
    }

    /** Null when the other app does not say; whatever goes wrong in it must not stop this one. */
    private fun nameOf(uri: Uri): String? = try {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: RuntimeException) {
        null
    }
}

/** Keeps the app alive while something is being sent, and says so in a notification. */
class UploadService : Service() {
    private var scope: CoroutineScope? = null
    private var newest = 0

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        newest = startId
        val uploads = (application as FshareApp).uploads
        val sync = (application as FshareApp).sync
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        fun show() = ServiceCompat.startForeground(this, 1, notification(uploads.waiting, sync), type)
        show()
        if (scope == null) scope = MainScope().apply {
            launch {
                snapshotFlow { uploads.waiting.map { it.id to (it.progress * 100).toInt() } to sync.sending }.conflate().collect { (files, photos) ->
                    if (files.isEmpty() && photos == null) stopSelf(newest)
                    else show()
                    delay(500)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(waiting: List<Upload>, sync: Sync): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Uploads", NotificationManager.IMPORTANCE_LOW))
        val now = waiting.firstOrNull()
        val photos = sync.sending
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.logo).setColor(getColor(R.color.brand)).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .apply {
                if (now != null || photos == null) return@apply
                setContentTitle("Photo sync").setContentText("Sending ${photos.first} of ${photos.second}").setProgress(photos.second, photos.first, false)
                return build()
            }
            .setContentTitle(if (waiting.size > 1) "Uploading ${waiting.size} files" else "Uploading").setContentText(now?.name)
            .setProgress(100, ((now?.progress ?: 0f) * 100).toInt().coerceAtLeast(0), now == null || now.progress < 0).build()
    }

    /** Android 15 and later: after six hours in a day the service has to end. What is being sent goes on as long as the app lives. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "uploads"

        /** Access to a shared file ends with the screen that got it, unless it is passed on to the service. */
        fun start(context: Context, uris: List<Uri>) {
            val intent = Intent(context, UploadService::class.java)
            if (uris.isNotEmpty()) {
                val clip = ClipData.newRawUri(null, uris[0])
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).clipData = clip
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: SecurityException) { // an app that does not let its file be passed on
                ContextCompat.startForegroundService(context, Intent(context, UploadService::class.java))
            } catch (_: IllegalStateException) { // the app was left just now; it goes on as long as Android lets it
            }
        }
    }
}
