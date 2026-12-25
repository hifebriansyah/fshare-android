package id.situs.fshare.ui

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import id.situs.fshare.Api
import id.situs.fshare.Person
import id.situs.fshare.SharedFile
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A video's first frame and length. [frame] is null when Android could not read the video. */
class Poster(val frame: ImageBitmap?, val millis: Long)

/** The small pictures of the history, kept in memory. A file never changes on the server, so its id is enough. */
object Pictures {
    private val thumbnails = object : LruCache<String, ImageBitmap>(32 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height / 256 // KB, at 4 bytes a pixel
    }
    private val posters = LruCache<String, Poster>(40)
    private val oneVideo = Mutex() // a decoder is heavy, and the server is small

    fun thumbnail(file: SharedFile): ImageBitmap? = thumbnails[file.id]

    fun poster(file: SharedFile): Poster? = posters[file.id]

    /** Null when there is none. */
    suspend fun loadThumbnail(api: Api, file: SharedFile): ImageBitmap? = thumbnail(file) ?: try {
        val bytes = api.thumbnail(file.id)
        withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }?.asImageBitmap()?.also { thumbnails.put(file.id, it) }
    } catch (_: IOException) {
        null
    }

    suspend fun loadFace(api: Api, person: Person): ImageBitmap? = thumbnails[person.face] ?: try {
        val bytes = api.face(person)
        withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }?.asImageBitmap()?.also { thumbnails.put(person.face, it) }
    } catch (_: IOException) {
        null
    }

    suspend fun loadPoster(api: Api, file: SharedFile): Poster = oneVideo.withLock {
        posters[file.id] ?: withContext(Dispatchers.IO) {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(api.previewUrl(file.id), api.headers)
                val millis = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                val frame = if (Build.VERSION.SDK_INT >= 27) reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720) else reader.frameAtTime
                Poster(frame?.asImageBitmap(), millis)
            } catch (_: RuntimeException) { // what it throws for anything it cannot open
                Poster(null, 0)
            } finally {
                reader.release()
            }
        }.also { if (it.frame != null) posters.put(file.id, it) }
    }
}
