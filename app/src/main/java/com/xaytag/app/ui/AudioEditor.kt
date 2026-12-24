package com.xaytag.app.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.Attachment
import com.xaytag.app.core.Cut
import com.xaytag.app.core.Part
import com.xaytag.app.core.bars
import com.xaytag.app.data.AudioFiles
import com.xaytag.app.data.Sound
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Kürzer darf nichts werden. */
private const val SHORTEST = 300

/** "1:05.3" */
fun fine(ms: Int): String = clock(ms.toLong()) + "." + ms % 1000 / 100

/** Eine Aufnahme, die gerade geschnitten wird. Zu hören ist immer genau die Datei, die beim Speichern übernommen wird. */
class AudioEdit(private val context: Context, private val scope: CoroutineScope, val noteId: String, val attachment: Attachment, private val original: File, length: Int) {
    var cut by mutableStateOf(Cut(listOf(Part(0, length))))
        private set
    private var back by mutableStateOf<List<Cut>>(emptyList())
    private var forward by mutableStateOf<List<Cut>>(emptyList())
    val canUndo get() = back.isNotEmpty()
    val canRedo get() = forward.isNotEmpty()
    private val first = cut
    val changed get() = cut != first

    var start by mutableStateOf(0)
        private set
    var end by mutableStateOf(length)
        private set
    val whole get() = start == 0 && end == cut.length
    val canCut get() = !whole && cut.length - (end - start) >= SHORTEST
    /** Abspielstelle. */
    var at by mutableStateOf(0)
        private set
    /** Sichtbarer Ausschnitt. */
    var from by mutableStateOf(0f)
        private set
    var to by mutableStateOf(length.toFloat())
        private set

    var wave by mutableStateOf<ByteArray?>(null)
        private set
    var progress by mutableStateOf(0f)
        private set
    var waveFailed by mutableStateOf(false)
        private set
    var askClose by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    private var preview: File? = original
    private var rendering: Job? = null
    private var number = 0
    private val dir = File(context.cacheDir, "cuts").apply { deleteRecursively(); mkdirs() }
    private val reading = scope.launch {
        val result = runCatching { withContext(Dispatchers.IO) { AudioFiles.wave(context, original) { progress = it; isActive } } }
        wave = result.getOrNull()
        waveFailed = result.isFailure
    }

    fun moveStart(ms: Int) {
        start = ms.coerceIn(0, end - SHORTEST)
        place(start)
    }

    fun moveEnd(ms: Int) {
        end = ms.coerceIn(minOf(start + SHORTEST, cut.length), cut.length)
        if (at >= end) place(start)
    }

    fun place(ms: Int) {
        at = ms.coerceIn(0, cut.length)
        if (Sound.current != null && Sound.current == preview?.name) Sound.seek(at)
    }

    /** Abspielstelle nachführen. true: das Ende der Auswahl ist erreicht. */
    fun follow(ms: Int, stopAt: Int?): Boolean {
        at = ms.coerceIn(0, cut.length)
        if (at > to || at < from) (to - from).let { w -> show(at.toFloat(), at + w) }
        return stopAt != null && at >= stopAt
    }

    fun show(a: Float, b: Float) {
        val width = (b - a).coerceIn(minOf(1000f, cut.length.toFloat()), cut.length.toFloat())
        from = a.coerceIn(0f, cut.length - width)
        to = from + width
    }

    fun zoom(factor: Float, around: Float = (from + to) / 2) = show(around - (around - from) / factor, around + (to - around) / factor)

    private fun change(new: Cut) {
        Sound.stop()
        cut = new
        start = 0
        end = new.length
        at = 0
        show(0f, new.length.toFloat())
        render()
    }

    private fun step(new: Cut) {
        back = back + cut
        forward = emptyList()
        change(new)
    }

    fun keepSelection() {
        if (!whole) step(cut.keep(start, end))
    }

    fun cutSelection() {
        if (!canCut) return
        val seam = start
        step(cut.remove(start, end))
        // Zum Nachhören kurz vor die Schnittstelle.
        at = (seam - 2000).coerceIn(0, cut.length)
    }

    fun undo() {
        val last = back.lastOrNull() ?: return
        back = back.dropLast(1)
        forward = forward + cut
        change(last)
    }

    fun redo() {
        val next = forward.lastOrNull() ?: return
        forward = forward.dropLast(1)
        back = back + cut
        change(next)
    }

    private fun render() {
        rendering?.cancel()
        if (!changed) {
            preview = original
            return
        }
        preview = null
        val target = File(dir, "cut-${++number}.m4a")
        val parts = cut.parts
        rendering = scope.launch {
            runCatching { withContext(Dispatchers.IO) { AudioFiles.toM4a(original, target, parts) } }
                .onSuccess { if (isActive) preview = target }
                .onFailure { if (isActive) error = "This recording can't be edited" }
        }
    }

    suspend fun result(): File? {
        rendering?.join()
        return preview
    }

