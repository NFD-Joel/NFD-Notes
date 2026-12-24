package com.xaytag.app.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.content.edit
import com.xaytag.app.App
import com.xaytag.app.MainActivity
import com.xaytag.app.R
import com.xaytag.app.core.Note
import com.xaytag.app.core.nextTime
import com.xaytag.app.core.repeatKind
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

const val SNOOZE = 10 * 60_000L

/** Stellt immer nur einen Wecker, für den nächsten fälligen Termin. Nur vom Hauptthread benutzen. */
class Reminders(private val context: Context, private val notes: Notes) {
    private val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val center = context.getSystemService(NotificationManager::class.java)
    private var planned: Long? = null

    init {
        center.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
    }

    val allowed get() = center.areNotificationsEnabled() && center.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun snoozed(id: String) = prefs.getLong("snooze:$id", 0).takeIf { it > 0 }

    /** Nach jeder Änderung an den Notizen: Wecker neu stellen, Erledigtes aus der Leiste nehmen. */
    fun plan() {
        val all = notes.all ?: return
        val active = all.filter { it.trashed == null && it.remind != null }
        val ids = active.mapTo(HashSet()) { it.id }
        center.activeNotifications.filter { it.id == ID && it.tag !in ids }.forEach { center.cancel(it.tag, ID) }
        val gone = prefs.all.keys.filter { it.substringAfter(':') !in ids }
        if (gone.isNotEmpty()) prefs.edit { gone.forEach(::remove) }
        val now = System.currentTimeMillis()
        val next = active.flatMap { listOfNotNull(it.remind, snoozed(it.id)) }.filter { it > now }.minOrNull()
        if (next == planned) return
        planned = next
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, ReminderReceiver::class.java).setAction(CHECK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (next == null) alarms.cancel(intent)
        else if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
    }

    /** Zeigt alles, was fällig ist, auch Termine, die ein ausgeschaltetes Handy verpasst hat. */
    fun fire() {
        val now = System.currentTimeMillis()
        for (n in notes.all.orEmpty()) {
            val time = n.remind ?: continue
            if (n.trashed != null) continue
            val later = snoozed(n.id)
            if (later != null && later <= now) {
                prefs.edit { remove("snooze:${n.id}") }
                show(n, true)
            }
            if (time > now) continue
            val next = nextTime(time, n.repeat, now, ZoneId.systemDefault())
            if (next != null) {
                show(n, true)
                notes.change(listOf(n.id)) { it.copy(remind = next) }
            } else if (later == null && prefs.getLong("gone:${n.id}", 0) != time) show(n, false)
        }
        planned = null
        plan()
    }

    private fun show(n: Note, again: Boolean) {
        fun act(action: String) = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(action).setData(android.net.Uri.fromParts("note", n.id, null)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun button(icon: Int, text: String, action: String) = Notification.Action.Builder(Icon.createWithResource(context, icon), text, act(action)).build()
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).setAction(OPEN).setData(android.net.Uri.fromParts("note", n.id, null)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Gesperrt: weder Titel noch Text, denn die Nachricht ist auch ohne Entsperren zu sehen.
        val title = if (n.locked) (if (n.recording) "Locked recording" else "Locked note") else n.heading.ifEmpty { "Reminder" }
        val text = if (n.locked) "Unlock to open" else if (n.recording) "Recording" else n.preview.ifEmpty { "Reminder" }
        val public = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.bell).setContentTitle("Reminder").build()
        runCatching {
            center.notify(
                n.id, ID,
                Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.bell).setContentTitle(title).setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text)).setCategory(Notification.CATEGORY_REMINDER)
                    .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(public)
                    .setContentIntent(open).setDeleteIntent(act(GONE)).setAutoCancel(true).setOnlyAlertOnce(!again).setShowWhen(true)
                    .addAction(button(R.drawable.bell, "Done", DONE)).addAction(button(R.drawable.bell, "In 10 minutes", LATER)).build(),
            )
        }
    }

    /** Erledigt. Bei Wiederholungen bleibt der nächste Termin. */
    fun done(id: String) {
        center.cancel(id, ID)
        prefs.edit { remove("snooze:$id") }
        val n = notes[id] ?: return
        if (n.remind != null && repeatKind(n.repeat).isEmpty() && n.remind <= System.currentTimeMillis()) notes.change(listOf(id)) { it.copy(remind = null, repeat = "") }
        else plan()
    }

    fun later(id: String) {
        center.cancel(id, ID)
        prefs.edit { putLong("snooze:$id", System.currentTimeMillis() + SNOOZE) }
        planned = null
        plan()
    }

    /** Weggewischt: nicht noch einmal zeigen, in der App bleibt sie als fällig stehen. */
    fun dismissed(id: String) = prefs.edit { putLong("gone:$id", notes[id]?.remind ?: 0) }

    companion object {
        const val CHANNEL = "reminders"
        const val ID = 2
        const val OPEN = "com.xaytag.app.OPEN"
        const val CHECK = "com.xaytag.app.CHECK"
        const val DONE = "com.xaytag.app.DONE"
        const val LATER = "com.xaytag.app.LATER"
        const val GONE = "com.xaytag.app.GONE"
    }
}

/** Vom Wecker, nach einem Neustart, nach einem Update der App und wenn sich Uhr oder Zeitzone ändern. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                withTimeoutOrNull(8000) {
                    app.notes.ready.await()
                    val id = intent.data?.schemeSpecificPart
                    if (id != null) when (intent.action) {
                        Reminders.DONE -> app.reminders.done(id)
                        Reminders.LATER -> app.reminders.later(id)
                        Reminders.GONE -> app.reminders.dismissed(id)
                    }
                    if (id == null) app.reminders.fire()
                    app.notes.flush()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
