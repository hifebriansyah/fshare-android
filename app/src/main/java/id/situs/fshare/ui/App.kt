package id.situs.fshare.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import id.situs.fshare.Api
import id.situs.fshare.Camera
import id.situs.fshare.FshareViewModel
import id.situs.fshare.Kind
import id.situs.fshare.Person
import id.situs.fshare.Place
import id.situs.fshare.R
import id.situs.fshare.Row as HistoryRow
import id.situs.fshare.SharedFile
import id.situs.fshare.Sync
import id.situs.fshare.Upload
import id.situs.fshare.durationLabel
import id.situs.fshare.serverAddress
import id.situs.fshare.serverName
import id.situs.fshare.sizeLabel
import id.situs.fshare.timeline
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

@Composable
fun App(model: FshareViewModel) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }
    var address by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope() // of the whole screen: a dialog that closes would end its own
    var acting by remember { mutableStateOf<Acting?>(null) }
    BackHandler(model.place != Place() && model.viewed == null) { model.up() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.send(it) }
    val takePhoto = rememberCamera(model)
    val download = rememberDownload(model)
    Box(Modifier.fillMaxSize().background(Sky)) {
        Wallpaper()
        Column(Modifier.fillMaxSize().imePadding()) {
            Header(model, { address = true }) { acting = it }
            if (model.api.private && !model.loggedOut && model.place == Place() && model.query.isBlank()) SyncBar(model)
            if (model.loggedOut) Login(model, Modifier.weight(1f)) else History(model, Modifier.weight(1f), download, { acting = Acting.Menu(it) }) { address = true }
            if (!model.loggedOut && !model.place.trash && model.place.person == null) Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                Row(
                    Modifier.widthIn(max = 820.dp).fillMaxWidth().shadow(4.dp, CircleShape).background(Color.White).clickable(role = Role.Button) { picker.launch(arrayOf("*/*")) }.padding(start = 18.dp, top = 7.dp, end = 7.dp, bottom = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(R.drawable.ic_paperclip, Muted)
                    Label("Send files", Modifier.weight(1f), type(14.sp, Muted), maxLines = 1)
                    IconButton(R.drawable.ic_camera, "Take a photo", onClick = takePhoto)
                    Button("Choose files", icon = R.drawable.ic_plus) { picker.launch(arrayOf("*/*")) }
                }
            }
        }
        model.viewed?.let { Viewer(model.api, it, { download(it) }) { model.viewed = null } }
    }
    if (address) AddressDialog(model) { address = false }
    acting?.let { now -> Actions(model, now, scope) { acting = it } }
}

/** Opens the phone's camera app, which needs no permission, and sends the photo. */
@Composable
private fun rememberCamera(model: FshareViewModel): () -> Unit {
    val context = LocalContext.current
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) } // Android may end this app while the camera is open
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        photo?.let { model.photoTaken(it, taken) }
        photo = null
    }
    return {
        val uri = Camera.newPhoto(context)
        photo = uri
        try {
            camera.launch(uri)
        } catch (_: ActivityNotFoundException) {
            photo = null
            model.noCamera()
        }
    }
}

/** Android 9 and older ask before the first file is saved. */
@Composable
private fun rememberDownload(model: FshareViewModel): (SharedFile) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<SharedFile?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) waiting?.let(model::download)
        waiting = null
    }
    return { file ->
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT > 28 || ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) model.download(file)
        else {
            waiting = file
            ask.launch(permission)
        }
    }
}

