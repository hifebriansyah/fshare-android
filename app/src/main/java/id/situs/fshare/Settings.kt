package id.situs.fshare

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("fshare", Context.MODE_PRIVATE)
    private var savedServer by mutableStateOf(prefs.getString("server", null) ?: DEFAULT_SERVER)
    private var savedSent by mutableStateOf(prefs.getStringSet("sent", null).orEmpty().toSet())

    private var savedPrivate by mutableStateOf(prefs.getBoolean("private", false))
    private var savedToken by mutableStateOf(prefs.getString("token", null))

    /** Whether the files of the account are shown, not the shared ones. */
    var private: Boolean
        get() = savedPrivate
        set(value) {
            savedPrivate = value
            prefs.edit { putBoolean("private", value) }
        }

    /** The session of the account; it belongs to one server, and is good on both of its addresses. */
    var token: String?
        get() = savedToken
        set(value) {
            savedToken = value
            if (value == null) sync = false // whoever logs in next did not ask for it
            prefs.edit { putString("token", value) }
        }

    private var savedSync by mutableStateOf(prefs.getBoolean("sync", false))

    /** Whether new photos, videos and voice recordings go to the account by themselves. */
    var sync: Boolean
        get() = savedSync
        set(value) {
            savedSync = value
            prefs.edit { putBoolean("sync", value) }
        }

    private var savedTunnel by mutableStateOf(prefs.getBoolean("tunnel", false))

    /** Whether the server is reached through the internet, not on the home network. */
    var tunnel: Boolean
        get() = savedTunnel
        set(value) {
            savedTunnel = value
            prefs.edit { putBoolean("tunnel", value) }
        }

    val signIn = SignIn(prefs)
    val address get() = if (tunnel) TUNNEL else server
    val api get() = Api(address, private, token)

    /** The address at home. */
    var server: String
        get() = savedServer
        set(value) {
            if (value != savedServer) token = null // another server must not get it
            savedServer = value
            prefs.edit { putString("server", value) }
        }

    /** The files this phone sent: they are on the right in the history. */
    var sent: Set<String>
        get() = savedSent
        set(value) {
            if (value == savedSent) return
            savedSent = value
            prefs.edit { putStringSet("sent", value) }
        }
}
