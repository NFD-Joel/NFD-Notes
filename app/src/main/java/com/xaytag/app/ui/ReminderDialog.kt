package com.xaytag.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.Note
import com.xaytag.app.core.REPEATS
import com.xaytag.app.core.repeatFor
import com.xaytag.app.core.repeatKind
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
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
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(true), containerColor = colors.surfaceContainerLow, dragHandle = null, shape = RoundedCornerShape(28.dp, 28.dp, 0.dp, 0.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp, 24.dp, 20.dp, 12.dp).navigationBarsPadding(), Arrangement.spacedBy(10.dp)) {
            Text("Reminder", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleLarge)
            val now = remember { LocalDateTime.now(zone) }
            val evening = if (now.hour < 18) now.toLocalDate().atTime(19, 0) else now.toLocalDate().plusDays(1).atTime(19, 0)
            val quick = listOf(
                "In 1 hour" to now.plusHours(1).withSecond(0).withNano(0), (if (now.hour < 18) "This evening" else "Tomorrow evening") to evening,
                "Tomorrow morning" to now.toLocalDate().plusDays(1).atTime(8, 0), "In a week" to now.toLocalDate().plusWeeks(1).atTime(8, 0),
            )
            quick.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (name, t) ->
                        val on = t == at
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (on) colors.primaryContainer else colors.surfaceContainerHighest).clickable { at = t }.padding(14.dp, 12.dp),
                        ) {
                            Text(name, color = if (on) colors.onPrimaryContainer else colors.onSurface, style = MaterialTheme.typography.labelLarge)
                            Text(DateFormat.getTimeFormat(context).format(java.util.Date(t.atZone(zone).toInstant().toEpochMilli())), color = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            Column(Modifier.padding(top = 6.dp).clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerHigh)) {
                @Composable fun line(name: String, value: String, work: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = work).padding(16.dp, 16.dp), Arrangement.SpaceBetween) {
                    Text(name)
                    Text(value, color = colors.primary, fontWeight = FontWeight.SemiBold)
                }
                line("Date", DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_SHOW_YEAR)) { pickDate = true }
                HorizontalDivider(color = colors.outlineVariant)
                line("Time", DateFormat.getTimeFormat(context).format(java.util.Date(time))) { pickTime = true }
                HorizontalDivider(color = colors.outlineVariant)
                Box {
                    line("Repeat", REPEATS.first { it.first == kind }.second) { menu = true }
                    DropdownMenu(menu, { menu = false }) { REPEATS.forEach { (k, name) -> DropdownMenuItem({ Text(name) }, { menu = false; kind = k }) } }
                }
            }
            if (past) Text("This time is in the past.", color = colors.error, style = MaterialTheme.typography.bodySmall)
            Button(
                { onDismiss(); onSave(time, repeatFor(kind, time, zone)) }, Modifier.fillMaxWidth().padding(top = 6.dp).height(56.dp), enabled = !past, shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(colors.primaryContainer, colors.onPrimaryContainer),
            ) { Text("Set") }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                if (note.remind != null) TextButton({ onDismiss(); onSave(null, "") }) { Text("Remove") }
                TextButton(onDismiss) { Text("Cancel") }
            }
        }
    }
    if (pickDate) {
        val state = rememberDatePickerState(at.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        // Ein anderes Jahr behält Tag und Monat. Von sich aus würde Android nur dorthin blättern und den alten Tag gewählt lassen.
        LaunchedEffect(state) {
            fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
            var shown = YearMonth.from(date(state.displayedMonthMillis))
            snapshotFlow { state.displayedMonthMillis }.collect { ms ->
                val now = YearMonth.from(date(ms))
                val months = ChronoUnit.MONTHS.between(shown, now)
                shown = now
                val picked = state.selectedDateMillis?.let(::date)
                // Ganze Jahre auf einmal gibt es nur über die Jahresliste, Blättern geht Monat für Monat.
                if (months == 0L || months % 12 != 0L || picked == null || picked.year == now.year) return@collect
                val same = picked.withYear(now.year)
                state.selectedDateMillis = same.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                if (YearMonth.from(same) != now) {
                    shown = YearMonth.from(same)
                    state.displayedMonthMillis = same.withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                }
            }
        }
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
