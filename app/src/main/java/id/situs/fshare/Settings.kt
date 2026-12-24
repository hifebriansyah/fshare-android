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

    var server: String
        get() = savedServer
        set(value) {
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
