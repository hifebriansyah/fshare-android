package id.situs.fshare.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import id.situs.fshare.Api
import id.situs.fshare.Kind
import id.situs.fshare.R
import id.situs.fshare.Refused
import id.situs.fshare.SharedFile
import id.situs.fshare.sizeLabel
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val MAX_TEXT = 256 * 1024

/** A file over the whole screen. */
@Composable
fun Viewer(api: Api, file: SharedFile, onDownload: () -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Color.White).pointerInput(Unit) { detectTapGestures { } }.safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, end = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(file.name, style = type(16.sp, weight = FontWeight.Bold, line = 1.3f), maxLines = 2)
                val added = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]).format(file.addedAt.atZone(ZoneId.systemDefault()))
                Label("${sizeLabel(file.size)} · $added", style = type(13.sp, Muted))
            }
            Button("Download", icon = R.drawable.ic_download, onClick = onDownload)
            IconButton(R.drawable.ic_x, "Close", tint = Ink, back = Color(0xFFEEF3FA), onClick = onClose)
        }
        Box(Modifier.fillMaxSize().background(if (file.kind == Kind.VIDEO) Color.Black else Color(0xFFF0F4FA)), contentAlignment = Alignment.Center) {
            when {
                file.size == 0L -> Note("This file is empty.")
                file.kind == Kind.TEXT -> TextPreview(api, file)
                file.kind == Kind.IMAGE -> PicturePreview(api, file)
                file.kind == Kind.PDF -> PdfPreview(api, file)
                file.kind == Kind.VIDEO -> MediaPreview(api, file)
                file.kind == Kind.AUDIO -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().height(180.dp)) { MediaPreview(api, file) }
                    Transcript(api, file, Modifier.weight(1f))
                }
                else -> Note("There is no preview for this kind of file. Download it to open it on this phone.")
            }
        }
    }
}

/** What is said in a recording. The server writes it down once and keeps it; until then the beginning is shown. */
@Composable
private fun Transcript(api: Api, file: SharedFile, modifier: Modifier) {
    var text by remember { mutableStateOf("") }
    var state by remember { mutableStateOf("Looking for the text…") }
    LaunchedEffect(file.id) {
        while (true) {
            try {
                val (words, done) = api.transcript(file.id)
                text = words
                state = if (!done) "Writing down what is said. The first time this takes about four times as long as the recording."
                else if (words.isEmpty()) "Nobody says anything in this recording." else "What is said"
                if (done) break
                delay(4_000)
            } catch (e: Refused) {
                state = e.message.orEmpty()
                break
            } catch (_: IOException) {
                state = "Could not reach the server. Trying again…"
                delay(8_000)
            }
        }
    }
    SelectionContainer(modifier) {
        LazyColumn(Modifier.fillMaxSize().background(Color.White), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Label(state, style = type(13.sp, Muted)) }
            items(text.lines().filter { it.isNotBlank() }) { Label(it) }
        }
    }
}

@Composable
private fun Note(text: String) = Label(text, Modifier.padding(30.dp), type(color = Muted).copy(textAlign = TextAlign.Center))

@Composable
private fun Failure() = Note("This preview could not be opened. You can still download the file.")

/** Null while [load] is running; it fails with an exception when there is nothing to show. */
@Composable
private fun <T> loaded(file: SharedFile, load: suspend () -> T): Result<T>? = produceState<Result<T>?>(null, file.id) {
    value = try {
        Result.success(load())
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: SecurityException) { // a PDF with a password
        Result.failure(e)
    }
}.value

@Composable
private fun TextPreview(api: Api, file: SharedFile) {
    val result = loaded(file) { api.text(file.id, MAX_TEXT) } ?: return Note("Loading preview…")
    val text = result.getOrNull() ?: return Failure()
    // line by line, so a long file scrolls well
    val lines = remember(text) { text.lines() }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().background(Color.White), contentPadding = PaddingValues(14.dp)) {
            items(lines) { Label(it, style = type(14.sp).copy(fontFamily = FontFamily.Monospace)) }
            if (file.size > MAX_TEXT) item { Note("Showing the first 256 KB.") }
        }
    }
}

/** The whole file, in the cache until the viewer is closed. */
private suspend fun fetch(context: Context, api: Api, file: SharedFile): File = File(context.cacheDir, "preview").let { folder ->
    withContext(Dispatchers.IO) { folder.deleteRecursively() }
    File(folder, file.id).also { api.save(file.id, it) }
}

