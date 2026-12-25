package id.situs.fshare

import android.app.Application
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class FshareViewModel(private val app: Application) : AndroidViewModel(app) {
    private val settings = (app as FshareApp).settings
    val uploads = (app as FshareApp).uploads

    var api by mutableStateOf(settings.api)
        private set

    /** the files of the account are asked for, but nobody is logged in */
    val loggedOut get() = api.private && settings.token == null
    val sent get() = settings.sent

    /** newest first; null until the server has answered once */
    var files by mutableStateOf<List<SharedFile>?>(null)
        private set
    var online by mutableStateOf(false)
        private set

    /** the last try failed (at the start neither this nor [online] is true) */
    var failed by mutableStateOf(false)
        private set
    var query by mutableStateOf("")

    /** the file that is open in the viewer */
    var viewed by mutableStateOf<SharedFile?>(null)

    init {
        viewModelScope.launch {
            uploads.finished.collect { (to, file) ->
                if (to.private == api.private && to.base == api.base) files = listOf(file) + files.orEmpty().filter { it.id != file.id }
                refresh()
            }
        }
    }

    /** Asks for the list every five seconds, as long as it is not cancelled. */
    suspend fun watch() {
        while (true) {
            refresh()
            delay(5_000)
        }
    }

    private suspend fun refresh() {
        if (loggedOut) return
        val api = api
        try {
            val sentBefore = settings.sent
            val list = api.list()
            if (api !== this.api) return
            if (list != files) files = list
            online = true
            failed = false
            // files that are gone are forgotten; an upload that finished meanwhile may not be in this list yet
            if (!api.private) {
                val ids = list.mapTo(HashSet()) { it.id }
                settings.sent = settings.sent.filterTo(HashSet()) { it in ids || it !in sentBefore }
            }
        } catch (_: LoggedOut) {
            if (api !== this.api) return
            settings.token = null
            restart()
        } catch (_: IOException) {
            if (api !== this.api) return
            online = false
            failed = true
        }
    }

    fun changeServer(address: String) {
        if (address == settings.server) return
        settings.server = address
        restart()
    }

    fun show(private: Boolean) {
        if (private == settings.private) return
        settings.private = private
        query = ""
        restart()
    }

    /** Null when it worked, else what went wrong. */
    suspend fun login(name: String, password: String): String? = try {
        val token = Api(settings.server).login(name, password)
        settings.token = token
        restart()
        null
    } catch (e: Refused) {
        e.message
    } catch (_: IOException) {
        "Could not reach the server. Try again."
    }

    fun logout() {
        val old = api
        settings.token = null
        restart()
        viewModelScope.launch {
            try {
                old.logout()
            } catch (_: LoggedOut) { // it had ended already
            } catch (_: IOException) {
                toast("Logged out on this phone. The server could not be told.")
            }
        }
    }

    /** Another server, account or space: everything on the screen is of the old one. */
    private fun restart() {
        api = settings.api
        files = null
        viewed = null
        online = false
        failed = false
        viewModelScope.launch { refresh() }
    }

    fun send(uris: List<Uri>) {
        query = ""
        uploads.add(uris.map { Source.Content(it) })
    }

    /** What another app shared: files, or text, which is sent as a text file. */
    fun receive(intent: Intent) {
        // only files that the other app really opened for us, never a path in this phone's own storage
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }.filter { it.scheme == "content" }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (uris.isNotEmpty()) send(uris)
        else if (!text.isNullOrBlank()) uploads.add(listOf(Source.Text("Text ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", Locale.ROOT))}.txt", text)))
        else toast("There is no file in what was shared")
    }

    fun remove(file: SharedFile) {
        viewModelScope.launch {
            try {
                api.remove(file.id)
                files = files?.filter { it.id != file.id }
                refresh()
            } catch (_: IOException) {
                toast("Could not remove ${file.name}")
            }
        }
    }

    /** Android's own downloader saves it to Downloads, and goes on without the app. */
    fun download(file: SharedFile) {
        val name = saveName(file.name)
        val request = DownloadManager.Request(api.fileUrl(file.id).toUri()).setTitle(file.name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, Uri.encode(name))
        api.headers.forEach(request::addRequestHeader)
        file.previewType?.let(request::setMimeType)
        try {
            app.getSystemService(DownloadManager::class.java).enqueue(request)
            toast("Saving to Downloads: $name")
        } catch (_: RuntimeException) { // the downloader is switched off, or Downloads cannot be written
            toast("Could not save $name")
        }
    }

    private fun toast(text: String) = Toast.makeText(app, text, Toast.LENGTH_LONG).show()
}
