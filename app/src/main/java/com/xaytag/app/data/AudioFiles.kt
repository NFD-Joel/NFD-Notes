package com.xaytag.app.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.xaytag.app.core.Part
import com.xaytag.app.core.WAVE_STEP
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.abs

/** Schneidet und liest Tondateien. Alles hier gehört auf einen Hintergrundthread. */
object AudioFiles {
    private fun open(file: File): MediaExtractor {
        val source = MediaExtractor()
        try {
            source.setDataSource(file.path)
            val track = (0 until source.trackCount).firstOrNull { source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IOException("No sound in this file")
            source.selectTrack(track)
            return source
        } catch (e: Exception) {
            source.release()
            throw e
        }
    }

    /**
     * Schreibt eine m4a, mit [parts] nur diese Stücke. Der Ton wird nicht neu berechnet, sondern nur umgepackt:
     * kein Qualitätsverlust, und auch lange Aufnahmen sind schnell fertig. Genau auf etwa 25 ms.
     */
    fun toM4a(from: File, to: File, parts: List<Part>? = null) {
        val source = open(from)
        try {
            val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val track = muxer.addTrack(source.getTrackFormat(source.sampleTrackIndex))
                muxer.start()
                val buffer = ByteBuffer.allocate(1 shl 16)
                val info = MediaCodec.BufferInfo()
                var count = 0
                var offset = 0L
                var step = 23_220L
                for (p in parts ?: listOf(Part(0, Int.MAX_VALUE))) {
                    if (parts != null) source.seekTo(p.from * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    while (source.sampleTime in 0 until p.from * 1000L) if (!source.advance()) break
                    val first = source.sampleTime
                    var last = -1L
                    while (true) {
                        val n = source.readSampleData(buffer, 0)
                        val time = source.sampleTime
                        if (n < 0 || time < 0 || time >= p.to * 1000L) break
                        if (last >= 0 && time > last) step = time - last
                        info.set(0, n, offset + time - first, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                        muxer.writeSampleData(track, buffer, info)
                        last = time
                        count++
                        if (!source.advance()) break
                    }
                    if (last >= 0) offset += last - first + step
                }
                if (count < 10) throw IOException("Too short")
                muxer.stop()
            } finally {
                muxer.release()
            }
        } finally {
            source.release()
        }
    }

    /** Wellenform, einmal berechnet und dann gemerkt. [progress] bekommt den Anteil und liefert false zum Abbrechen. */
    fun wave(context: Context, file: File, progress: (Float) -> Boolean): ByteArray? {
        val dir = File(context.cacheDir, "waves").apply { mkdirs() }
        val kept = File(dir, file.name + ".wave")
        if (kept.isFile) return kept.readBytes()
        val wave = decode(file, progress) ?: return null
        runCatching {
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(100)?.forEach { it.delete() }
            kept.writeBytes(wave)
        }
        return wave
    }

    /** Kleine Fassung für die Liste, nur ein paar Balken. */
    const val MINI = 48

    fun shrink(levels: ByteArray): ByteArray? = if (levels.size < MINI / 4) null else ByteArray(MINI) { i ->
        val from = levels.size * i / MINI
        (from until maxOf(from + 1, levels.size * (i + 1) / MINI)).maxOf { levels[it].toInt() and 0xFF }.toByte()
    }

    private fun decode(file: File, progress: (Float) -> Boolean): ByteArray? {
        val source = open(file)
        var codec: MediaCodec? = null
        try {
            val format = source.getTrackFormat(source.sampleTrackIndex)
            val total = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(format, null, null, 0)
            c.start()
            val out = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var perStep = 0
            var inStep = 0
            var top = 0
            var fed = false
            var round = 0
            var chunk = ShortArray(0)
            fun measure(f: MediaFormat) {
                perStep = f.getInteger(MediaFormat.KEY_SAMPLE_RATE) * WAVE_STEP / 1000 * f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }
            while (true) {
                if (!fed) {
                    val i = c.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val n = source.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            c.queueInputBuffer(i, 0, n, source.sampleTime, 0)
                            source.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, if (fed) 5000 else 0)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) measure(c.outputFormat)
                if (o < 0) continue
                if (perStep == 0) measure(c.outputFormat)
                val data = c.getOutputBuffer(o)!!
                data.position(info.offset).limit(info.offset + info.size)
                val shorts = data.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                val n = shorts.remaining()
                if (chunk.size < n) chunk = ShortArray(n)
                shorts.get(chunk, 0, n)
                for (k in 0 until n) {
                    val v = abs(chunk[k].toInt())
                    if (v > top) top = v
                    if (++inStep >= perStep) {
                        out.write((top shr 7).coerceAtMost(255))
                        top = 0
                        inStep = 0
                    }
                }
                c.releaseOutputBuffer(o, false)
                if (++round % 200 == 0 && !progress(if (total > 0) (info.presentationTimeUs.toFloat() / total).coerceIn(0f, 1f) else 0f)) return null
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            if (inStep > 0) out.write((top shr 7).coerceAtMost(255))
            return out.toByteArray()
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            source.release()
        }
    }
}
