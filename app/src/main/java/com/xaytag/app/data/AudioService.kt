package com.xaytag.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import com.xaytag.app.App
import com.xaytag.app.MainActivity
import com.xaytag.app.R

/** Läuft nur, während aufgenommen oder abgespielt wird. Ohne sie würde Android den Ton im Hintergrund abschalten. */
class AudioService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        current = this
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("audio", "Recording and playback", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val recorder = (application as App).recorder
        when (intent?.action) {
            "pause" -> if (recorder.active) recorder.pause() else Sound.pause()
            "stop" -> if (recorder.active) recorder.stop() else Sound.stop()
        }
        show(true)
        return START_NOT_STICKY
    }

    private fun show(first: Boolean) {
        val recorder = (application as App).recorder
        val type = if (recorder.active) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        val needed = recorder.active || Sound.current != null
        // Android besteht darauf, dass sich ein gestarteter Dienst wenigstens einmal zeigt.
        if (needed || first) runCatching { startForeground(1, notification(recorder), type) }
        if (!needed) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** Nennt nie den Titel der Notiz, denn sie ist auch auf dem Sperrbildschirm zu sehen. */
    private fun notification(recorder: Recorder): Notification {
        val still = if (recorder.active) recorder.paused else !Sound.playing
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun button(icon: Int, label: String, action: String) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), label, PendingIntent.getService(this, 0, Intent(this, AudioService::class.java).setAction(action), flags),
        ).build()
        return Notification.Builder(this, "audio")
            .setSmallIcon(if (recorder.active) R.drawable.mic else R.drawable.note)
            .setContentTitle(if (recorder.active) (if (still) "Recording paused" else "Recording") else "Playing recording")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags))
            .setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior31()
            .apply {
                if (recorder.active && !still) setUsesChronometer(true).setWhen(System.currentTimeMillis() - recorder.elapsed).setShowWhen(true) else setShowWhen(false)
            }
            .addAction(button(if (still) R.drawable.mic else R.drawable.pause, if (still) (if (recorder.active) "Resume" else "Play") else "Pause", "pause"))
            .addAction(button(R.drawable.stop, if (recorder.active) "Save" else "Stop", "stop"))
            .build()
    }

    private fun Notification.Builder.setForegroundServiceBehavior31() =
        if (android.os.Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) else this

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Weggewischt: Wiedergabe aus, eine Aufnahme läuft weiter, bis man sie beendet.
        if (!(application as App).recorder.active) Sound.stop()
    }

    override fun onDestroy() {
        current = null
    }

    companion object {
        private var current: AudioService? = null

        fun refresh(context: Context) {
            val running = current
            if (running != null) return running.show(false)
            val app = context.applicationContext as App
            if (app.recorder.active || Sound.current != null) runCatching { context.startForegroundService(Intent(context, AudioService::class.java)) }
        }
    }
}
