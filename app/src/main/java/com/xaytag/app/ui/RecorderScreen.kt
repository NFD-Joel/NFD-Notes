package com.xaytag.app.ui

import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.Note
import com.xaytag.app.core.cleanFolder
import com.xaytag.app.data.Sound
import kotlin.math.sqrt
import kotlinx.coroutines.delay

private val DIGITS = TextStyle(fontFeatureSettings = "tnum")
private val RED = Color(0xFFD92D20)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecorderScreen(model: NotesModel) {
    val r = model.recorder
    val colors = MaterialTheme.colorScheme
    var discard by remember { mutableStateOf(false) }
    // Auch über die Benachrichtigung beendet: dann zurück zur Liste.
    LaunchedEffect(r.active) { if (!r.active) model.leaveRecorder() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(r.folder.substringAfterLast('/').ifEmpty { "New recording" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(model::leaveRecorder) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { insets ->
        Column(Modifier.padding(insets).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.5f))
            Text(clock(r.elapsed), style = MaterialTheme.typography.displayLarge.merge(DIGITS).copy(fontSize = 72.sp, lineHeight = 80.sp, fontWeight = FontWeight.Light))
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(if (r.paused) colors.outline else RED, CircleShape))
                Text(if (r.paused) "Paused" else "Recording", Modifier.padding(start = 8.dp), color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.weight(0.3f))
            Wave(r.levels, r.paused, Modifier.fillMaxWidth().weight(1.4f, false).height(220.dp))
            Box(Modifier.height(64.dp).padding(horizontal = 24.dp), Alignment.Center) {
                if (r.silent) Text("No sound is coming in. Check if the microphone is blocked in Android.", color = colors.error, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.weight(0.3f))
            Row(Modifier.fillMaxWidth().padding(24.dp, 8.dp, 24.dp, 32.dp), Arrangement.SpaceEvenly, Alignment.Top) {
                Labelled("Discard") { FilledTonalIconButton({ discard = true }, Modifier.size(64.dp)) { Icon(Icons.Default.Delete, "Discard recording", Modifier.size(28.dp)) } }
                Labelled(if (r.paused) "Resume" else "Pause") {
                    FilledIconButton(r::pause, Modifier.size(88.dp), colors = IconButtonDefaults.filledIconButtonColors(RED, Color.White)) {
                        Icon(painterResource(if (r.paused) R.drawable.mic else R.drawable.pause), if (r.paused) "Resume recording" else "Pause recording", Modifier.size(40.dp))
                    }
                }
                Labelled("Save") { FilledIconButton(r::stop, Modifier.size(64.dp)) { Icon(Icons.Default.Check, "Stop and save", Modifier.size(32.dp)) } }
            }
        }
    }
    if (discard) ConfirmDialog("Discard recording?", "What you recorded so far is deleted.", "Discard", true, { discard = false }) { r.discard() }
}

@Composable
private fun Labelled(text: String, button: @Composable () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.height(88.dp), Alignment.Center) { button() }
    Text(text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Neues kommt in der Mitte an und wandert nach links. */
@Composable
private fun Wave(levels: List<Float>, paused: Boolean, modifier: Modifier) {
    val bar = if (paused) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val step = 6.dp.toPx()
        val middle = size.width / 2
        val y = size.height / 2
        drawLine(rest, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        levels.takeLast((middle / step).toInt()).asReversed().forEachIndexed { i, v ->
            val h = (sqrt(v) * size.height * 0.9f).coerceAtLeast(3.dp.toPx())
            val x = middle - (i + 1) * step
            drawLine(bar, Offset(x, y - h / 2), Offset(x, y + h / 2), 3.dp.toPx(), StrokeCap.Round)
        }
        drawLine(RED, Offset(middle, 0f), Offset(middle, size.height), 2.dp.toPx(), StrokeCap.Round)
        drawCircle(RED, 5.dp.toPx(), Offset(middle, 5.dp.toPx()))
    }
}

/** Stelle in Millisekunden, solange [note] spielt oder angehalten ist, sonst 0. */
@Composable
private fun position(note: Note): Pair<Int, (Int) -> Unit> {
    val mine = Sound.current == note.files.firstOrNull()?.file
    var at by remember(note.id) { mutableIntStateOf(0) }
    LaunchedEffect(mine) {
        at = 0
        while (mine) {
            at = Sound.position
            delay(150)
        }
    }
    return at to { at = it }
}

@Composable
private fun length(model: NotesModel, note: Note): Int {
    val a = note.files.firstOrNull() ?: return 0
    val ms by produceState(model.store.knownLength(a), a) { value = model.store.length(a) }
    return ms
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(model: NotesModel) {
    val context = LocalContext.current
    val note = model.playerId?.let { model.notes[it] } ?: return
    val file = note.files.firstOrNull() ?: return
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    var move by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    val mine = Sound.current == file.file
    val length = length(model, note)
    val (at, setAt) = position(note)
    fun toggle() {
        if (!Sound.toggle(context, model.store.file(file))) model.message = Message("This recording can't be played")
    }
    fun seek(ms: Int) {
        if (Sound.current != file.file) toggle()
        ms.coerceIn(0, length).let { Sound.seek(it); setAt(it) }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(note.folder.substringAfterLast('/').ifEmpty { "Recording" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(model::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    ReminderButton(model, note)
                    if (model.canCut(file)) TextButton({ model.cut(note.id, file) }) { Text("Edit") }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Rename") }, { menu = false; model.renaming = note.id })
                            DropdownMenuItem({ Text(if (note.pinned) "Unpin" else "Pin") }, { menu = false; model.pin(setOf(note.id)) })
                            DropdownMenuItem({ Text("Move to folder") }, { menu = false; move = true })
                            DropdownMenuItem({ Text(if (note.locked) "Remove lock" else "Lock") }, { menu = false; model.lock(setOf(note.id)) })
                            DropdownMenuItem({ Text("Share") }, { menu = false; share(context, model.store, listOf(note)) })
                            DropdownMenuItem({ Text("Delete") }, { menu = false; model.back(); model.trash(setOf(note.id)) })
                        }
                    }
                },
            )
        },
    ) { insets ->
        Column(Modifier.padding(insets).fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.6f))
            Box(Modifier.size(112.dp).background(colors.surfaceContainerHigh, CircleShape), Alignment.Center) { Icon(painterResource(R.drawable.mic), null, Modifier.size(52.dp), tint = colors.primary) }
            NameField(note.id, note.title) { model.rename(note.id, it) }
            Text(DateUtils.formatDateTime(context, note.created, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR), Modifier.padding(top = 6.dp), color = colors.onSurfaceVariant)
            ReminderLine(note, Modifier.padding(top = 8.dp))
            Spacer(Modifier.weight(1f))
            Text(clock(at.toLong()), style = MaterialTheme.typography.displayMedium.merge(DIGITS).copy(fontWeight = FontWeight.Light))
            Slider(if (length > 0) (at.toFloat() / length).coerceIn(0f, 1f) else 0f, { seek((it * length).toInt()) }, Modifier.padding(top = 12.dp), enabled = length > 0)
            Row(Modifier.fillMaxWidth()) {
                Text(clock(at.toLong()), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.merge(DIGITS), color = colors.onSurfaceVariant)
                Text(clock(length.toLong()), style = MaterialTheme.typography.bodySmall.merge(DIGITS), color = colors.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                TextButton({ seek(at - 10_000) }) { Text("−10 s", fontSize = 18.sp) }
                FilledIconButton(::toggle, Modifier.size(84.dp)) {
                    if (mine && Sound.playing) Icon(painterResource(R.drawable.pause), "Pause", Modifier.size(40.dp)) else Icon(Icons.Default.PlayArrow, "Play", Modifier.size(44.dp))
                }
                TextButton({ seek(at + 10_000) }) { Text("+10 s", fontSize = 18.sp) }
            }
            TextButton(Sound::nextSpeed) { Text("Speed ${Sound.speed.toString().removeSuffix(".0")}×") }
            Spacer(Modifier.weight(0.4f))
        }
    }
    if (move) FolderDialog(model.notes.folders, { move = false }, { newFolder = true }) { model.move(setOf(note.id), it) }
    if (newFolder) NameDialog("New folder", "", "Create", "Use / for a subfolder, like Work/Ideas", { newFolder = false }) { model.move(setOf(note.id), cleanFolder(it)) }
}

