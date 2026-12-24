package com.xaytag.app.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Size
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.xaytag.app.core.Attachment
import com.xaytag.app.core.Drawing
import com.xaytag.app.core.FileKind
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Dateien der Notizen im privaten Speicher der App. */
class Attachments(private val context: Context) {
    val dir = File(context.filesDir, "attachments").apply { mkdirs() }
    fun file(a: Attachment) = File(dir, a.file)

    /** Schreibt erst in eine Nebendatei, damit nie ein halber Anhang übrig bleibt. */
    fun save(name: String, write: (File) -> Unit): Attachment {
        val a = Attachment.named(name)
        val part = File(dir, a.file + ".part")
        try {
            write(part)
            if (!part.renameTo(file(a))) throw IOException("Could not save $name")
        } finally {
            part.delete()
        }
        return a
    }

    fun save(name: String, input: InputStream): Attachment = save(name) { part ->
        part.outputStream().use { out ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (dir.usableSpace < 50_000_000) throw IOException("Not enough space for $name")
            }
        }
    }

    fun take(uri: Uri): Attachment {
        val resolver = context.contentResolver
        var name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "File"
        if ('.' !in name) resolver.getType(uri)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }?.let { name += ".$it" }
        return (resolver.openInputStream(uri) ?: throw IOException("$name can't be read")).use { save(name, it) }
    }

    /** Entfernt Dateien, die seit einem Tag zu keiner Notiz mehr gehören. */
    fun clean(used: Set<String>) {
        val limit = System.currentTimeMillis() - 86_400_000L
        dir.listFiles()?.filter { it.name !in used && it.lastModified() < limit }?.forEach { it.delete() }
        miniDir.listFiles()?.filter { it.name !in used && it.lastModified() < limit }?.forEach { it.delete() }
    }

    fun uri(a: Attachment): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file(a), a.name)

    fun mime(a: Attachment): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(a.file.substringAfterLast('.', "")) ?: "application/octet-stream"

    /** false: keine App dafür da. */
    fun open(from: Context, a: Attachment): Boolean = try {
        from.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(a), mime(a)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    fun shareIntent(files: List<Attachment>, text: String?, subject: String?): Intent {
        val uris = files.map(::uri)
        val send = if (uris.size > 1) Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        else Intent(Intent.ACTION_SEND).apply { uris.firstOrNull()?.let { putExtra(Intent.EXTRA_STREAM, it) } }
        send.type = if (files.isEmpty()) "text/plain" else files.map(::mime).distinct().singleOrNull() ?: "*/*"
        if (!text.isNullOrBlank()) send.putExtra(Intent.EXTRA_TEXT, text)
        if (!subject.isNullOrBlank()) send.putExtra(Intent.EXTRA_SUBJECT, subject)
        if (uris.isNotEmpty()) {
            send.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, null)
    }

    fun drawing(a: Attachment): Drawing? = runCatching { Drawing.fromSvg(file(a).readText()) }.getOrNull()

    private val lengths = ConcurrentHashMap<String, Int>()

    /** Länge einer Aufnahme in Millisekunden, 0 wenn unbekannt. */
    fun knownLength(a: Attachment) = lengths[a.file] ?: 0
    suspend fun length(a: Attachment): Int = lengths[a.file] ?: withContext(Dispatchers.IO) {
        runCatching { MediaMetadataRetriever().use { it.setDataSource(file(a).path); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toInt() } }.getOrNull()?.also { lengths[a.file] = it } ?: 0
    }

    private val miniDir = File(context.filesDir, "minis").apply { mkdirs() }
    private val minis = ConcurrentHashMap<String, ByteArray>()
    fun knownMini(a: Attachment): ByteArray? = minis[a.file]

    fun saveMini(a: Attachment, levels: ByteArray) {
        val m = AudioFiles.shrink(levels) ?: return
        minis[a.file] = m
        runCatching { File(miniDir, a.file).writeBytes(m) }
    }

    /** Wellenform für die Liste. Lange Aufnahmen von anderswo bleiben ohne, das Berechnen würde zu lange dauern. */
    suspend fun mini(a: Attachment): ByteArray? = minis[a.file] ?: withContext(Dispatchers.IO) {
        val kept = File(miniDir, a.file)
        if (kept.isFile) return@withContext kept.readBytes().takeIf { it.isNotEmpty() }?.also { minis[a.file] = it }
        if (length(a) !in 500..300_000) return@withContext null
        limit.withPermit { runCatching { AudioFiles.wave(context, file(a)) { true } }.getOrNull() }?.let { saveMini(a, it) }
        minis[a.file]
    }

    // ---- Vorschaubilder

    private val limit = Semaphore(3)
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount / 1024
    }

    fun cached(a: Attachment, size: Int): Bitmap? = cache.get("${a.file}|$size")

    suspend fun picture(a: Attachment, size: Int): Bitmap? = cached(a, size) ?: withContext(Dispatchers.IO) {
        limit.withPermit {
            runCatching {
                when (a.kind) {
                    FileKind.IMAGE -> ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(a))) { d, info, _ ->
                        val f = minOf(1f, size.toFloat() / maxOf(info.size.width, info.size.height))
                        d.setTargetSize(maxOf(1, (info.size.width * f).toInt()), maxOf(1, (info.size.height * f).toInt()))
                    }
                    FileKind.VIDEO -> ThumbnailUtils.createVideoThumbnail(file(a), Size(size, size), null)
                    FileKind.DRAWING -> drawing(a)?.let { render(it, size) }
                    else -> null
                }
            }.getOrNull()?.also { cache.put("${a.file}|$size", it) }
        }
    }

    private fun render(d: Drawing, size: Int): Bitmap {
        val f = size / maxOf(1000f, d.height)
        val bitmap = Bitmap.createBitmap(maxOf(1, (1000 * f).toInt()), maxOf(1, (d.height * f).toInt()), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.scale(f, f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        d.strokes.forEach { s ->
            paint.color = s.color
            paint.strokeWidth = s.width
            val path = Path().apply {
                moveTo(s.points[0], s.points[1])
                if (s.points.size == 2) lineTo(s.points[0] + 0.1f, s.points[1]) else for (i in 2 until s.points.size step 2) lineTo(s.points[i], s.points[i + 1])
            }
            canvas.drawPath(path, paint)
        }
        return bitmap
    }
}