@Composable
private fun ClearCache() {
    val context = LocalContext.current
    DisposableEffect(Unit) { onDispose { File(context.cacheDir, "preview").deleteRecursively() } }
}

private const val MAX_SIDE = 4096

private fun decode(context: Context, file: File): Drawable {
    if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
        decoder.setTargetSampleSize(((maxOf(info.size.width, info.size.height) + MAX_SIDE - 1) / MAX_SIDE).coerceAtLeast(1))
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > MAX_SIDE) options.inSampleSize *= 2
    return BitmapFactory.decodeFile(file.path, options)?.toDrawable(context.resources) ?: throw IOException("not a picture")
}

/** Pinch or tap twice to look closer. */
@Composable
private fun PicturePreview(api: Api, file: SharedFile) {
    val context = LocalContext.current
    ClearCache()
    val result = loaded(file) { fetch(context, api, file).let { withContext(Dispatchers.IO) { decode(context, it) } } } ?: return Note("Loading preview…")
    val picture = result.getOrNull() ?: return Failure()
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    fun move(to: Float, by: Offset, size: Size) {
        zoom = to.coerceIn(1f, 8f)
        val x = size.width * (zoom - 1) / 2
        val y = size.height * (zoom - 1) / 2
        shift = Offset((shift.x + by.x).coerceIn(-x, x), (shift.y + by.y).coerceIn(-y, y))
    }
    AndroidView(
        { ImageView(it).apply { contentDescription = file.name; setImageDrawable(picture); (picture as? Animatable)?.start() } },
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(Unit) { detectTransformGestures { _, pan, change, _ -> move(zoom * change, pan, Size(size.width.toFloat(), size.height.toFloat())) } }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { shift = Offset.Zero; zoom = if (zoom > 1) 1f else 3f }) }
            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y },
    )
}

/** Android can only draw one page at a time. */
private class Pdf(file: File) : Closeable {
    private val renderer = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
    private val one = Mutex()
    private var closed = false

    /** width divided by height, for each page */
    val shapes = List(renderer.pageCount) { i -> renderer.openPage(i).use { it.width.toFloat() / it.height } }

    suspend fun page(i: Int, width: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        one.withLock {
            if (closed) return@withLock null
            createBitmap(width, (width / shapes[i]).toInt().coerceAtLeast(1)).also { bitmap ->
                bitmap.eraseColor(android.graphics.Color.WHITE)
                renderer.openPage(i).use { it.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            }.asImageBitmap()
        }
    }

    override fun close() {
        if (one.tryLock()) try {
            closed = true
            renderer.close()
        } finally {
            one.unlock()
        }
    }
}

@Composable
private fun PdfPreview(api: Api, file: SharedFile) {
    val context = LocalContext.current
    ClearCache()
    val result = loaded(file) { fetch(context, api, file).let { withContext(Dispatchers.IO) { Pdf(it) } } } ?: return Note("Loading preview…")
    val pdf = result.getOrNull() ?: return Failure()
    DisposableEffect(pdf) { onDispose { pdf.close() } }
    BoxWithConstraints {
        val width = constraints.maxWidth
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(pdf.shapes.size) { i ->
                val page by produceState<ImageBitmap?>(null, i, width) { value = pdf.page(i, width) }
                Box(Modifier.fillMaxWidth().aspectRatio(pdf.shapes[i]).background(Color.White)) { page?.let { Image(it, "Page ${i + 1} of ${pdf.shapes.size}", Modifier.fillMaxSize()) } }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MediaPreview(api: Api, file: SharedFile) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val player = remember(file.id) {
        ExoPlayer.Builder(context, DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setDefaultRequestProperties(api.headers))).setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    failed = true
                }
            })
            setMediaItem(MediaItem.fromUri(api.previewUrl(file.id)))
            prepare()
            play()
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(player, owner) {
        val pause = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.pause() }
        owner.lifecycle.addObserver(pause)
        onDispose {
            owner.lifecycle.removeObserver(pause)
            player.release()
        }
    }
    if (failed) return Failure()
    AndroidView(
        {
            PlayerView(it).apply {
                this.player = player
                keepScreenOn = file.kind == Kind.VIDEO
                setShowNextButton(false)
                setShowPreviousButton(false)
                if (file.kind == Kind.AUDIO) { // the controls are all there is to see
                    controllerShowTimeoutMs = 0
                    controllerHideOnTouch = false
                    showController()
                }
            }
        },
        Modifier.fillMaxSize(),
    )
}