@Composable
private fun Header(model: FshareViewModel, onAddress: () -> Unit, onAct: (Acting) -> Unit) {
    Column(Modifier.fillMaxWidth().shadow(3.dp).background(Color.White).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.widthIn(max = 844.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = "Change the server address", onClick = onAddress).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(39.dp).background(Brush.linearGradient(listOf(Color(0xFF508DFF), Color(0xFF205BE3))), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                    Icon(R.drawable.logo, Color.White, 26.dp)
                }
                Column {
                    Label("fshare", style = type(17.sp, weight = FontWeight.Bold, line = 1.25f))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.size(8.dp).background(if (model.online) Color(0xFF20B579) else Color(0xFFE39B34), CircleShape))
                        val count = model.files?.size ?: 0
                        val status = if (model.loggedOut) "${serverName(model.server)} · logged out" else if (model.online) "${serverName(model.server)} · $count ${if (count == 1) "file" else "files"}" else if (model.failed) "Reconnecting…" else "Connecting…"
                        Label(status, style = type(13.sp, Muted), maxLines = 1)
                    }
                }
            }
            Search(model.query, model::search, Modifier.widthIn(max = 235.dp).weight(.85f))
        }
        Row(
            Modifier.widthIn(max = 844.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Space("Shared", !model.api.private) { model.show(false) }
            Space("My files", model.api.private) { model.show(true) }
            Spacer(Modifier.weight(1f))
            if (model.api.needsLogin && !model.loggedOut) IconButton(R.drawable.ic_log_out, "Log out", onClick = model::logout)
            Row(Modifier.clip(CircleShape).background(Field).padding(3.dp)) {
                Route("Local", !model.tunnel) { model.useTunnel(false) }
                Route("Tunnel", model.tunnel) { model.useTunnel(true) }
            }
        }
        if (!model.loggedOut) Places(model, rememberCoroutineScope(), onAct)
    }
}

/** What a dialog is open for. */
private sealed interface Acting {
    data class Menu(val item: SharedFile) : Acting
    data class Rename(val item: SharedFile) : Acting
    data class Move(val item: SharedFile, val folders: List<Pair<String, String>>) : Acting
    data class Delete(val item: SharedFile) : Acting
    data class People(val people: List<Person>) : Acting
    data class NamePerson(val id: String, val name: String) : Acting
    data object NewFolder : Acting
    data object EmptyTrash : Acting
}

@Composable
private fun Actions(model: FshareViewModel, now: Acting, scope: CoroutineScope, next: (Acting?) -> Unit) {
    val close = { next(null) }
    when (now) {
        is Acting.Menu -> {
            val item = now.item
            Choose(
                item.name, close,
                if (item.inTrash) listOf(Choice(R.drawable.ic_folder, "Put back") { model.putBack(item) }, Choice(R.drawable.ic_trash_2, "Delete for good", danger = true) { next(Acting.Delete(item)) })
                else listOfNotNull(
                    Choice(R.drawable.ic_pencil, "Rename") { next(Acting.Rename(item)) },
                    if (item.isFolder) null else Choice(R.drawable.ic_folder, "Move to a folder") { scope.launch { model.folders()?.let { next(Acting.Move(item, it)) } } },
                    Choice(R.drawable.ic_trash_2, "Move to trash", danger = true) { model.trash(item) },
                ),
            )
        }
        is Acting.Move -> Choose("Move to", close, listOf(Choice(R.drawable.ic_folder, if (model.api.private) "My files" else "Shared") { model.move(now.item, null) }) +
            now.folders.map { (id, path) -> Choice(R.drawable.ic_folder, path) { model.move(now.item, id) } })
        is Acting.Rename -> NameDialog("Rename", now.item.name, close) { if (it != now.item.name) model.rename(now.item, it) }
        is Acting.People -> PeopleDialog(model, now.people, close)
        is Acting.NamePerson -> NameDialog("Who is this?", now.name, close) { if (it != now.name) model.namePerson(now.id, it) }
        Acting.NewFolder -> NameDialog("New folder", "", close, model::newFolder)
        is Acting.Delete -> Ask("Delete for good?", close, "Delete", danger = true, onAction = { close(); model.deleteForGood(now.item) }) {
            Label("${now.item.name} is deleted${if (now.item.isFolder) " with everything in it" else ""}. This cannot be undone.")
        }
        Acting.EmptyTrash -> Ask("Empty the trash?", close, "Empty", danger = true, onAction = { close(); model.emptyTrash() }) {
            Label("Everything in it is deleted${if (model.api.private) "" else " for everyone"}. This cannot be undone.")
        }
    }
}

