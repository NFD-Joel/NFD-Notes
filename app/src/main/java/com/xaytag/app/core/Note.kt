package com.xaytag.app.core

import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Eine Notiz. [id] bleibt für immer gleich und [rev] zählt jede Änderung, damit ein späterer Abgleich
 * mit dem Server weiß, was neu ist. [folder] ist ein Pfad wie "Arbeit/Projekte", leer heißt: kein Ordner.
 */
data class Note(
    val id: String,
    val title: String = "",
    val body: String = "",
    val folder: String = "",
    val pinned: Boolean = false,
    val created: Long,
    val modified: Long,
    val trashed: Long? = null,
    val rev: Long = 1,
    val files: List<Attachment> = emptyList(),
    /** Aufnahme statt Notiz: genau eine Tondatei, kein Text. Liegt aber in denselben Ordnern. */
    val recording: Boolean = false,
    /** Nur mit Fingerabdruck oder PIN zu öffnen. */
    val locked: Boolean = false,
    /** Erinnerung. Ohne Wiederholung bleibt sie nach dem Termin stehen, bis sie erledigt ist. */
    val remind: Long? = null,
    val repeat: String = "",
    /** Farbakzent, einer aus [COLORS] oder leer. */
    val color: String = "",
) {
    val isEmpty get() = title.isBlank() && body.isBlank() && files.isEmpty()

    /** Titel, der auch ohne Entsperren zu sehen ist. Nie etwas aus dem Text. */
    val publicTitle get() = if (!locked) heading else title.trim().ifEmpty { if (recording) "Locked recording" else "Locked note" }

    /** Überschrift in der Liste. Ohne Titel zählt die erste Zeile mit Text. */
    val heading: String get() = title.trim().ifEmpty { body.lineSequence().map(::plainLine).firstOrNull { it.isNotBlank() } ?: files.firstOrNull()?.name.orEmpty() }

    val preview: String get() {
        val lines = body.lineSequence().map(::plainLine).filter { it.isNotBlank() }
        return (if (title.isBlank()) lines.drop(1) else lines).take(4).joinToString("  ").take(200)
    }
}

