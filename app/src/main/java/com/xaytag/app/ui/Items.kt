package com.xaytag.app.ui

import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xaytag.app.LocalAccents
import com.xaytag.app.R
import com.xaytag.app.core.COLORS
import com.xaytag.app.core.FileKind
import com.xaytag.app.core.Note
import com.xaytag.app.core.checkCount
import com.xaytag.app.core.parseChecks
import com.xaytag.app.core.plainLine
import com.xaytag.app.data.Sound
import com.xaytag.app.data.plural
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar

/** Heute die Uhrzeit, diese Woche der Wochentag, sonst das Datum. */
fun shortTime(context: android.content.Context, time: Long): String {
    val day = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when {
        day == today -> android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(time))
        day > today.minusDays(7) && day < today -> DateUtils.getDayOfWeekString(Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.DAY_OF_WEEK), DateUtils.LENGTH_MEDIUM)
        else -> DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    }
}

/** Überschrift, unter der ein Eintrag in der Liste steht. */
fun section(n: Note, today: LocalDate): String {
    if (n.pinned) return "Pinned"
    val day = Instant.ofEpochMilli(n.modified).atZone(ZoneId.systemDefault()).toLocalDate()
    return when {
        day >= today -> "Today"
        day == today.minusDays(1) -> "Yesterday"
        day > today.minusDays(7) -> "This week"
        day.year == today.year && day.month == today.month -> "This month"
        else -> "Earlier"
    }
}

private class Seen(val heading: String, val text: String, val checks: Pair<Int, Int>?)

private fun seen(n: Note): Seen {
    if (n.locked) return Seen(n.publicTitle, "", null)
    val list = if (n.recording) null else parseChecks(n.body)
    if (list != null) return Seen(n.title.ifBlank { "Checklist" }, list.filter { !it.done && it.text.isNotBlank() }.take(4).joinToString(", ") { plainLine(it.text) }, list.count { it.done } to list.size)
    return Seen(n.heading, n.preview, checkCount(n.body).takeIf { it.second > 0 })
}

/** Ein Eintrag in der Liste, für Notizen, Checklisten, Aufnahmen und Gesperrtes gleich aufgebaut. */
@Composable
fun ItemRow(model: NotesModel, note: Note, selected: Boolean, showFolder: Boolean, trash: Boolean, onClick: () -> Unit, onSelect: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val seen = remember(note) { seen(note) }
    val list = seen.checks != null && remember(note) { parseChecks(note.body) != null }
    val sound = note.files.firstOrNull()?.takeIf { note.recording && !note.locked }
    val mine = sound != null && Sound.current == sound.file
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.18f).compositeOver(colors.surfaceContainerLow) else colors.surfaceContainerLow)
            .selectable(onClick, onSelect).semantics { this.selected = selected }.padding(16.dp, 14.dp),
    ) {
        val fill = LocalAccents.current.fill(note.color).takeIf { model.notes.accents } ?: colors.surfaceContainerHighest
        val playable = sound != null && !trash && model.selection.isEmpty()
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(if (selected) colors.primaryContainer else fill).then(
                if (playable) Modifier.clickable(onClickLabel = "Play") { if (!Sound.toggle(context, model.store.file(sound!!))) model.message = Message("This recording can't be played") } else Modifier,
            ),
            Alignment.Center,
        ) {
            val playing = mine && Sound.playing
            val icon = when {
                selected -> R.drawable.check
                note.locked -> R.drawable.lock
                playing -> R.drawable.pause
                note.recording -> R.drawable.play
                list -> R.drawable.checklist
                else -> R.drawable.note
            }
            val label = if (selected) "Selected" else if (note.locked) "Locked" else if (playable) (if (playing) "Pause " else "Play ") + note.title else null
            Icon(painterResource(icon), label, Modifier.size(22.dp), tint = if (selected) colors.onPrimaryContainer else colors.onSurface)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp).heightIn(min = 44.dp), Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(seen.heading, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (note.pinned) Icon(painterResource(R.drawable.pin), "Pinned", Modifier.padding(start = 8.dp).size(16.dp), tint = colors.onSurfaceVariant)
                val length = if (sound != null) soundLength(model, sound) else 0
                val right = when {
                    trash -> "Deleted ${ago(note.trashed ?: 0)}"
                    seen.checks != null -> "${seen.checks.first} of ${seen.checks.second}"
                    sound != null -> if (mine) clock(soundPosition(sound).toLong()) + " / " + clock(length.toLong()) else clock(length.toLong())
                    else -> remember(note.modified) { shortTime(context, note.modified) }
                }
                Text(right, Modifier.padding(start = 12.dp), color = if (seen.checks != null && !trash) colors.primary else colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, fontWeight = if (seen.checks != null) FontWeight.SemiBold else null)
            }
            if (seen.text.isNotEmpty()) Text(seen.text, Modifier.padding(top = 2.dp), maxLines = if (list) 1 else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (list) Bar(seen.checks!!.first.toFloat() / seen.checks.second, Modifier.padding(top = 9.dp, bottom = 2.dp), 6)
            if (sound != null) {
                val wave = mini(model, sound)
                val at = if (mine) soundPosition(sound).toFloat() / soundLength(model, sound).coerceAtLeast(1) else 0f
                if (wave != null) Waveform(wave, at, Modifier.fillMaxWidth().padding(top = 5.dp).height(22.dp))
                else if (mine) Bar(at, Modifier.padding(top = 9.dp, bottom = 2.dp), 4)
            }
            val info = listOfNotNull(
                note.folder.takeIf { showFolder && it.isNotEmpty() }, if (model.recorder.noteId == note.id) "recording" else null,
                note.files.size.takeIf { it > 0 && !note.recording && !note.locked }?.let { plural(it, "attachment") },
            ).joinToString(" · ")
            if (info.isNotEmpty()) Text(info, Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = colors.outline)
            if (!trash) ReminderLine(note, Modifier.padding(top = 5.dp))
        }
        val picture = if (note.locked) null else note.files.firstOrNull { it.kind == FileKind.IMAGE || it.kind == FileKind.DRAWING || it.kind == FileKind.VIDEO }
        if (picture != null) {
            val image by preview(model.store, picture, 300)
            Box(Modifier.padding(start = 12.dp).size(56.dp).clip(RoundedCornerShape(12.dp)).background(if (picture.kind == FileKind.DRAWING) Color.White else colors.surfaceVariant)) {
                image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (picture.kind == FileKind.DRAWING) ContentScale.Fit else ContentScale.Crop) }
            }
        }
    }
}