@Composable
private fun NameDialog(title: String, name: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    // the name is chosen without its extension, so typing replaces just that
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(name, TextRange(0, name.lastIndexOf('.').takeIf { it > 0 } ?: name.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val save = {
        if (text.text.isNotBlank()) {
            onClose()
            onSave(text.text.trim())
        }
    }
    Ask(title, onClose, "Save", onAction = save) {
        BasicTextField(
            text, { text = it }, Modifier.focusRequester(focus).fillMaxWidth().background(Field, RoundedCornerShape(12.dp)).border(1.dp, Color(0xFFD5DFEB), RoundedCornerShape(12.dp)).padding(14.dp).semantics { contentDescription = "Name" },
            singleLine = true, textStyle = type(), cursorBrush = SolidColor(Blue), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }),
        )
    }
}

/** Everybody the server found in the photos, to choose whose photos to see. */
@Composable
private fun PeopleDialog(model: FshareViewModel, people: List<Person>, onClose: () -> Unit) = Dialog(onClose) {
    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label("People", style = type(17.sp, weight = FontWeight.Bold))
        if (people.isEmpty()) Label("Nobody yet. The server looks for faces in new photos, and shows who is in at least 3 of them.")
        LazyVerticalGrid(GridCells.Adaptive(88.dp), Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(people, key = { it.id }) { person ->
                val face by produceState<ImageBitmap?>(null, person.face) { value = Pictures.loadFace(model.api, person) }
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { onClose(); model.go(Place(person = person.id)) }.padding(vertical = 6.dp, horizontal = 2.dp),
                    Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(72.dp).clip(CircleShape).background(Color(0xFFE1EAF5))) { face?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                    Label(person.name.ifEmpty { "Who is this?" }, style = type(13.sp, weight = FontWeight.SemiBold), maxLines = 1)
                    Label("${person.count} ${if (person.count == 1) "photo" else "photos"}", style = type(12.sp, Muted), maxLines = 1)
                }
            }
        }
        Button("Cancel", Modifier.align(Alignment.End), back = Color(0xFFEEF3FA), ink = Ink, onClick = onClose)
    }
}

