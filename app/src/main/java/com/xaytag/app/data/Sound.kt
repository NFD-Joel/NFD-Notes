package com.xaytag.app.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Spielt immer nur eine Aufnahme gleichzeitig. Nur vom Hauptthread benutzen. */
object Sound {
    private var player: MediaPlayer? = null
    private var focus: (() -> Unit)? = null
    var current by mutableStateOf<String?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    val position get() = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)

    var speed by mutableStateOf(1f)
        private set
    private var app: Context? = null

    /** Kopfhörer abgezogen: nicht plötzlich laut weiterspielen. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (playing) pause()
        }
    }

    /** Anhalten oder weiterspielen. */
    fun pause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else begin(p)
        playing = p.isPlaying
        app?.let(AudioService::refresh)
    }

    private fun begin(p: MediaPlayer) {
        p.start()
        if (p.playbackParams.speed != speed) p.playbackParams = p.playbackParams.setSpeed(speed)
    }

    fun nextSpeed() {
        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        player?.let { if (it.isPlaying) begin(it) }
    }

    fun toggle(context: Context, file: File): Boolean {
        if (current == file.name) {
            pause()
            return true
        }
        stop()
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val p = MediaPlayer()
        return runCatching {
            p.setAudioAttributes(attributes)
            p.setDataSource(file.path)
            p.setOnCompletionListener { stop() }
            p.prepare()
            val manager = context.getSystemService(AudioManager::class.java)
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).setOnAudioFocusChangeListener { if (it < 0) stop() }.build()
            manager.requestAudioFocus(request)
            focus = { manager.abandonAudioFocusRequest(request) }
            begin(p)
            player = p
            current = file.name
            playing = true
            app = context.applicationContext.also {
                it.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
                AudioService.refresh(it)
            }
        }.onFailure { p.release() }.isSuccess
    }

    fun seek(ms: Int) {
        runCatching { player?.seekTo(ms) }
    }

    fun stop() {
        player?.release()
        player = null
        focus?.invoke()
        focus = null
        current = null
        playing = false
        app?.let {
            app = null
            runCatching { it.unregisterReceiver(unplugged) }
            AudioService.refresh(it)
        }
    }
}
