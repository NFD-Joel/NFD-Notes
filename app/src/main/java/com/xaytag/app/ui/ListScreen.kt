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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding().padding(bottom = 96.dp))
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
                    selected.isNotEmpty() -> TopAppBar(
                        title = { Text("${selected.size} selected") },
                        navigationIcon = { IconButton({ model.selection = emptySet() }) { Icon(Icons.Default.Close, "Clear selection") } },
                        actions = { TextButton({ model.selection = model.shown.mapTo(LinkedHashSet()) { it.id } }) { Text("All") } },
                    )
                    model.searching -> SearchBar(model)
                    else -> TopAppBar(
                        title = { Text(placeName(place), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        navigationIcon = { IconButton({ scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "Folders") } },
                        actions = {
                            if (trash) {
                                if (model.shown.isNotEmpty()) TextButton({ erase = model.shown.mapTo(HashSet()) { it.id } }) { Text("Empty") }
                            } else IconButton(model::startSearch) { Icon(Icons.Default.Search, "Search") }
                        },
                    )
                }
            },
            bottomBar = {
                if (selected.isNotEmpty()) SelectionBar(model, trash, selected, { move = true }) { erase = selected }
                else RecordBar(model, Modifier.navigationBarsPadding())
            },
            floatingActionButton = {
                if (selected.isEmpty() && !trash && !model.searching) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (!model.recorder.active) SmallFloatingActionButton(record, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) { Icon(painterResource(R.drawable.mic), "Record") }
                    FloatingActionButton({ model.new() }) { Icon(Icons.Default.Add, "New note") }
                }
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
                            place == Place.Reminders -> "No reminders. Open a note and tap the bell to set one."
                            place == Place.Recordings -> "No recordings yet. Tap the microphone to start one."
                            else -> "Nothing here yet. Tap + to write a note or the microphone to record."
                        },
                    )
                    else -> {
                        val order = remember(list) { list.map { it.id } }
                        LazyColumn(
                            Modifier.fillMaxSize().dragSelect(
                                model.listState, order, selected, { at -> model.listState.indexAt(at)?.let(order::getOrNull) },
                            ) { model.selection = it },
                            model.listState, contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 160.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(list, key = { it.id }) { note ->
                                val click = {
                                    if (selected.isNotEmpty()) model.toggle(note.id)
                                    else if (trash) model.message = Message("This ${noun(listOf(note))} is in the trash", "Restore") { model.restore(setOf(note.id)) }
                                    else model.open(note.id)
                                }
                                val showFolder = place !is Place.Folder || model.searching
                                if (note.locked) LockedRow(note, note.id in selected, showFolder, trash, click) { model.toggle(note.id) }
                                else if (note.recording) RecordingRow(model, note, note.id in selected, showFolder, trash, click) { model.toggle(note.id) }
                                else NoteRow(model, note, note.id in selected, showFolder, trash, click) { model.toggle(note.id) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (move) FolderDialog(model.notes.folders, { move = false }, { newFolder = { model.move(selected, com.xaytag.app.core.cleanFolder(it)) } }) { model.move(selected, it) }
    newFolder?.let { then ->
        NameDialog("New folder", "", "Create", "Use / for a subfolder, like Work/Ideas", { newFolder = null }) { then(it) }
    }
    erase?.let { ids ->
        ConfirmDialog("Delete forever?", "${model.countOf(ids)}. This can't be undone, and the backup copy is deleted too.", "Delete", true, { erase = null }) { model.erase(ids) }
    }
}

private fun placeName(place: Place) = when (place) {
    Place.All -> "NFD Notes"
    Place.Recordings -> "Recordings"
    Place.Reminders -> "Reminders"
    Place.Trash -> "Trash"
    is Place.Folder -> place.path.substringAfterLast('/')
}

@Composable
private fun BackupHint(model: NotesModel) {
    val notes = model.notes
    val error = notes.backupError
    if (error == null && (notes.backupFolder != null || notes.hintClosed || notes.all.isNullOrEmpty())) return
    Card(Modifier.fillMaxWidth().padding(12.dp, 0.dp, 12.dp, 8.dp)) {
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
        navigationIcon = { IconButton(model::endSearch) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
    )
}

@Composable
private fun SelectionBar(model: NotesModel, trash: Boolean, ids: Set<String>, onMove: () -> Unit, onErase: () -> Unit) {
    val context = LocalContext.current
    BottomAppBar {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            if (trash) {
                TextButton({ model.restore(ids) }) { Text("Restore") }
                TextButton(onErase) { Text("Delete forever", color = MaterialTheme.colorScheme.error) }
            } else {
                TextButton({ model.pin(ids) }) { Text(if (ids.all { model.notes[it]?.pinned == true }) "Unpin" else "Pin") }
                TextButton(onMove) { Text("Move") }
                TextButton({ model.lock(ids) }) { Text(if (ids.all { model.notes[it]?.locked == true }) "Unlock" else "Lock") }
                TextButton({ model.guarded(ids) { share(context, model.store, ids.mapNotNull { model.notes[it] }) } }) { Text("Share") }
                TextButton({ model.trash(ids) }) { Text("Delete") }
            }
        }
    }
}

fun share(context: android.content.Context, store: Attachments, items: List<Note>) {
    val notes = items.filterNot { it.recording }
    val text = notes.joinToString("\n\n---\n\n") { n -> listOf(n.title, n.body).filter { it.isNotBlank() }.joinToString("\n\n") }
    if (text.length > 200_000) return android.widget.Toast.makeText(context, "That's too much text to share at once", android.widget.Toast.LENGTH_LONG).show()
    val files = items.flatMap { if (it.recording) listOfNotNull(namedSound(it)) else it.files }.filter { store.file(it).isFile }.take(100)
    context.startActivity(store.shareIntent(files, text, notes.singleOrNull()?.title))
}

@Composable
private fun NoteRow(model: NotesModel, note: Note, selected: Boolean, showFolder: Boolean, trash: Boolean, onClick: () -> Unit, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val store = model.store
    val (heading, preview, checks) = remember(note) { Triple(note.heading, note.preview, checkCount(note.body)) }
    val picture = note.files.firstOrNull { it.kind == FileKind.IMAGE || it.kind == FileKind.DRAWING || it.kind == FileKind.VIDEO }
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) colors.primary.copy(alpha = 0.16f).compositeOver(colors.surface) else colors.surfaceContainerLow, RoundedCornerShape(14.dp))
            .selectable(onClick, onSelect).padding(16.dp, 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(heading, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note.pinned) Icon(painterResource(R.drawable.pin), "Pinned", Modifier.padding(start = 8.dp).size(16.dp), tint = colors.primary)
            if (selected) Icon(Icons.Default.CheckCircle, "Selected", Modifier.padding(start = 8.dp).size(20.dp), tint = colors.primary)
        }
        if (preview.isNotEmpty()) Text(preview, Modifier.padding(top = 2.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        val info = listOfNotNull(
            if (trash) "Deleted ${ago(note.trashed ?: 0)}" else ago(note.modified),
            note.folder.takeIf { showFolder && it.isNotEmpty() }, checks.takeIf { it.second > 0 }?.let { "${it.first}/${it.second} done" },
            if (model.recorder.noteId == note.id) "recording" else null,
            note.files.size.takeIf { it > 0 }?.let { plural(it, "attachment") },
        ).joinToString(" · ")
        Text(info, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = colors.outline)
        if (!trash) ReminderLine(note, Modifier.padding(top = 4.dp))
      }
      if (picture != null) {
        val image by preview(store, picture, 300)
        Box(Modifier.padding(start = 12.dp).size(60.dp).clip(RoundedCornerShape(10.dp)).background(if (picture.kind == FileKind.DRAWING) Color.White else colors.surfaceVariant)) {
            image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (picture.kind == FileKind.DRAWING) ContentScale.Fit else ContentScale.Crop) }
        }
      }
    }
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
            item { Entry("Recordings", R.drawable.mic, 0, all.count { n -> n.trashed == null && n.recording }, model.place == Place.Recordings) { go(Place.Recordings) } }
            item { Entry("Reminders", R.drawable.bell, 0, all.count { it.trashed == null && it.remind != null }, model.place == Place.Reminders) { go(Place.Reminders) } }
            items(model.notes.folders, key = { it }) { f ->
                var menu by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        Entry(f.substringAfterLast('/'), R.drawable.folder, f.count { it == '/' }, all.count { it.trashed == null && it.folder == f }, model.place == Place.Folder(f)) { go(Place.Folder(f)) }
                    }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Folder options for ${f.substringAfterLast('/')}") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Rename") }, { menu = false; rename = f })
                            DropdownMenuItem({ Text("Remove folder") }, { menu = false; remove = f })
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().clickable { close(); onNewFolder() }.padding(16.dp, 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary)
                    Text("New folder", Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.primary)
                }
            }
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            item {
                NavigationDrawerItem({ Text("Trash") }, model.place == Place.Trash, { go(Place.Trash) }, icon = { Icon(Icons.Default.Delete, null) }, badge = { Text("${all.count { it.trashed != null }}") })
            }
            item { NavigationDrawerItem({ Text("Settings") }, false, { close(); model.settings() }, icon = { Icon(Icons.Default.Settings, null) }) }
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