/** The way back to the top, and the folders in here. */
@Composable
private fun Places(model: FshareViewModel, scope: CoroutineScope, onAct: (Acting) -> Unit) {
    val person = model.place.person
    val showPeople: () -> Unit = { scope.launch { model.people()?.let { onAct(Acting.People(it)) } } }
    val path = model.listed?.path.orEmpty()
    val trash = model.place.trash
    val searching = model.query.isNotBlank()
    LazyRow(
        Modifier.widthIn(max = 844.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (person != null) {
            item { Button("All files", back = Color.Transparent, ink = Muted) { model.go(Place()) } }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("/", style = type(color = Muted))
                    Button("People", back = Color.Transparent, ink = Muted, onClick = showPeople)
                }
            }
            path.firstOrNull()?.let {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label("/", style = type(color = Muted))
                        Label(it.name.ifEmpty { "Who is this?" }, Modifier.padding(horizontal = 10.dp), type(14.sp, weight = FontWeight.Bold), maxLines = 1)
                        IconButton(R.drawable.ic_pencil, "Say who this is", icons = 18.dp) { onAct(Acting.NamePerson(person, it.name)) }
                    }
                }
            }
        } else if (trash || path.isNotEmpty()) {
            item { Button("All files", back = Color.Transparent, ink = Muted) { model.go(Place()) } }
            for (step in path.dropLast(1)) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("/", style = type(color = Muted))
                    Button(step.name, back = Color.Transparent, ink = Muted) { model.go(Place(step.id)) }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("/", style = type(color = Muted))
                    Label(if (trash) "Trash" else path.last().name, Modifier.padding(horizontal = 10.dp), type(14.sp, weight = FontWeight.Bold), maxLines = 1)
                    if (!trash) IconButton(R.drawable.ic_ellipsis, "Rename or remove this folder", icons = 18.dp) { onAct(Acting.Menu(path.last())) }
                }
            }
        }
        items(model.listed?.folders.orEmpty().filter { it.name.contains(model.query.trim(), ignoreCase = true) }, key = { it.id }) { folder ->
            Button(folder.name, Modifier.widthIn(max = 220.dp), R.drawable.ic_folder, Field, Ink) { if (trash) onAct(Acting.Menu(folder)) else model.go(Place(folder.id)) }
        }
        if (trash) {
            if (model.listed?.let { it.files.isNotEmpty() || it.folders.isNotEmpty() } == true) item { Button("Empty trash", icon = R.drawable.ic_trash_2, back = Color.Transparent, ink = Muted) { onAct(Acting.EmptyTrash) } }
        } else if (!searching && person == null) {
            item { Button("New folder", icon = R.drawable.ic_folder_plus, back = Color.Transparent, ink = Muted) { onAct(Acting.NewFolder) } }
            if (model.api.private && model.place == Place()) item { Button("People", icon = R.drawable.ic_users, back = Color.Transparent, ink = Muted, onClick = showPeople) }
            if (path.isEmpty() && model.place == Place()) item { Button("Trash", icon = R.drawable.ic_trash_2, back = Color.Transparent, ink = Muted) { model.go(Place(trash = true)) } }
        }
    }
}

/** Turns photo sync on and off, and says how it goes. */
@Composable
private fun SyncBar(model: FshareViewModel) {
    val context = LocalContext.current
    val sync = model.sync
    var asking by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refused = !Sync.mayRead(context)
        if (!refused) sync.turn(true)
    }
    Row(
        Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp).widthIn(max = 820.dp).fillMaxWidth().shadow(1.dp, RoundedCornerShape(16.dp)).background(Color.White).padding(start = 14.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Icon(R.drawable.ic_image, Blue)
        Column(Modifier.weight(1f)) {
            Label("Photo sync", style = type(14.sp, weight = FontWeight.SemiBold))
            val text = sync.sending?.let { "Sending ${it.first} of ${it.second}" } ?: if (sync.on) sync.state.ifEmpty { "On" } else if (refused) "Allow all photos in the phone's settings first" else "Off"
            Label(text, style = type(13.sp, if (refused && !sync.on) Red else Muted), maxLines = 2)
        }
        if (sync.on) Button("Turn off", back = Color(0xFFEEF3FA), ink = Ink) { sync.turn(false) } else Button("Turn on") { asking = true }
    }
    if (asking) Ask("Turn on photo sync?", { asking = false }, "Turn on", onAction = { asking = false; if (Sync.mayRead(context)) sync.turn(true) else permissions.launch(Sync.PERMISSIONS) }) {
        Label("Photos and videos from the camera, screenshots and voice recordings are copied to My files, the old ones and every new one. Only on Wi-Fi.")
        Label("Nothing is ever deleted: not on this phone, and not on the server when you delete it here.", style = type(14.sp, Muted))
    }
}

@Composable
private fun Space(name: String, chosen: Boolean, onClick: () -> Unit) =
    Button(name, Modifier.semantics { selected = chosen }, back = if (chosen) Color(0xFFE9F2FF) else Color.Transparent, ink = if (chosen) Color(0xFF1558CF) else Muted, onClick = onClick)

/** One half of the switch between the home network and the internet. */
@Composable
private fun Route(name: String, chosen: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 38.dp).clip(CircleShape).background(if (chosen) Color.White else Color.Transparent).selectable(chosen, role = Role.RadioButton, onClick = onClick).padding(horizontal = 11.dp),
    contentAlignment = Alignment.Center,
) { Label(name, style = type(13.sp, if (chosen) Color(0xFF1558CF) else Muted, FontWeight.SemiBold), maxLines = 1) }