    fun play() = scope.launch {
        val file = result() ?: return@launch
        if (Sound.current == file.name) {
            Sound.pause()
            return@launch
        }
        val from = if (at >= cut.length - 50) start else at
        if (!Sound.toggle(context, file)) error = "This recording can't be played"
        else {
            Sound.seek(from)
            at = from
        }
    }

    val isPlaying get() = Sound.playing && Sound.current == preview?.name

    fun close() {
        Sound.stop()
        reading.cancel()
        rendering?.cancel()
        dir.deleteRecursively()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioEditor(model: NotesModel) {
    val e = model.cutting ?: return
    val colors = MaterialTheme.colorScheme
    var save by remember { mutableStateOf(false) }
    LaunchedEffect(e.error) {
        e.error?.let {
            model.message = Message(it)
            e.error = null
        }
    }
    val playing = e.isPlaying
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        // Beginnt es in der Auswahl, endet es auch dort.
        var stopAt = if (e.at < e.end) e.end else null
        delay(120)
        while (true) {
            if (stopAt != null) stopAt = e.end
            if (e.follow(Sound.position, stopAt) && stopAt != e.cut.length) {
                Sound.pause()
                e.place(e.start)
                break
            }
            delay(40)
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Edit") },
                navigationIcon = { IconButton(model::closeCutter) { Icon(Icons.Default.Close, "Close editor") } },
                actions = {
                    IconButton(e::undo, enabled = e.canUndo) { Icon(painterResource(R.drawable.undo), "Undo") }
                    IconButton(e::redo, enabled = e.canRedo) { Icon(painterResource(R.drawable.redo), "Redo") }
                    TextButton({ save = true }, enabled = e.changed) { Text("Save") }
                },
            )
        },
    ) { insets ->
        Column(Modifier.padding(insets).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.3f))
            Text(fine(e.at), style = MaterialTheme.typography.displayMedium.merge(TextStyle(fontFeatureSettings = "tnum")))
            Text("of ${fine(e.cut.length)}", color = colors.onSurfaceVariant)
            Spacer(Modifier.weight(0.2f))
            WaveEditor(e, Modifier.fillMaxWidth().height(200.dp))
            Box(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 24.dp), Alignment.Center) {
                if (e.waveFailed) Text("The waveform can't be shown. You can still cut.", style = MaterialTheme.typography.bodySmall)
                else if (e.wave == null) LinearProgressIndicator({ e.progress }, Modifier.fillMaxWidth())
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Nudge("Start", e.start) { e.moveStart(e.start + it) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Zoom", style = MaterialTheme.typography.labelLarge)
                    Row {
                    TextButton({ e.zoom(0.5f) }, Modifier.semantics { contentDescription = "Zoom out" }) { Text("−", fontSize = 22.sp) }
                    TextButton({ e.zoom(2f, (if (e.at > e.from && e.at < e.to) e.at.toFloat() else (e.from + e.to) / 2)) }, Modifier.semantics { contentDescription = "Zoom in" }) { Text("+", fontSize = 22.sp) }
                    }
                }
                Nudge("End", e.end) { e.moveEnd(e.end + it) }
            }
            Spacer(Modifier.weight(0.3f))
            FilledIconButton({ e.play() }, Modifier.size(76.dp)) {
                if (playing) Icon(painterResource(R.drawable.pause), "Pause", Modifier.size(36.dp)) else Icon(Icons.Default.PlayArrow, "Play", Modifier.size(40.dp))
            }
            Spacer(Modifier.weight(0.3f))
            Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(12.dp)) {
                OutlinedButton(e::cutSelection, Modifier.weight(1f).height(52.dp), enabled = e.canCut) { Text("Cut out") }
                Button(e::keepSelection, Modifier.weight(1f).height(52.dp), enabled = !e.whole) { Text("Keep only this") }
            }
            Text(
                if (e.whole) "Drag the two handles to select a part." else "Selected: ${fine(e.end - e.start)}",
                Modifier.padding(bottom = 20.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
        }
    }
    if (save) AlertDialog(
        onDismissRequest = { save = false },
        title = { Text("Save changes") },
        text = { Text("Replace the recording, or keep it and save the edited version as a copy?") },
        confirmButton = { TextButton({ save = false; model.saveCut(true) }) { Text("Replace") } },
        dismissButton = {
            Row {
                TextButton({ save = false }) { Text("Cancel") }
                TextButton({ save = false; model.saveCut(false) }) { Text("Save as copy") }
            }
        },
    )
    if (e.askClose) ConfirmDialog("Discard changes?", "The recording stays as it was.", "Discard", true, { e.askClose = false }) { model.closeCutter(true) }
}

