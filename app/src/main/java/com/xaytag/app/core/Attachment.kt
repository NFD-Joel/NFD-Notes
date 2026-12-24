package com.xaytag.app.core

import java.util.UUID

enum class FileKind { IMAGE, VIDEO, AUDIO, DRAWING, OTHER }

/**
 * Anhang einer Notiz. [file] ist der Name im Speicher der App und ändert sich nie, der Inhalt auch nicht.
 * Eine geänderte Zeichnung bekommt eine neue Datei. So muss die Sicherung jede Datei nur einmal kopieren.
 */
data class Attachment(val file: String, val name: String) {
    val kind: FileKind get() = when (file.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "bmp" -> FileKind.IMAGE
        "mp4", "mkv", "webm", "mov", "3gp", "m4v" -> FileKind.VIDEO
        "m4a", "mp3", "ogg", "opus", "wav", "flac", "aac", "amr" -> FileKind.AUDIO
        "svg" -> FileKind.DRAWING
        else -> FileKind.OTHER
    }

    companion object {
        /** Neuer Name, der in jedem Link und auf jedem Speicher ohne Sonderzeichen auskommt. */
        fun named(name: String): Attachment {
            val clean = name.replace(Regex("[\\r\\n\\t]"), " ").trim().ifEmpty { "File" }
            val dot = clean.lastIndexOf('.').takeIf { it > 0 && clean.length - it in 2..10 } ?: clean.length
            val base = clean.substring(0, dot).replace(Regex("[^\\p{L}\\p{N}-]+"), "_").trim('_').take(50).ifEmpty { "file" }
            val ext = clean.substring(dot).replace(Regex("[^A-Za-z0-9.]"), "").lowercase()
            return Attachment(UUID.randomUUID().toString().replace("-", "").take(12) + "-" + base + ext, clean)
        }
    }
}

const val ATTACHMENTS = "attachments"
private const val BLOCK = "\n\n<!-- attachments -->\n"
private val LINE = Regex("!?\\[(.*)]\\((?:\\.\\./)*$ATTACHMENTS/([^)/\\s]+)\\)")

/** Anhänge als normale Links unter dem Text. [depth]: wie viele Ordner tief die Notiz liegt. */
internal fun attachmentBlock(files: List<Attachment>, depth: Int): String {
    if (files.isEmpty()) return ""
    return BLOCK + files.joinToString("\n") { a ->
        val label = a.name.replace('[', '(').replace(']', ')')
        val picture = if (a.kind == FileKind.IMAGE || a.kind == FileKind.DRAWING) "!" else ""
        "$picture[$label](${"../".repeat(depth)}$ATTACHMENTS/${a.file})"
    }
}

/** Trennt den Block wieder vom Text. */
internal fun splitAttachments(body: String): Pair<String, List<Attachment>> {
    val at = body.lastIndexOf(BLOCK)
    if (at < 0) return body to emptyList()
    val lines = body.substring(at + BLOCK.length).trimEnd('\n').split('\n')
    val files = lines.map { l -> LINE.matchEntire(l)?.let { Attachment(it.groupValues[2], it.groupValues[1]) } ?: return body to emptyList() }
    return body.substring(0, at) to files
}

fun encodeFiles(files: List<Attachment>): String = files.joinToString("\n") { "${it.file}\t${it.name}" }
fun decodeFiles(text: String): List<Attachment> = text.split('\n').filter { '\t' in it }.map { Attachment(it.substringBefore('\t'), it.substringAfter('\t')) }

/** Verweis auf eine Datei in einer fremden Notiz, etwa ein Bild aus Obsidian oder Joplin. */
data class Ref(val target: String, val label: String)

private val FOREIGN = Regex("!\\[\\[([^]|#\\n]+)(?:[|#][^]\\n]*)?]]|(!?)\\[([^]\\n]*)]\\(<?([^)>\\n]+?)>?(?:\\s+\"[^\"]*\")?\\)")

/** Nimmt Bilder und verlinkte Dateien aus dem Text und liefert sie getrennt. Webadressen und Links zu Notizen bleiben stehen. */
fun takeRefs(body: String): Pair<String, List<Ref>> {
    val refs = ArrayList<Ref>()
    val text = FOREIGN.replace(body) { m ->
        val target = m.groupValues[1].ifEmpty { m.groupValues[4] }.trim()
        val picture = m.groupValues[1].isNotEmpty() || m.groupValues[2].isNotEmpty()
        val ext = target.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        if (Regex("^[A-Za-z][A-Za-z0-9+.-]*:|^#").containsMatchIn(target) || ext.isEmpty() || ext in setOf("md", "markdown", "html", "htm")) return@replace m.value
        val label = m.groupValues[3].trim()
        refs += Ref(target, label)
        if (picture) "" else label
    }
    return (if (refs.isEmpty()) body else text.replace(Regex("\n{3,}"), "\n\n").trim('\n')) to refs
}