@Composable
private fun Login(model: FshareViewModel, modifier: Modifier) {
    val browser = LocalUriHandler.current
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 340.dp).fillMaxWidth().shadow(2.dp, RoundedCornerShape(20.dp)).background(Color.White).padding(20.dp), Arrangement.spacedBy(12.dp)) {
            Label(if (model.api.private) "Log in to see your files" else "Log in to see the files", style = type(18.sp, weight = FontWeight.Bold))
            Label(if (model.api.private) "Only you can see what is in My files." else "Through the tunnel the shared files need a login too.", style = type(14.sp, Muted))
            model.loginError?.let { Label(it, style = type(13.sp, Red)) }
            Button(if (model.loggingIn) "Logging in…" else "Sign in with Google", Modifier.align(Alignment.End)) {
                if (!model.loggingIn) try {
                    browser.openUri(model.startLogin().toString())
                } catch (_: IllegalArgumentException) {
                    model.loginError = "There is no browser on this phone."
                }
            }
        }
    }
}

@Composable
private fun Search(value: String, onChange: (String) -> Unit, modifier: Modifier) {
    val focus = LocalFocusManager.current
    BasicTextField(
        value, onChange, modifier.height(40.dp).clip(CircleShape).background(Field).border(1.dp, Color(0xFFE7EDF5), CircleShape).semantics { contentDescription = "Search files" },
        singleLine = true,
        textStyle = type(15.sp),
        cursorBrush = SolidColor(Blue),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        decorationBox = { field ->
            Row(Modifier.padding(start = 11.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(R.drawable.ic_search, Muted, 17.dp)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Label("Search files", style = type(14.sp, Muted), maxLines = 1)
                    field()
                }
                if (value.isNotEmpty()) IconButton(R.drawable.ic_x, "Clear the search", Modifier.size(38.dp), icons = 17.dp) { onChange("") }
            }
        },
    )
}

/** The files, the newest at the bottom, and under them what is on its way. The list is drawn from the bottom up. */
@Composable
private fun History(model: FshareViewModel, modifier: Modifier, onDownload: (SharedFile) -> Unit, onMenu: (SharedFile) -> Unit, onAddress: () -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    val today = LocalDate.now() // the list is asked for every five seconds, but this is only read when something changed
    val files = model.files
    val rows = remember(files, model.query, today, locale) { timeline(files.orEmpty(), model.query, today, ZoneId.systemDefault(), locale) }
    val uploads = model.uploads.list.filter { it.api.private == model.api.private && !model.place.trash && model.place.person == null && it.folder == model.place.folder }

    val latest by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 150 } }
    // whoever is at the end stays there when something is added; only a scroll by hand changes that
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress to latest }.filter { it.first }.collect { follow = it.second } }
    LaunchedEffect(uploads.size, rows.firstOrNull(), model.query) { if (follow) list.scrollToItem(0) }
    LaunchedEffect(uploads.lastOrNull()?.id, model.query) { // the own upload, and a new search, start at the end
        follow = true
        list.scrollToItem(0)
    }

    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val bubble = (maxWidth - 24.dp - 44.dp).coerceAtMost(354.dp)
        if (rows.isEmpty() && uploads.isEmpty()) Empty(model, onAddress)
        LazyColumn(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            list,
            PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(uploads.asReversed(), key = { "upload${it.id}" }) { upload ->
                Message(own = true, { IconButton(R.drawable.ic_x, if (upload.error == null) "Cancel upload" else "Dismiss failed upload", icons = 18.dp) { model.uploads.drop(upload) } }) {
                    UploadBubble(upload, Modifier.widthIn(max = bubble))
                }
            }
            items(rows, key = { if (it is HistoryRow.Item) it.file.id else (it as HistoryRow.Day).date.toString() }, contentType = { it is HistoryRow.Item }) { row ->
                when (row) {
                    is HistoryRow.Day -> Label(row.label, Modifier.padding(top = 10.dp).shadow(1.dp, CircleShape).background(Color.White).padding(horizontal = 14.dp, vertical = 5.dp), type(13.sp, Color(0xFF506682), FontWeight.SemiBold))
                    is HistoryRow.Item -> {
                        val own = model.api.private || row.file.id in model.sent
                        Message(own, { IconButton(R.drawable.ic_ellipsis, "Rename, move or remove ${row.file.name}", tint = Color(0xFF5A7192), icons = 18.dp) { onMenu(row.file) } }) {
                            FileBubble(model.api, row.file, own, Modifier.widthIn(max = bubble), { model.viewed = row.file }) { onDownload(row.file) }
                        }
                    }
                }
            }
        }
        if (!latest) Button("Jump to latest", Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).shadow(4.dp, CircleShape), R.drawable.ic_arrow_down, Color.White, Color(0xFF1558CF)) {
            follow = true
            scope.launch { list.scrollToItem(0) }
        }
    }
}