/** Bis 0.3.15 war eine Aufnahme eine Notiz ohne Text. Erkannt daran, dass beide im selben Moment entstanden sind. */
fun wasRecording(n: Note): Boolean {
    val a = n.files.singleOrNull()?.takeIf { n.body.isBlank() && it.kind == FileKind.AUDIO && !n.recording } ?: return false
    val stamp = Regex("Recording (\\d{4}-\\d\\d-\\d\\d \\d\\d\\.\\d\\d\\.\\d\\d)\\.\\w+").matchEntire(a.name)?.groupValues?.get(1) ?: return false
    if (n.title == "Recording ${stamp.dropLast(3)}") return true
    val began = runCatching { java.time.LocalDateTime.parse(stamp, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull() ?: return false
    return n.title.isNotBlank() && kotlin.math.abs(n.created - began) < 5000
}

/** Tondatei mit dem Namen, den die Aufnahme in der App hat. */
fun namedSound(n: Note): Attachment? = n.files.firstOrNull()?.let { it.copy(name = cleanSegment(n.title).ifEmpty { "Recording" } + "." + it.file.substringAfterLast('.')) }

/** Nur bekannte Farben aus einer Datei übernehmen. */
fun cleanColor(name: String?) = name?.takeIf { it in COLORS }.orEmpty()

/** Angepinnte zuerst, dann die zuletzt geänderten. */
val NOTE_ORDER: Comparator<Note> = compareByDescending<Note> { it.pinned }.thenByDescending { it.modified }.thenBy { it.id }

fun inFolder(folder: String, parent: String) = folder == parent || folder.startsWith("$parent/")

fun find(notes: List<Note>, query: String): List<Note> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return notes.filter { n ->
        // Bei gesperrten verrät die Suche nicht, was darin steht.
        val text = if (n.locked) "${n.title}\n${n.folder}".lowercase() else "${n.title}\n${n.body}\n${n.folder}\n${n.files.joinToString("\n") { it.name }}".lowercase()
        words.all { it in text }
    }.sortedByDescending { n -> words.count { it in n.title.lowercase() } }
}

/** Ordnername ohne Zeichen, die auf Speicherkarten oder unter Windows nicht gehen. */
fun cleanSegment(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f\\u007f]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(80).trim()

fun cleanFolder(path: String): String = path.split('/').map(::cleanSegment).filter { it.isNotEmpty() }.joinToString("/")

// ---- Markdown-Datei mit Kopf, für Sicherung und Import

/** Kopf im üblichen Format, den auch andere Programme lesen. Der Text darunter bleibt genau erhalten. */
/** [full]: mit allem, was sonst schon am Platz der Datei zu erkennen ist. */
fun toMarkdown(note: Note, depth: Int = 0, full: Boolean = false): String = buildString {
    append("---\n")
    append("id: ${note.id}\n")
    append("title: ${quote(note.title)}\n")
    append("created: ${Instant.ofEpochMilli(note.created)}\n")
    append("modified: ${Instant.ofEpochMilli(note.modified)}\n")
    if (note.pinned) append("pinned: true\n")
    if (note.trashed != null) {
        append("trashed: ${Instant.ofEpochMilli(note.trashed)}\n")
    }
    if (note.trashed != null || full) append("folder: ${quote(note.folder)}\n")
    if (full && note.recording) append("recording: true\n")
    if (note.color.isNotEmpty()) append("color: ${note.color}\n")
    if (note.remind != null) append("remind: ${Instant.ofEpochMilli(note.remind)}\n")
    if (note.remind != null && note.repeat.isNotEmpty()) append("repeat: ${note.repeat}\n")
    append("---\n")
    append(note.body)
    append(attachmentBlock(note.files, depth))
}

private fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\""
private fun unquote(s: String): String {
    val t = s.trim()
    if (t.length >= 2 && t.first() == '"' && t.last() == '"') return t.substring(1, t.length - 1).replace(Regex("\\\\(.)")) { it.groupValues[1] }
    if (t.length >= 2 && t.first() == '\'' && t.last() == '\'') return t.substring(1, t.length - 1).replace("''", "'")
    return t
}

private fun time(s: String?): Long? = s?.let {
    try {
        Instant.parse(it.trim()).toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}

/** Liest eigene Sicherungen und fremde Markdown- oder Textdateien. [id] ist null, wenn die Datei nicht von hier stammt. */
data class Parsed(val id: String?, val note: Note, val refs: List<Ref> = emptyList())

fun fromMarkdown(text: String, fileName: String, folder: String, fileTime: Long): Parsed {
    val clean = text.replace("\r\n", "\n").removePrefix("\uFEFF")
    val head = HashMap<String, String>()
    var body = clean
    if (clean.startsWith("---\n")) {
        val end = clean.indexOf("\n---\n", 3)
        val last = clean.length - 4
        val stop = if (end >= 0) end else if (last >= 3 && clean.endsWith("\n---")) last else -1
        val lines = if (stop >= 0) clean.substring(4, maxOf(4, stop)).split('\n') else emptyList()
        // Nur ein echter Kopf aus "name: wert", keine Trennlinie im Text.
        if (stop >= 0 && lines.isNotEmpty() && lines.all { it.isBlank() || Regex("^\\s*[\\w-]+\\s*:.*|^\\s*-\\s.*|^\\s+.*").matches(it) }) {
            lines.forEach { l -> l.indexOf(':').takeIf { it > 0 }?.let { head[l.substring(0, it).trim().lowercase()] = l.substring(it + 1).trim() } }
            body = clean.substring(minOf(clean.length, stop + 5))
        }
    }
    val own = head["id"]?.takeIf { runCatching { java.util.UUID.fromString(it) }.isSuccess }
    var title = head["title"]?.let(::unquote).orEmpty()
    if (own == null && title.isEmpty()) {
        // Fremde Dateien: erste Überschrift wird der Titel, sonst der Dateiname.
        val first = Regex("^\\s*# +(.+?)\\s*#*\\s*(\\n|$)").find(body)
        if (first != null) {
            title = first.groupValues[1]
            body = body.substring(first.range.last + 1).trimStart('\n')
        } else title = fileName.substringBeforeLast('.')
    }
    val (plain, files) = if (own != null) splitAttachments(body) else body to emptyList()
    val (text2, refs) = if (own == null) takeRefs(plain) else plain to emptyList()
    val modified = time(head["modified"] ?: head["updated"]) ?: fileTime
    val trashed = if (own != null) time(head["trashed"]) else null
    val remind = if (own != null) time(head["remind"]) else null
    return Parsed(
        own,
        Note(
            id = own ?: java.util.UUID.randomUUID().toString(), title = title, body = text2, files = files,
            folder = cleanFolder(if (own != null) head["folder"]?.let(::unquote) ?: folder else folder),
            pinned = head["pinned"] == "true", created = time(head["created"]) ?: modified, modified = modified, trashed = trashed,
            recording = own != null && head["recording"] == "true", remind = remind, repeat = if (remind != null) cleanRepeat(head["repeat"].orEmpty()) else "",
            color = if (own != null) cleanColor(head["color"]) else "",
        ),
        refs,
    )
}