/** Zehntelsekunden, für Schnitte, die mit dem Finger zu ungenau wären. */
@Composable
private fun Nudge(name: String, value: Int, move: (Int) -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text("$name ${fine(value)}", style = MaterialTheme.typography.labelLarge.merge(TextStyle(fontFeatureSettings = "tnum")))
    Row {
        IconButton({ move(-100) }) { Text("‹", Modifier.semantics { contentDescription = "$name earlier" }, fontSize = 26.sp) }
        IconButton({ move(100) }) { Text("›", Modifier.semantics { contentDescription = "$name later" }, fontSize = 26.sp) }
    }
}

@Composable
private fun WaveEditor(e: AudioEdit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    var width by remember { mutableStateOf(0) }
    val density = LocalContext.current.resources.displayMetrics.density
    // Abstand zum Rand, damit die Griffe nicht mit der Zurück-Geste zusammenstoßen.
    val pad = 32 * density
    val step = 4 * density
    val count = ((width - 2 * pad) / step).toInt().coerceAtLeast(0)
    val wave = e.wave
    val heights = remember(wave, e.cut, e.from, e.to, count) { if (wave == null) null else bars(wave, e.cut, e.from.toInt(), e.to.toInt(), count) }
    Canvas(
        modifier.onSizeChanged { width = it.width }.systemGestureExclusion().semantics { contentDescription = "Waveform" }.pointerInput(e) {
            fun x(ms: Int) = pad + (ms - e.from) / (e.to - e.from) * (size.width - 2 * pad)
            fun ms(x: Float) = e.from + (x - pad) / (size.width - 2 * pad) * (e.to - e.from)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val toStart = abs(down.position.x - x(e.start))
                val toEnd = abs(down.position.x - x(e.end))
                val near = 30 * density
                val handle = when {
                    minOf(toStart, toEnd) > near -> 0
                    toStart < toEnd || toStart == toEnd && down.position.x < x(e.start) -> 1
                    else -> 2
                }
                // Der Griff springt nicht unter den Finger, sondern behält seinen Abstand.
                val shift = if (handle == 1) x(e.start) - down.position.x else if (handle == 2) x(e.end) - down.position.x else 0f
                var moved = false
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.size > 1) {
                        moved = true
                        val center = event.calculateCentroid(useCurrent = false)
                        if (center != Offset.Unspecified) {
                            e.zoom(event.calculateZoom(), ms(center.x))
                            val by = event.calculatePan().x / (size.width - 2 * pad) * (e.to - e.from)
                            e.show(e.from - by, e.to - by)
                        }
                    } else {
                        val c = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (abs(c.position.x - down.position.x) > viewConfiguration.touchSlop) moved = true
                        if (moved && handle == 1) e.moveStart(ms(c.position.x + shift).toInt())
                        else if (moved && handle == 2) e.moveEnd(ms(c.position.x + shift).toInt())
                        else if (moved) {
                            val by = (c.position.x - c.previousPosition.x) / (size.width - 2 * pad) * (e.to - e.from)
                            e.show(e.from - by, e.to - by)
                        }
                    }
                    event.changes.forEach { it.consume() }
                    if (pressed.isEmpty()) break
                }
                if (!moved) e.place(ms(down.position.x).toInt())
            }
        },
    ) {
        fun x(ms: Int) = pad + (ms - e.from) / (e.to - e.from) * (size.width - 2 * pad)
        val left = x(e.start).coerceIn(pad, size.width - pad)
        val right = x(e.end).coerceIn(pad, size.width - pad)
        val middle = size.height / 2
        drawRoundRect(colors.primary.copy(alpha = 0.10f), Offset(left, 0f), Size(right - left, size.height), CornerRadius(6 * density))
        drawLine(colors.outlineVariant, Offset(pad, middle), Offset(size.width - pad, middle), density)
        heights?.forEachIndexed { i, v ->
            val cx = pad + (i + 0.5f) * step
            val h = (sqrt(v) * size.height * 0.86f).coerceAtLeast(2 * density)
            drawLine(if (cx in left..right) colors.primary else colors.outline.copy(alpha = 0.5f), Offset(cx, middle - h / 2), Offset(cx, middle + h / 2), 2.4f * density, StrokeCap.Round)
        }
        fun handle(ms: Int) {
            if (ms < e.from - 1 || ms > e.to + 1) return
            val hx = x(ms)
            drawLine(colors.primary, Offset(hx, 0f), Offset(hx, size.height), 3 * density)
            drawRoundRect(colors.primary, Offset(hx - 9 * density, middle - 24 * density), Size(18 * density, 48 * density), CornerRadius(9 * density))
            for (d in listOf(-2.5f, 2.5f)) drawLine(colors.onPrimary, Offset(hx + d * density, middle - 9 * density), Offset(hx + d * density, middle + 9 * density), 1.5f * density, StrokeCap.Round)
        }
        handle(e.start)
        handle(e.end)
        if (e.at >= e.from && e.at <= e.to) {
            drawLine(Color(0xFFD92D20), Offset(x(e.at), 0f), Offset(x(e.at), size.height), 2 * density)
            drawCircle(Color(0xFFD92D20), 5 * density, Offset(x(e.at), 5 * density))
        }
    }
}