/** Own files are on the right, with the [button] on their left. */
@Composable
private fun Message(own: Boolean, button: @Composable () -> Unit, bubble: @Composable () -> Unit) {
    Row(Modifier.widthIn(max = 820.dp).fillMaxWidth(), if (own) Arrangement.End else Arrangement.Start, Alignment.Bottom) {
        if (own) button()
        Box(Modifier.weight(1f, fill = false)) { bubble() }
        if (!own) button()
    }
}

private fun bubbleShape(own: Boolean) = if (own) RoundedCornerShape(19.dp, 19.dp, 5.dp, 19.dp) else RoundedCornerShape(19.dp, 19.dp, 19.dp, 5.dp)

@Composable
private fun FileBubble(api: Api, file: SharedFile, own: Boolean, modifier: Modifier, onOpen: () -> Unit, onDownload: () -> Unit) {
    val shape = bubbleShape(own)
    Column(modifier.fillMaxWidth().shadow(1.dp, shape).background(if (own) Own else Color.White).clickable(onClickLabel = "View", onClick = onOpen).padding(5.dp)) {
        // the answer to an upload does not say yet what kind of file it is, so this starts again when that is known
        val photo by produceState(Pictures.thumbnail(file), file.id, file.hasThumbnail) { if (value == null && file.hasThumbnail && file.size > 0) value = Pictures.loadThumbnail(api, file) }
        photo?.let { Image(it, null, Modifier.fillMaxWidth().aspectRatio(1.42f).clip(RoundedCornerShape(15.dp)), BiasAlignment(0f, -.2f), ContentScale.Crop) }
        if (file.kind == Kind.VIDEO && file.size > 0) VideoFrame(api, file)
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 7.dp, top = 6.dp, end = 4.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            if (photo == null) Tile(file.kind, own)
            Column(Modifier.weight(1f)) {
                Label(file.name, style = type(15.sp, weight = FontWeight.SemiBold, line = 1.33f), maxLines = 2)
                val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]).format(file.addedAt.atZone(ZoneId.systemDefault()))
                Label("${sizeLabel(file.size)} · $time", Modifier.padding(top = 3.dp), type(13.sp, if (own) Color(0xFF49617F) else Muted), maxLines = 1)
            }
            IconButton(R.drawable.ic_download, "Download ${file.name}", tint = Blue, back = if (own) Color(0xBEFFFFFF) else Color(0xFFEDF4FF), onClick = onDownload)
        }
    }
}

