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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is shown: a folder (null: the top), the trash, or the photos of one person. */
data class Place(val folder: String? = null, val trash: Boolean = false, val person: String? = null)

class FshareViewModel(private val app: Application) : AndroidViewModel(app) {
    private val settings = (app as FshareApp).settings
    val uploads = (app as FshareApp).uploads
    val sync = (app as FshareApp).sync

    var api by mutableStateOf(settings.api)
        private set

    /** what is asked for needs a login, but nobody is logged in */
    val loggedOut get() = api.needsLogin && settings.token == null

    /** the address at home, and whether the tunnel is used instead */
    val server get() = settings.server
    val tunnel get() = settings.tunnel

    /** the browser came back, and the server is asked for the session */
    var loggingIn by mutableStateOf(false)
        private set
    var loginError by mutableStateOf<String?>(null)
    val sent get() = settings.sent

    var place by mutableStateOf(Place())
        private set

    /** what is in the place, or what was searched; null until the server has answered once */
    var listed by mutableStateOf<Listed?>(null)
        private set
    val files get() = listed?.files
    var online by mutableStateOf(false)
        private set

    /** the last try failed (at the start neither this nor [online] is true) */
    var failed by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    private var typing: Job? = null

    /** the file that is open in the viewer */
    var viewed by mutableStateOf<SharedFile?>(null)

    init {
        viewModelScope.launch {
            uploads.finished.collect { (to, file) ->
                val now = listed
                if (now != null && to.private == api.private && to.base == api.base && place == Place(file.folder)) listed = now.copy(files = listOf(file) + now.files.filter { it.id != file.id }, tag = null)
                refresh()
            }
        }
    }

    /** Asks for the list every five seconds, as long as it is not cancelled. */
    suspend fun watch() {
        sync.start(visible = true)
        while (true) {
            refresh()
            delay(5_000)
        }
    }

    /** the search that [listed] is the answer to */
    private var listedFor = ""

    private suspend fun refresh() {
        if (loggedOut) return
        val api = api
        val place = place
        val search = if (place.trash || place.person != null) "" else query.trim()
        fun old() = api !== this.api || place != this.place || !place.trash && place.person == null && search != query.trim()
        try {
            val new = api.items(place, search, listed.takeIf { search == listedFor })
            if (old()) return
            if (new != listed) listed = new
            listedFor = search
            online = true
            failed = false
        } catch (_: LoggedOut) {
            if (api !== this.api) return
            settings.token = null
            restart()
        } catch (e: IOException) {
            if (old()) return
            if (e is Refused && e.status == 404 && (place.folder != null || place.person != null)) return go(Place()) // somebody removed it
            online = false
            failed = true
        }
    }

    fun changeServer(address: String) {
        if (address == settings.server) return
        settings.server = address
        restart()
    }

    fun useTunnel(tunnel: Boolean) {
        if (tunnel == settings.tunnel) return
        settings.tunnel = tunnel
        restart()
    }

    fun show(private: Boolean) {
        if (private == settings.private) return
        settings.private = private
        restart()
    }

    /** The page to open in the browser. */
    fun startLogin(): Uri {
        loginError = null
        return settings.signIn.start()
    }

    private fun finishLogin(uri: Uri) {
        if (settings.token != null || loggingIn) return
        val (code, verifier) = settings.signIn.finish(uri) ?: return run { loginError = "This login is too old. Try again." }
        loggingIn = true
        loginError = null
        viewModelScope.launch {
            try {
                settings.token = Api(TUNNEL).token(code, verifier)
                restart()
            } catch (e: Refused) {
                loginError = e.message
            } catch (_: IOException) {
                loginError = "Could not reach the server. Try again."
            } finally {
                loggingIn = false
            }
        }
    }

    fun logout() {
        val old = api
        sync.turn(false)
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
        viewed = null
        online = false
        failed = false
        loginError = null
        go(Place())
    }

    fun go(to: Place) {
        place = to
        query = ""
        listed = null
        viewModelScope.launch { refresh() }
    }

    /** To the folder around this one. */
    fun up() = go(Place(listed?.path?.dropLast(1)?.lastOrNull()?.id))

    /** Filters what is there at once; the server then looks in all folders. */
    fun search(text: String) {
        query = text
        typing?.cancel()
        typing = viewModelScope.launch {
            delay(250)
            refresh()
        }
    }

    fun send(uris: List<Uri>) {
        if (query.isNotEmpty()) search("")
        uploads.add(uris.map { Source.Content(it) }, place.folder)
    }

    /** The camera app is closed: with a photo in [uri], or without one. */
    fun photoTaken(uri: Uri, taken: Boolean) = if (taken) send(listOf(uri)) else Camera.forget(app, uri)

    fun noCamera() = toast("There is no camera app on this phone")

    /** What another app shared: files, or text, which is sent as a text file. Or the browser, back from the login. */
    fun receive(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) return intent.data?.takeIf { it.scheme == "fshare" }?.let(::finishLogin) ?: Unit
        // only files that the other app really opened for us, never a path in this phone's own storage
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }.filter { it.scheme == "content" }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (place != Place()) go(Place())
        if (uris.isNotEmpty()) send(uris)
        else if (!text.isNullOrBlank()) uploads.add(listOf(Source.Text("Text ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", Locale.ROOT))}.txt", text)), null)
        else toast("There is no file in what was shared")
    }

    fun newFolder(name: String) = change { newFolder(name, place.folder) }
    fun rename(item: SharedFile, name: String) = change { rename(item.id, name) }
    fun move(item: SharedFile, folder: String?) = change { move(item.id, folder) }
    fun putBack(item: SharedFile) = change { putBack(item.id) }
    fun deleteForGood(item: SharedFile) = change { deleteForGood(item.id) }
    fun emptyTrash() = change { emptyTrash() }

    fun trash(item: SharedFile) {
        val around = listed?.path?.dropLast(1)?.lastOrNull()?.id
        change {
            trash(item.id)
            if (item.id == place.folder) go(Place(around))
        }
    }

    /** Null when the server could not be asked. */
    suspend fun folders(): List<Pair<String, String>>? = try {
        api.folders()
    } catch (_: IOException) {
        toast("Could not reach the server. Try again.")
        null
    }

    /** Null when the server could not be asked. */
    suspend fun people(): List<Person>? = try {
        api.people()
    } catch (_: IOException) {
        toast("Could not reach the server. Try again.")
        null
    }

    fun namePerson(id: String, name: String) = change {
        val now = namePerson(id, name)
        if (now != id && place.person == id) go(Place(person = now)) // the name was taken, so the two became one
    }

    private fun change(what: suspend Api.() -> Unit) {
        viewModelScope.launch {
            try {
                api.what()
            } catch (e: Refused) {
                toast(e.message.orEmpty())
            } catch (_: IOException) {
                toast("Could not reach the server. Try again.")
            }
            refresh()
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