/** Antippen wählt den ganzen Namen aus, dann einfach neu schreiben. Leer lassen behält den alten. */
@Composable
private fun NameField(id: String, title: String, save: (String) -> Unit) {
    val style = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
    var text by remember(id) { mutableStateOf<TextFieldValue?>(null) }
    val now = text
    if (now == null) {
        Text(
            title, Modifier.padding(top = 20.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Rename") { text = TextFieldValue(title, TextRange(0, title.length)) }.padding(12.dp, 6.dp),
            style = style, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        return
    }
    val focus = remember { FocusRequester() }
    var had by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(now)
    fun done() {
        val new = latest.text.trim()
        if (text != null && new.isNotEmpty() && new != title) save(new)
        text = null
    }
    val finish by rememberUpdatedState(::done)
    BackHandler { finish() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Bildschirm verlassen, ohne auf Fertig zu tippen: der Name gilt trotzdem.
    DisposableEffect(Unit) { onDispose { finish() } }
    BasicTextField(
        now, { text = it.copy(text = it.text.replace("\n", " ")) },
        Modifier.padding(top = 20.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp)).padding(12.dp, 6.dp).focusRequester(focus).onFocusChanged {
            if (it.isFocused) had = true else if (had) finish()
        },
        textStyle = style, singleLine = true, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { finish() }),
    )
}

/** Aufnahme in der Liste: vorn abspielen, sonst den Player öffnen. */
@Composable
fun RecordingRow(model: NotesModel, note: Note, selected: Boolean, showFolder: Boolean, trash: Boolean, onClick: () -> Unit, onSelect: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val file = note.files.firstOrNull() ?: return
    val length = length(model, note)
    val mine = Sound.current == file.file
    val (at, _) = position(note)
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) colors.primary.copy(alpha = 0.16f).compositeOver(colors.surface) else colors.surfaceContainerLow, RoundedCornerShape(14.dp))
            .selectable(onClick, onSelect).padding(12.dp, 10.dp, 16.dp, 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (trash || model.selection.isNotEmpty()) Box(Modifier.size(48.dp), Alignment.Center) { Icon(painterResource(R.drawable.mic), null, tint = colors.primary) }
        else FilledTonalIconButton({ if (!Sound.toggle(context, model.store.file(file))) model.message = Message("This recording can't be played") }, Modifier.size(48.dp)) {
            if (mine && Sound.playing) Icon(painterResource(R.drawable.pause), "Pause ${note.title}") else Icon(Icons.Default.PlayArrow, "Play ${note.title}")
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(note.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (note.pinned) Icon(painterResource(R.drawable.pin), "Pinned", Modifier.padding(start = 8.dp).size(16.dp), tint = colors.primary)
                if (selected) Icon(Icons.Default.CheckCircle, "Selected", Modifier.padding(start = 8.dp).size(20.dp), tint = colors.primary)
            }
            if (mine && length > 0) LinearProgressIndicator({ (at.toFloat() / length).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp))
            Text(
                listOfNotNull(
                    if (mine) "${clock(at.toLong())} / ${clock(length.toLong())}" else clock(length.toLong()),
                    if (trash) "Deleted ${ago(note.trashed ?: 0)}" else ago(note.modified), note.folder.takeIf { showFolder && it.isNotEmpty() },
                ).joinToString(" · "),
                Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = colors.outline,
            )
            if (!trash) ReminderLine(note, Modifier.padding(top = 4.dp))
        }
    }
}