@Composable
private fun VideoFrame(api: Api, file: SharedFile) {
    val poster by produceState(Pictures.poster(file), file.id) { if (value == null) value = Pictures.loadPoster(api, file) }
    Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(14.dp)).background(Color(0xFF101B30)), contentAlignment = Alignment.Center) {
        poster?.frame?.let { Image(it, null, Modifier.fillMaxSize()) }
        Box(Modifier.size(56.dp).background(Color(0xB80C193A), CircleShape).border(1.dp, Color(0x80FFFFFF), CircleShape), contentAlignment = Alignment.Center) { Icon(R.drawable.ic_play, Color.White, 24.dp) }
        poster?.millis?.takeIf { it > 0 }?.let {
            Label(durationLabel(it), Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color(0xC9081020), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp), type(12.sp, Color.White))
        }
    }
}

@Composable
private fun UploadBubble(upload: Upload, modifier: Modifier) {
    Column(modifier.fillMaxWidth().shadow(1.dp, bubbleShape(true)).background(Own).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Label(upload.name, style = type(15.sp, weight = FontWeight.SemiBold, line = 1.33f), maxLines = 2)
        val error = upload.error
        val part = upload.progress
        Label(error ?: if (!upload.started) "Queued" else if (part >= 0) "Uploading ${(part * 100).toInt()}%" else "Uploading…", style = type(13.sp, if (error != null) Red else Color(0xFF49617F)))
        if (error == null) Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp).clip(CircleShape).background(Color.White)) { drawRect(Blue, size = size.copy(width = size.width * part.coerceIn(0f, 1f))) }
    }
}

@Composable
private fun Empty(model: FshareViewModel, onAddress: () -> Unit) {
    val lost = model.files == null
    if (lost && !model.failed) return // the first answer is still on its way
    val searching = !lost && model.query.isNotBlank()
    val trash = model.place.trash
    val folder = model.place.folder != null
    if (trash && model.listed?.folders?.isNotEmpty() == true) return
    Column(Modifier.fillMaxSize().padding(30.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(62.dp).background(Color.White, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) { Icon(if (lost) R.drawable.ic_server else R.drawable.logo, Blue, 30.dp) }
        Label(if (lost) "Can't reach the server" else if (searching) "No matching files" else if (trash) "The trash is empty" else if (model.place.person != null) "No photos" else if (folder) "No files in this folder" else "No files yet", Modifier.padding(top = 14.dp, bottom = 4.dp), type(18.sp, Color(0xFF223D62), FontWeight.Bold))
        val text = if (lost) "Nothing answers at ${model.api.base.substringAfter("://")}. " + (if (model.tunnel) "The phone and the server both need internet." else "The phone has to be on the same network, or use Tunnel.") else if (searching) "Try a different file name." else if (trash) "What you remove stays here for 30 days." else if (model.place.person != null) "The photos of this person are gone." else if (folder) "Files you send now go in here." else if (model.api.private) "Files you send here are only for you." else "Send a file to start your history."
        Label(text, Modifier.widthIn(max = 320.dp), type(color = Color(0xFF4C6588)).copy(textAlign = TextAlign.Center))
        if (lost && !model.tunnel) Button("Change address", Modifier.padding(top = 16.dp), onClick = onAddress)
    }
}

@Composable
private fun AddressDialog(model: FshareViewModel, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(model.server.removePrefix("http://")) }
    var wrong by remember { mutableStateOf(false) }
    val save = {
        val address = serverAddress(text)
        if (address == null) wrong = true
        else {
            model.changeServer(address)
            onClose()
        }
    }
    Ask("Server address", onClose, "Save", onAction = save) {
        Label("For Local: the computer that runs fshare, on your own network. If its name does not work on this phone, use its IP address.", style = type(14.sp, Muted))
        BasicTextField(
            text, { text = it; wrong = false },
            Modifier.fillMaxWidth().background(Field, RoundedCornerShape(12.dp)).border(1.dp, if (wrong) Red else Color(0xFFD5DFEB), RoundedCornerShape(12.dp)).padding(14.dp).semantics { contentDescription = "Server address" },
            singleLine = true,
            textStyle = type(),
            cursorBrush = SolidColor(Blue),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
        if (wrong) Label("This is not an address. Example: mf-asus.local:3004", style = type(13.sp, Red))
    }
}
