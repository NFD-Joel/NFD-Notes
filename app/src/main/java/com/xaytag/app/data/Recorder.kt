package com.xaytag.app.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xaytag.app.core.Note
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun stamp(): String = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date())

/**
 * Nimmt auf, auch bei ausgeschaltetem Bildschirm, und hängt das Ergebnis an eine Notiz.
 * Geschrieben wird zuerst eine einfache AAC-Datei. Die bleibt lesbar, selbst wenn das Handy mittendrin ausgeht,
 * und wird beim nächsten Start gerettet. Erst danach entsteht die m4a. Nur vom Hauptthread benutzen.
 */
class Recorder(private val context: Context, private val notes: Notes) {
    val dir = File(context.filesDir, "recordings").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recorder: MediaRecorder? = null
    private var tick: Job? = null
    private var counted = 0L
    private var since = 0L
    private var lastSound = 0L

    /** Rohdatei der laufenden Aufnahme. */
    var raw: File? = null
        private set
    var active by mutableStateOf(false)
        private set
    /** Notiz, in die gerade aufgenommen wird. null: eigenständige Aufnahme. */
    var noteId by mutableStateOf<String?>(null)
        private set
    /** Ordner einer eigenständigen Aufnahme. */
    var folder by mutableStateOf("")
        private set
    /** Gerade gespeicherte eigenständige Aufnahme. */
    var lastSaved by mutableStateOf<String?>(null)
    var paused by mutableStateOf(false)
        private set
    var elapsed by mutableStateOf(0L)
        private set
    var levels by mutableStateOf<List<Float>>(emptyList())
        private set
    /** Seit ein paar Sekunden kommt gar nichts an, etwa weil das Mikrofon in Android gesperrt ist. */
    var silent by mutableStateOf(false)
        private set
    var saving by mutableStateOf(0)
        private set
    var message by mutableStateOf<String?>(null)

    /** false: Mikrofon nicht verfügbar. */
    fun start(id: String?, into: String = ""): Boolean {
        if (active) return false
        Sound.stop()
        val file = File(dir, "${id ?: OWN}_${stamp()}.aac")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(96_000)
            r.setOutputFile(file)
            r.setOnErrorListener { _, _, _ -> stop() }
            r.prepare()
            r.start()
        } catch (_: Exception) {
            r.release()
            file.delete()
            return false
        }
        recorder = r
        raw = file
        noteId = id
        folder = into
        // Für die Rettung nach einem Absturz.
        if (id == null) runCatching { folderFile(file).writeText(into) }
        active = true
        paused = false
        counted = 0
        since = SystemClock.elapsedRealtime()
        lastSound = since
        elapsed = 0
        levels = emptyList()
        silent = false
        AudioService.refresh(context)
        tick = scope.launch {
            var round = 0
            while (true) {
                delay(100)
                if (paused) continue
                val now = SystemClock.elapsedRealtime()
                elapsed = counted + now - since
                val level = runCatching { r.maxAmplitude / 32_767f }.getOrDefault(0f)
                levels = (levels + level).takeLast(120)
                if (level > 0f) lastSound = now
                silent = now - lastSound > 4000
                if (++round % 50 == 0 && dir.usableSpace < 100_000_000) {
                    message = "Recording stopped because storage is almost full"
                    stop()
                }
            }
        }
        return true
    }

    fun pause() {
        val r = recorder ?: return
        val now = SystemClock.elapsedRealtime()
        runCatching {
            if (paused) {
                r.resume()
                since = now
                lastSound = now
            } else {
                r.pause()
                counted += now - since
                elapsed = counted
                silent = false
            }
            paused = !paused
        }
        AudioService.refresh(context)
    }

    private fun end(): File? {
        tick?.cancel()
        recorder?.let { r ->
            runCatching { r.stop() }
            r.release()
        }
        recorder = null
        noteId = null
        active = false
        paused = false
        AudioService.refresh(context)
        return raw.also { raw = null }
    }

    fun stop() {
        if (!active) return
        val id = noteId
        val into = folder
        end()?.let { keep(it, id, into, true) }
    }

    fun discard() {
        end()?.let {
            it.delete()
            folderFile(it).delete()
        }
    }

    private fun folderFile(raw: File) = File(dir, raw.nameWithoutExtension + ".folder")

    private fun keep(file: File, id: String?, into: String, now: Boolean) {
        saving++
        scope.launch {
            val time = file.nameWithoutExtension.substringAfter('_')
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    runCatching { notes.store.save("Recording $time.m4a") { toM4a(file, it) } }
                        .getOrElse { e -> if (file.length() < 2000) throw e else file.inputStream().use { notes.store.save("Recording $time.aac", it) } }
                }
            }
            result.onSuccess { a ->
                if (id == null || notes[id] == null) {
                    val t = System.currentTimeMillis()
                    val own = Note(UUID.randomUUID().toString(), "Recording ${time.dropLast(3)}", "", into, created = t, modified = t, files = listOf(a), recording = true)
                    notes.put(listOf(own))
                    if (now) lastSaved = own.id
                } else notes.change(listOf(id), touch = true) { it.copy(files = it.files + a) }
                file.delete()
                folderFile(file).delete()
                if (!notes.visible) notes.backup()
            }.onFailure {
                if (file.length() < 2000) {
                    file.delete()
                    folderFile(file).delete()
                    message = "The recording was too short"
                } else message = "The recording could not be saved yet. It will be tried again at the next start."
            }
            saving--
        }
    }

    /** Aufnahmen retten, bei denen die App oder das Handy mittendrin ausging. */
    fun recover() {
        dir.listFiles()?.filter { it != raw && it.extension == "aac" }?.forEach { f ->
            val id = f.name.substringBefore('_')
            keep(f, id.takeIf { it != OWN }, runCatching { folderFile(f).readText() }.getOrDefault(""), false)
        }
    }

    private companion object {
        const val OWN = "own"
    }

    /** Packt den Ton ohne Qualitätsverlust um, damit Länge und Springen überall stimmen. */
    private fun toM4a(from: File, to: File) {
        val source = MediaExtractor()
        try {
            source.setDataSource(from.path)
            if (source.trackCount == 0) throw IOException("Empty recording")
            source.selectTrack(0)
            val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val track = muxer.addTrack(source.getTrackFormat(0))
                muxer.start()
                val buffer = ByteBuffer.allocate(1 shl 16)
                val info = MediaCodec.BufferInfo()
                var count = 0
                while (true) {
                    val n = source.readSampleData(buffer, 0)
                    if (n < 0) break
                    info.set(0, n, source.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(track, buffer, info)
                    count++
                    source.advance()
                }
                if (count < 10) throw IOException("Empty recording")
                muxer.stop()
            } finally {
                muxer.release()
            }
        } finally {
            source.release()
        }
    }
}
