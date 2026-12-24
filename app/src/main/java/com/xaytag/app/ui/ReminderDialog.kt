package com.xaytag.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.Note
import com.xaytag.app.core.REPEATS
import com.xaytag.app.core.repeatFor
import com.xaytag.app.core.repeatKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** "Today 19:00", "Tomorrow 08:00", sonst mit Datum. */
fun whenText(context: Context, time: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    val clock = DateFormat.getTimeFormat(context).format(java.util.Date(time))
    return when (day) {
        LocalDate.now(zone) -> "Today $clock"
        LocalDate.now(zone).plusDays(1) -> "Tomorrow $clock"
        LocalDate.now(zone).minusDays(1) -> "Yesterday $clock"
        else -> DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL) + " $clock"
    }
}

/** Kleine Zeile mit Glocke. Rot, wenn der Termin vorbei und noch nicht erledigt ist. */
@Composable
fun ReminderLine(note: Note, modifier: Modifier = Modifier) {
    val time = note.remind ?: return
    val color = if (time <= System.currentTimeMillis()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.bell), "Reminder", Modifier.size(14.dp), tint = color)
        val repeat = REPEATS.first { it.first == repeatKind(note.repeat) }.takeIf { it.first.isNotEmpty() }?.second
        Text(listOfNotNull(whenText(LocalContext.current, time), repeat).joinToString(" · "), Modifier.padding(start = 5.dp), color = color, style = MaterialTheme.typography.labelSmall)
    }
}

/** Glocke in der oberen Leiste. Fragt beim ersten Mal, ob Benachrichtigungen erlaubt sind. */
@Composable
fun ReminderButton(model: NotesModel, note: Note) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var wanted by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        wanted?.let { (time, repeat) -> model.remind(note.id, time, repeat) }
        wanted = null
    }
    IconButton({ open = true }) {
        Icon(painterResource(R.drawable.bell), if (note.remind == null) "Set reminder" else "Change reminder", tint = if (note.remind == null) LocalContentColor.current else MaterialTheme.colorScheme.primary)
    }
    if (open) ReminderDialog(note, { open = false }) { time, repeat ->
        if (time != null && Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            wanted = time to repeat
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else model.remind(note.id, time, repeat)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(note: Note, onDismiss: () -> Unit, onSave: (Long?, String) -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var at by remember {
        val now = LocalDateTime.now(zone)
        val old = note.remind?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
        mutableStateOf(old ?: now.toLocalDate().plusDays(1).atTime(8, 0))
    }
    var kind by remember { mutableStateOf(repeatKind(note.repeat)) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val time = at.atZone(zone).toInstant().toEpochMilli()
    val past = time <= System.currentTimeMillis()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reminder") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    val now = LocalDateTime.now(zone)
                    AssistChip({ at = now.plusHours(1).withSecond(0).withNano(0) }, { Text("In 1 hour") })
                    if (now.hour < 18) AssistChip({ at = now.toLocalDate().atTime(19, 0) }, { Text("This evening") })
                    AssistChip({ at = now.toLocalDate().plusDays(1).atTime(8, 0) }, { Text("Tomorrow morning") })
                    AssistChip({ at = now.toLocalDate().plusWeeks(1).atTime(8, 0) }, { Text("In a week") })
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ pickDate = true }, Modifier.weight(1.4f)) {
                        Text(DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_SHOW_YEAR), maxLines = 1)
                    }
                    OutlinedButton({ pickTime = true }, Modifier.weight(1f)) { Text(DateFormat.getTimeFormat(context).format(java.util.Date(time)), maxLines = 1) }
                }
                Box(Modifier.padding(top = 4.dp)) {
                    TextButton({ menu = true }) { Text(REPEATS.first { it.first == kind }.second) }
                    DropdownMenu(menu, { menu = false }) { REPEATS.forEach { (k, name) -> DropdownMenuItem({ Text(name) }, { menu = false; kind = k }) } }
                }
                if (past) Text("This time is in the past.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton({ onDismiss(); onSave(time, repeatFor(kind, time, zone)) }, enabled = !past) { Text("Set") } },
        dismissButton = {
            Row {
                if (note.remind != null) TextButton({ onDismiss(); onSave(null, "") }) { Text("Remove") }
                TextButton(onDismiss) { Text("Cancel") }
            }
        },
    )
    if (pickDate) {
        val state = rememberDatePickerState(at.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            { pickDate = false },
            {
                TextButton({
                    pickDate = false
                    state.selectedDateMillis?.let { at = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().atTime(at.toLocalTime()) }
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    if (pickTime) {
        val state = rememberTimePickerState(at.hour, at.minute, DateFormat.is24HourFormat(context))
        AlertDialog(
            { pickTime = false },
            { TextButton({ pickTime = false; at = at.toLocalDate().atTime(LocalTime.of(state.hour, state.minute)) }) { Text("OK") } },
            dismissButton = { TextButton({ pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
}
