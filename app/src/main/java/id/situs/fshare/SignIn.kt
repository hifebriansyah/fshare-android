package id.situs.fshare

import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/**
 * The login goes through the browser: it opens /app/login, where Google says who it is, and comes back to fshare://signin with a code.
 * The code only works together with the verifier, which never leaves this app (like PKCE, RFC 7636), and only once.
 */
class SignIn(private val prefs: SharedPreferences) {
    /** The page to open. Kept in the settings: Android may stop the app while the browser is in front. */
    fun start(): Uri {
        val (verifier, state) = random() to random()
        prefs.edit { putString("verifier", verifier).putString("state", state) }
        return "$TUNNEL/app/login?challenge=${challenge(verifier)}&state=$state".toUri()
    }

    /** The code and its verifier, when [uri] belongs to the login that was started here. */
    fun finish(uri: Uri): Pair<String, String>? {
        val (state, verifier) = prefs.getString("state", null) to prefs.getString("verifier", null)
        if (state == null || verifier == null || uri.getQueryParameter("state") != state) return null
        val code = uri.getQueryParameter("code") ?: return null
        prefs.edit { remove("state").remove("verifier") }
        return code to verifier
    }

    companion object {
        /** 64 hex digits, which is what the server wants. */
        fun random(): String = hex(ByteArray(32).also(SecureRandom()::nextBytes))
        fun challenge(verifier: String): String = hex(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    }
}

fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(Locale.ROOT, it) }
