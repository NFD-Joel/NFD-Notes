package com.xaytag.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import kotlin.math.sqrt

/** Fragt beim ersten Mal nach dem Mikrofon. Die Benachrichtigung ist freiwillig, aufgenommen wird auch ohne. */
@Composable
fun rememberRecord(model: NotesModel, own: Boolean): () -> Unit {
    val context = LocalContext.current
    fun allowed() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (allowed()) model.record(own) else model.message = Message("Allow the microphone to make recordings")
    }
    return {
        if (allowed()) model.record(own)
        else ask.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS) else arrayOf(Manifest.permission.RECORD_AUDIO))
    }
}

/** Kleine Leiste: Aufnahme in einer Notiz, oder eine große, deren Bildschirm man verlassen hat. */
@Composable
fun RecordBar(model: NotesModel, modifier: Modifier = Modifier) {
    val r = model.recorder
    if (!r.active) return
    val id = r.noteId
    val colors = MaterialTheme.colorScheme
    var discard by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), color = colors.surfaceContainerHigh) {
        Column(modifier) {
            Row(
                Modifier.fillMaxWidth().then(
                    if (id == null) Modifier.clickable(onClickLabel = "Open recorder") { model.showRecorder() }
                    else if (model.openId == id) Modifier else Modifier.clickable(onClickLabel = "Open note") { model.saveNow(); model.open(id) },
                ).padding(16.dp, 8.dp, 12.dp, 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(if (r.paused) colors.outline else colors.error, CircleShape))
                Text(clock(r.elapsed), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.titleMedium.merge(TextStyle(fontFeatureSettings = "tnum")))
                val levels = r.levels
                val line = if (r.paused) colors.outline else colors.primary
                Canvas(Modifier.weight(1f).height(32.dp)) {
                    val step = 5.dp.toPx()
                    val count = (size.width / step).toInt()
                    levels.takeLast(count).reversed().forEachIndexed { i, v ->
                        val h = (sqrt(v) * size.height).coerceIn(2.dp.toPx(), size.height)
                        val x = size.width - i * step - step / 2
                        drawLine(line, Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2), 2.5.dp.toPx(), StrokeCap.Round)
                    }
                }
                IconButton({ discard = true }) { Icon(Icons.Default.Delete, "Discard recording") }
                IconButton(r::pause) { Icon(painterResource(if (r.paused) R.drawable.mic else R.drawable.pause), if (r.paused) "Resume recording" else "Pause recording") }
                FilledIconButton(r::stop) { Icon(painterResource(R.drawable.stop), "Stop and save") }
            }
            if (r.silent) Text("No sound is coming in. Check if the microphone is blocked in Android.", Modifier.padding(16.dp, 0.dp, 16.dp, 8.dp), color = colors.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (discard) ConfirmDialog("Discard recording?", "What you recorded so far is deleted.", "Discard", true, { discard = false }) { r.discard() }
}
