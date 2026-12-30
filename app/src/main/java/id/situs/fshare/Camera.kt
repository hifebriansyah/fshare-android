package id.situs.fshare

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A photo made with the button in the app. It is only in the app's cache, not in the gallery, and removed after it was sent. */
object Camera {
    private fun authority(context: Context) = "${context.packageName}.camera"

    /** An empty place that the camera app may write to. */
    fun newPhoto(context: Context): Uri {
        val folder = File(context.cacheDir, "camera").apply { mkdirs() }
        val name = "Photo ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", Locale.ROOT))}.jpg"
        return FileProvider.getUriForFile(context, authority(context), File(folder, name))
    }

    /** Does nothing with files of other apps. */
    fun forget(context: Context, uri: Uri) {
        if (uri.authority == authority(context)) context.contentResolver.delete(uri, null, null)
    }
}
