package com.xaytag.app.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Nimmt nur auf, solange der Aufnahmedialog offen und die App zu sehen ist. */
class Recorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    var since = 0L
        private set

    fun start() {
        val target = File(context.cacheDir, "recording.m4a").apply { delete() }
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(96_000)
            r.setOutputFile(target)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            r.release()
            throw e
        }
        recorder = r
        file = target
        since = System.currentTimeMillis()
    }

    val level: Float get() = runCatching { (recorder?.maxAmplitude ?: 0) / 32_767f }.getOrDefault(0f)

    /** null: zu kurz oder nichts aufgenommen. */
    fun stop(): File? {
        val r = recorder ?: return null
        recorder = null
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        return file?.takeIf { ok && it.length() > 0 }
    }
}

/** Spielt immer nur eine Aufnahme gleichzeitig. Nur vom Hauptthread benutzen. */
object Sound {
    private var player: MediaPlayer? = null
    private var focus: (() -> Unit)? = null
    var current by mutableStateOf<String?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    val position get() = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)

    fun toggle(context: Context, file: File): Boolean {
        if (current == file.name) {
            val p = player ?: return false
            if (p.isPlaying) p.pause() else p.start()
            playing = p.isPlaying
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
            p.start()
            player = p
            current = file.name
            playing = true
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
    }
}