/** Fortschritt als Balken. */
@Composable
fun Bar(part: Float, modifier: Modifier = Modifier, height: Int = 8) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.fillMaxWidth().height(height.dp)) {
        val y = size.height / 2
        drawLine(colors.outlineVariant, Offset(y, y), Offset(size.width - y, y), size.height, StrokeCap.Round)
        if (part > 0f) drawLine(colors.primary, Offset(y, y), Offset(y + (size.width - 2 * y) * part.coerceIn(0f, 1f), y), size.height, StrokeCap.Round)
    }
}

/** Kleine Wellenform, der schon gespielte Teil in Blau. */
@Composable
fun Waveform(wave: ByteArray, at: Float, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        val step = size.width / wave.size
        wave.forEachIndexed { i, v ->
            val h = (kotlin.math.sqrt((v.toInt() and 0xFF) / 255f) * size.height).coerceIn(step * 0.45f, size.height)
            val x = (i + 0.5f) * step
            drawLine(if (at > 0f && (i + 0.5f) / wave.size <= at) colors.primary else colors.outline.copy(alpha = 0.55f), Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2), step * 0.45f, StrokeCap.Round)
        }
    }
}

/** Kästchen mit weißem Haken auf Blau, wie in den App-Icons. */
@Composable
fun CheckBox(done: Boolean, modifier: Modifier = Modifier, size: Int = 26) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.size(size.dp).then(if (done) Modifier.background(colors.primaryContainer, RoundedCornerShape(9.dp)) else Modifier.border(2.2.dp, colors.outline, RoundedCornerShape(9.dp))), Alignment.Center,
    ) { if (done) Icon(painterResource(R.drawable.check), null, Modifier.size((size * 0.7f).dp), tint = colors.onPrimaryContainer) }
}

@Composable
fun Swatch(name: String?, label: String, on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accents = LocalAccents.current
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).semantics { contentDescription = label; selected = on }, Alignment.Center) {
        Box(
            Modifier.size(32.dp).background(name?.let(accents::fill) ?: colors.surfaceContainerHighest, RoundedCornerShape(11.dp))
                .border(if (on) 3.dp else 1.5.dp, if (on) colors.onSurface else name?.let(accents::line) ?: colors.outline, RoundedCornerShape(11.dp)),
        )
    }
}

fun colorName(name: String) = name.replaceFirstChar { it.uppercase() }

@Composable
fun ColorDialog(current: String?, onDismiss: () -> Unit, onPick: (String) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Color") },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            COLORS.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) { row.forEach { c -> Swatch(c, colorName(c), c == current) { onDismiss(); onPick(c) } } }
            }
        }
    },
    confirmButton = { TextButton({ onDismiss(); onPick("") }) { Text("No color") } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)

/** Leiste unten mit Symbol und Wort, damit nichts Wichtiges in einem Menü steckt. */
@Composable
fun Actions(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainerLow, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().background(color).navigationBarsPadding().padding(4.dp, 6.dp), Arrangement.SpaceEvenly, content = content)

@Composable
fun RowScope.Action(icon: Int, name: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) = Column(
    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(painterResource(icon), null, tint = color)
    Text(name, Modifier.padding(top = 3.dp), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
}
