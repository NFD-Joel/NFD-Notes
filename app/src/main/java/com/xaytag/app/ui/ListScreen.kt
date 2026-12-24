package com.xaytag.app.ui

import android.app.Activity
import android.text.format.DateUtils
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.FileKind
import com.xaytag.app.core.Note
import com.xaytag.app.core.WrongPassword
import com.xaytag.app.core.checkCount
import com.xaytag.app.data.Attachments
import com.xaytag.app.core.namedSound
import com.xaytag.app.data.noun
import com.xaytag.app.data.plural
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

@Composable
fun Root(model: NotesModel) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        snapshotFlow { model.message }.filterNotNull().collect { m ->
            model.message = null
            snackbar.currentSnackbarData?.dismiss()
            launch {
                val r = snackbar.showSnackbar(m.text, if (m.undo != null) m.action else null, duration = if (m.undo != null) SnackbarDuration.Long else SnackbarDuration.Short)
                if (r == SnackbarResult.ActionPerformed) m.undo?.invoke()
            }
        }
    }
    LaunchedEffect(model.notes.error) {
        model.notes.error?.let {
            model.message = Message(it)
            model.notes.error = null
        }
    }
    LaunchedEffect(model.recorder.message) {
        model.recorder.message?.let {
            model.message = Message(it)
            model.recorder.message = null
        }
    }
    LaunchedEffect(model.recorder.lastSaved) {
        model.recorder.lastSaved?.let { id ->
            model.recorder.lastSaved = null
            model.message = Message("Recording saved", "Rename") { model.renaming = id }
        }
    }
    val context = LocalContext.current
    LaunchedEffect(model.asking) { if (model.asking != null) (context as? Activity)?.let(model::unlock) }
    val current = model.current
    val closed = current?.locked == true && !model.unlocked
    // Gesperrtes erscheint nicht in der Übersicht der letzten Apps und lässt sich nicht abfotografieren.
    DisposableEffect(current?.locked == true) {
        val window = (context as? Activity)?.window
        if (current?.locked == true) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    BackHandler(model.canGoBack) { if (closed) model.leaveLocked() else model.back() }
    Box(Modifier.fillMaxSize()) {
        if (closed && current != null) LockedScreen(model, current) else when (model.screen) {
            Screen.LIST -> ListScreen(model)
            Screen.EDITOR -> EditorScreen(model)
            Screen.SETTINGS -> SettingsScreen(model)
            Screen.DRAWING -> DrawScreen(model)
            Screen.RECORDER -> RecorderScreen(model)
            Screen.PLAYER -> PlayerScreen(model)
            Screen.CUT -> AudioEditor(model)
        }
        if (!closed) model.viewing?.let { (list, start) -> PictureViewer(model, list, start) }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(bottom = 88.dp))
    }
    model.notes.waiting?.let { w ->
        PasswordDialog("Backup password", "${plural(w.paths.size, "locked item")} in this backup. Enter the password you set for it.", "Restore", false, { model.notes.waiting = null }) { p ->
            try {
                model.message = Message(model.notes.unlockImport(p))
                null
            } catch (_: WrongPassword) {
                "Wrong password"
            } catch (e: Exception) {
                e.message ?: "Could not open the locked items"
            }
        }
    }
    if (!closed) model.renaming?.let { id -> NameDialog("Rename recording", model.notes[id]?.title.orEmpty(), "Rename", onDismiss = { model.renaming = null }) { model.rename(id, it) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListScreen(model: NotesModel) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val place = model.place
    val trash = place == Place.Trash
    val selected = model.selection
    var move by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var paint by remember { mutableStateOf<Set<String>?>(null) }
    var erase by remember { mutableStateOf<Set<String>?>(null) }
    val record = rememberRecord(model, true)
    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }

    ModalNavigationDrawer(
        drawerContent = {
            Drawer(model, { scope.launch { drawer.close() } }) { newFolder = { model.notes.addFolder(it); model.go(Place.Folder(com.xaytag.app.core.cleanFolder(it))) } }
        },
        drawerState = drawer,
        gesturesEnabled = selected.isEmpty(),
    ) {
        Scaffold(
            topBar = {
                when {
                    model.searching && selected.isEmpty() -> SearchBar(model)
                    else -> Header(model, { scope.launch { drawer.open() } }) { erase = model.shown.mapTo(HashSet()) { it.id } }
                }
            },
            bottomBar = {
                if (selected.isNotEmpty()) SelectionBar(model, trash, selected, { move = true }, { paint = selected }) { erase = selected }
                else RecordBar(model, Modifier.navigationBarsPadding())
            },
            floatingActionButton = {
                if (selected.isEmpty() && !trash && !model.searching) NewButton(model, record)
            },
        ) { insets ->
            Column(Modifier.padding(insets).fillMaxSize()) {
                // Bleibt auch beim Auswählen stehen, sonst springt die Liste unter dem Finger weg.
                if (place == Place.All && !model.searching) BackupHint(model)
                val list = model.shown
                when {
                    model.notes.all == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    list.isEmpty() -> Hint(
                        when {
                            model.searching -> if (model.query.isBlank()) "Search all notes." else "Nothing found."
                            trash -> "The trash is empty."
                            place == Place.Checklists -> "No checklists yet. Start a note and tap the checklist button."
                            place == Place.Reminders -> "No reminders. Open a note and tap the bell to set one."
                            place == Place.Recordings -> "No recordings yet. Tap the microphone to start one."
                            else -> "Nothing here yet. Tap + to write a note or the microphone to record."
                        },
                    )
                    else -> {
                        val plain = trash || model.searching || place == Place.Reminders
                        // Überschriften stehen als eigene Zeilen dazwischen, mit # davor.
                        val rows = remember(list, plain) {
                            if (plain) list else buildList<Any> {
                                val today = java.time.LocalDate.now()
                                val seen = HashSet<String>()
                                list.forEach { n ->
                                    val name = section(n, today)
                                    if (seen.add(name)) add("#$name")
                                    add(n)
                                }
                            }
                        }
                        val order = remember(rows) { rows.map { if (it is Note) it.id else it as String } }
                        // Ganz oben bleibt ganz oben, auch wenn darüber etwas Neues dazukommt.
                        val state = model.listState
                        val top = Snapshot.withoutReadObservation { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }
                        DisposableEffect(rows) {
                            if (top) state.requestScrollToItem(0)
                            onDispose {}
                        }
                        LazyColumn(
                            Modifier.fillMaxSize().dragSelect(
                                model.listState, order, selected, { at -> model.listState.indexAt(at)?.let(order::getOrNull)?.takeIf { it[0] != '#' } },
                            ) { ids -> model.selection = ids.filterTo(LinkedHashSet()) { it[0] != '#' } },
                            model.listState, contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 140.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(rows, key = { if (it is Note) it.id else it }, contentType = { it is Note }) { note ->
                                if (note !is Note) {
                                    Text((note as String).drop(1), Modifier.padding(start = 4.dp, top = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    return@items
                                }
                                val click = {
                                    if (selected.isNotEmpty()) model.toggle(note.id)
                                    else if (trash) model.message = Message("This ${noun(listOf(note))} is in the trash", "Restore") { model.restore(setOf(note.id)) }
                                    else model.open(note.id)
                                }
                                ItemRow(model, note, note.id in selected, place !is Place.Folder || model.searching, trash, click) { model.toggle(note.id) }
                            }
                        }
                    }
                }
            }
        }
    }

    paint?.let { ids -> ColorDialog(ids.mapNotNullTo(HashSet()) { model.notes[it]?.color }.singleOrNull(), { paint = null }) { model.paint(ids, it) } }
    if (move) FolderDialog(model.notes.folders, { move = false }, { newFolder = { model.move(selected, com.xaytag.app.core.cleanFolder(it)) } }) { model.move(selected, it) }
    newFolder?.let { then ->
        NameDialog("New folder", "", "Create", "Use / for a subfolder, like Work/Ideas", { newFolder = null }) { then(it) }
    }
    erase?.let { ids ->
        ConfirmDialog("Delete forever?", "${model.countOf(ids)}. This can't be undone, and the backup copy is deleted too.", "Delete", true, { erase = null }) { model.erase(ids) }
    }
}

private fun placeName(place: Place) = when (place) {
    Place.All -> "Notes"
    Place.Checklists -> "Checklists"
    Place.Recordings -> "Recordings"
    Place.Reminders -> "Reminders"
    Place.Trash -> "Trash"
    is Place.Folder -> place.path.substringAfterLast('/')
}

/** Großer Titel und darunter die Filter. */
@Composable
private fun Header(model: NotesModel, folders: () -> Unit, empty: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val place = model.place
    Column(Modifier.background(colors.background).statusBarsPadding().padding(top = 10.dp, bottom = 10.dp)) {
        // Gleich hoch wie sonst, damit die Liste beim Auswählen nicht unter dem Finger wegspringt.
        val count = model.selection.size
        if (count > 0) Row(Modifier.padding(start = 6.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ model.selection = emptySet() }) { Icon(painterResource(R.drawable.close), "Clear selection") }
            Text("$count selected", Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleLarge)
            TextButton({ model.selection = model.shown.mapTo(LinkedHashSet()) { it.id } }) { Text("Select all") }
        } else Row(Modifier.padding(start = 20.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (place == Place.Trash || place is Place.Folder) placeName(place) else "Notes", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place == Place.Trash) {
                if (model.shown.isNotEmpty()) TextButton(empty) { Text("Empty") }
            } else IconButton(model::startSearch) { Icon(painterResource(R.drawable.search), "Search") }
            IconButton(folders) { Icon(painterResource(R.drawable.folder), "Folders") }
        }
        if (place != Place.Trash && !model.searching) Row(Modifier.fillMaxWidth().alpha(if (count > 0) 0.4f else 1f).horizontalScroll(rememberScrollState()).padding(20.dp, 8.dp, 20.dp, 0.dp), Arrangement.spacedBy(8.dp)) {
            for (p in listOf(Place.All, Place.Checklists, Place.Recordings, Place.Reminders)) {
                val on = p == place
                Text(
                    if (p == Place.All) "All" else placeName(p),
                    Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) colors.inverseSurface else colors.surfaceContainerLow).clickable(count == 0) { model.go(p) }
                        .semantics { this.selected = on }.padding(16.dp, 10.dp),
                    color = if (on) colors.inverseOnSurface else colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun NewButton(model: NotesModel, record: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.clip(RoundedCornerShape(22.dp)).background(colors.primaryContainer), verticalAlignment = Alignment.CenterVertically) {
        if (!model.recorder.active) {
            Box(Modifier.size(64.dp).clickable(onClick = record), Alignment.Center) { Icon(painterResource(R.drawable.mic), "Record", Modifier.size(27.dp), tint = colors.onPrimaryContainer) }
            Box(Modifier.size(1.dp, 32.dp).background(colors.onPrimaryContainer.copy(alpha = 0.35f)))
        }
        Box(Modifier.size(64.dp).clickable { model.new() }, Alignment.Center) { Icon(painterResource(R.drawable.plus), "New note", Modifier.size(28.dp), tint = colors.onPrimaryContainer) }
    }
}

@Composable
private fun BackupHint(model: NotesModel) {
    val notes = model.notes
    val error = notes.backupError
    if (error == null && (notes.backupFolder != null || notes.hintClosed || notes.all.isNullOrEmpty())) return
    Card(Modifier.fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 8.dp), RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp, 14.dp, 8.dp, 4.dp)) {
            Text(error?.let { "Backup problem: $it" } ?: "Your notes are only on this phone. Choose a folder to back them up automatically.", Modifier.padding(end = 8.dp))
            Row(Modifier.align(Alignment.End)) {
                if (error == null) TextButton(notes::closeHint) { Text("Not now") }
                TextButton(model::settings) { Text(if (error == null) "Set up backup" else "Open settings") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(model: NotesModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TopAppBar(
        title = {
            TextField(
                model.query, { model.query = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, placeholder = { Text("Search all notes") },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        },
        navigationIcon = { IconButton(model::endSearch) { Icon(painterResource(R.drawable.back), "Back") } },
    )
}

@Composable
private fun SelectionBar(model: NotesModel, trash: Boolean, ids: Set<String>, onMove: () -> Unit, onPaint: () -> Unit, onErase: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(colors.surfaceContainerLow).navigationBarsPadding().padding(4.dp, 6.dp), Arrangement.SpaceEvenly) {
        @Composable fun act(icon: Int, name: String, color: Color = colors.onSurface, work: () -> Unit) = Column(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(onClick = work).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(painterResource(icon), null, tint = color)
            Text(name, Modifier.padding(top = 3.dp), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        if (trash) {
            act(R.drawable.undo, "Restore") { model.restore(ids) }
            act(R.drawable.trash, "Delete forever", colors.error, onErase)
        } else {
            act(R.drawable.pin, if (ids.all { model.notes[it]?.pinned == true }) "Unpin" else "Pin") { model.pin(ids) }
            if (model.notes.accents) act(R.drawable.color, "Color", work = onPaint)
            act(R.drawable.folder, "Move", work = onMove)
            act(R.drawable.lock, if (ids.all { model.notes[it]?.locked == true }) "Unlock" else "Lock") { model.lock(ids) }
            act(R.drawable.share, "Share") { model.guarded(ids) { share(context, model.store, ids.mapNotNull { model.notes[it] }) } }
            act(R.drawable.trash, "Delete") { model.trash(ids) }
        }
    }
}

fun share(context: android.content.Context, store: Attachments, items: List<Note>) {
    val notes = items.filterNot { it.recording }
    val text = notes.joinToString("\n\n---\n\n") { n -> listOf(n.title, n.body).filter { it.isNotBlank() }.joinToString("\n\n") }.replace(Regex("==<!--\\w+-->"), "==")
    if (text.length > 200_000) return android.widget.Toast.makeText(context, "That's too much text to share at once", android.widget.Toast.LENGTH_LONG).show()
    val files = items.flatMap { if (it.recording) listOfNotNull(namedSound(it)) else it.files }.filter { store.file(it).isFile }.take(100)
    context.startActivity(store.shareIntent(files, text, notes.singleOrNull()?.title))
}

fun ago(time: Long): String = System.currentTimeMillis().let { now ->
    if (now - time < 60_000) "just now" else DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

@Composable
fun Hint(text: String) = Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
private fun Drawer(model: NotesModel, close: () -> Unit, onNewFolder: () -> Unit) {
    val all = model.notes.all.orEmpty()
    var rename by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<String?>(null) }
    fun go(place: Place) {
        close()
        model.go(place)
    }
    ModalDrawerSheet {
        LazyColumn(contentPadding = PaddingValues(12.dp)) {
            item { Text("NFD Notes", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge) }
            item { Entry("All notes", R.drawable.note, 0, all.count { it.trashed == null }, model.place == Place.All) { go(Place.All) } }
            items(model.notes.folders, key = { it }) { f ->
                var menu by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        Entry(f.substringAfterLast('/'), R.drawable.folder, f.count { it == '/' }, all.count { it.trashed == null && it.folder == f }, model.place == Place.Folder(f)) { go(Place.Folder(f)) }
                    }
                    Box {
                        IconButton({ menu = true }) { Icon(painterResource(R.drawable.more), "Folder options for ${f.substringAfterLast('/')}") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Rename") }, { menu = false; rename = f })
                            DropdownMenuItem({ Text("Remove folder") }, { menu = false; remove = f })
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().clickable { close(); onNewFolder() }.padding(16.dp, 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.plus), null, tint = MaterialTheme.colorScheme.primary)
                    Text("New folder", Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.primary)
                }
            }
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            item {
                NavigationDrawerItem({ Text("Trash") }, model.place == Place.Trash, { go(Place.Trash) }, icon = { Icon(painterResource(R.drawable.trash), null) }, badge = { Text("${all.count { it.trashed != null }}") })
            }
            item { NavigationDrawerItem({ Text("Settings") }, false, { close(); model.settings() }, icon = { Icon(painterResource(R.drawable.settings), null) }) }
        }
    }
    rename?.let { f -> NameDialog("Rename folder", f.substringAfterLast('/'), "Rename", onDismiss = { rename = null }) { model.renameFolder(f, it) } }
    remove?.let { f ->
        ConfirmDialog("Remove folder?", "Its notes and subfolder notes move up one level. No note is deleted.", "Remove", onDismiss = { remove = null }) { model.removeFolder(f) }
    }
}

@Composable
private fun Entry(name: String, icon: Int, depth: Int, count: Int, selected: Boolean, onClick: () -> Unit) = NavigationDrawerItem(
    { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, selected, onClick, Modifier.padding(start = (depth * 16).dp),
    icon = { Icon(painterResource(icon), null) }, badge = { if (count > 0) Text("$count") },
)
