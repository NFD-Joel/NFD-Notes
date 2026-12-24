package com.xaytag.app.core

import java.io.File
import java.io.IOException

/** Ordner für die Sicherung. In der App ein vom Nutzer gewählter Ordner, in Tests ein normaler. */
interface FileTree {
    data class Entry(val name: String, val isDir: Boolean, val modified: Long)

    /** Leer, wenn es den Ordner nicht gibt. */
    fun list(dir: List<String>): List<Entry>
    fun read(path: List<String>): ByteArray
    fun write(path: List<String>, data: ByteArray)
    fun delete(path: List<String>)

    /** Ganze Dateien, ohne sie in den Arbeitsspeicher zu laden. */
    fun put(path: List<String>, source: File)
    fun get(path: List<String>, target: File)
}

/** Was zuletzt wohin gesichert wurde. */
data class Saved(val path: String, val rev: Long)

const val TRASH_FOLDER = "Trash"
private const val FILE_KEY = "file:"
private const val INDEX_KEY = "index:recordings"
private val INDEX = listOf(ATTACHMENTS, "recordings.tsv")
const val MAX_IMPORT = 1_000_000

private fun fileBase(note: Note) = cleanSegment(note.heading).take(60).trim().trim('.').ifEmpty { "Untitled" }

/**
 * Aufnahmen liegen in der Sicherung als normale Tondateien in ihrem Ordner. Was nicht in den Dateinamen passt,
 * steht in einer kleinen Liste daneben.
 */
internal data class Listed(val path: String, val note: Note)

internal fun writeIndex(list: List<Listed>): String = list.sortedBy { it.path }.joinToString("") { (path, n) ->
    fun c(s: String) = s.replace(Regex("[\\t\\r\\n]"), " ")
    listOf(path, n.id, c(n.title), n.folder, n.created, n.modified, n.trashed ?: "", if (n.pinned) 1 else 0, n.files.first().file, c(n.files.first().name), n.remind ?: "", n.repeat, n.color).joinToString("\t") + "\n"
}

internal fun readIndex(text: String): List<Listed> = text.split('\n').mapNotNull { l ->
    val p = l.split('\t')
    if (p.size !in setOf(10, 12, 13) || runCatching { java.util.UUID.fromString(p[1]) }.isFailure || '/' in p[8] || p[8].isBlank() || p[8].startsWith(".")) return@mapNotNull null
    Listed(p[0], Note(p[1], p[2], "", cleanFolder(p[3]), p[7] == "1", p[4].toLongOrNull() ?: return@mapNotNull null, p[5].toLongOrNull() ?: return@mapNotNull null, p[6].toLongOrNull(), files = listOf(Attachment(p[8], p[9])), recording = true, remind = p.getOrNull(10)?.toLongOrNull(), repeat = cleanRepeat(p.getOrNull(11).orEmpty()), color = cleanColor(p.getOrNull(12))))
}

object Backup {
    /**
     * Schreibt nur, was sich geändert hat, und liefert den neuen Stand. [keep] bekommt jeden Schritt sofort,
     * damit ein Abbruch nichts durcheinanderbringt. Fremde Dateien im Ordner werden nie angefasst.
     * Gesperrtes kommt nur verschlüsselt hinein. Ohne [secret] gar nicht, und eine frühere lesbare Fassung verschwindet.
     * [temp]: Platz für eine verschlüsselte Datei, bevor sie in den Ordner kommt.
     */
    fun run(tree: FileTree, notes: List<Note>, saved: Map<String, Saved>, local: (String) -> File, secret: Secret? = null, temp: File? = null, keep: (String, Saved?) -> Unit): Int {
        var changes = 0
        val taken = HashMap<String, String>()
        fun isItem(key: String) = !key.startsWith(FILE_KEY) && key != INDEX_KEY
        val places = HashMap<String, String>()
        saved.filterKeys(::isItem).forEach { (id, s) -> places[id] = s.path }
        saved.filterKeys(::isItem).forEach { (id, s) -> taken[s.path.lowercase()] = id }
        val listings = HashMap<List<String>, MutableSet<String>>()
        fun names(dir: List<String>) = listings.getOrPut(dir) { tree.list(dir).mapTo(HashSet()) { it.name.lowercase() } }
        val index by lazy {
            if (INDEX.last() in names(listOf(ATTACHMENTS))) runCatching { readIndex(String(tree.read(INDEX), Charsets.UTF_8)).associate { it.path to it.note } }.getOrDefault(emptyMap()) else emptyMap()
        }
        fun isOurs(path: List<String>, id: String) = if (!path.last().endsWith(".md")) index[path.joinToString("/")]?.id == id else runCatching {
            fromMarkdown(String(tree.read(path), Charsets.UTF_8), path.last(), "", 0).id == id
        }.getOrDefault(false)

        val copied = HashSet<String>()
        for (note in notes) {
            if (note.isEmpty) continue
            if (note.locked) {
                if (secret == null || temp == null) continue
                val path = listOf(LOCKED_FOLDER, "${note.id}.$SEALED_EXT")
                val key = path.joinToString("/")
                val rev = note.rev * 1_000_003 + secret.id
                val was = saved[note.id] ?: index.entries.firstOrNull { it.value.id == note.id }?.let { Saved(it.key, -1) }
                if (was?.path == key && was.rev == rev && path.last().lowercase() in names(path.dropLast(1))) continue
                try {
                    temp.outputStream().buffered().use { Sealed.write(note, secret, local, it) }
                    tree.put(path, temp)
                } finally {
                    temp.delete()
                }
                names(path.dropLast(1)) += path.last().lowercase()
                keep(note.id, Saved(key, rev))
                changes++
                if (was != null && was.path != key) {
                    removeOwn(tree, was.path.split('/'), note.id)
                    taken.remove(was.path.lowercase())
                }
                continue
            }
            val sound = if (note.recording) note.files.firstOrNull()?.let { local(it.file) } ?: continue else null
            val ext = if (note.recording) note.files[0].file.substringAfterLast('.') else "md"
            // Anhänge zuerst, damit kein Link ins Leere zeigt.
            if (sound == null) for (a in note.files) {
                if (!copied.add(a.file)) continue
                val there = FILE_KEY + a.file in saved && a.file.lowercase() in names(listOf(ATTACHMENTS))
                val source = local(a.file)
                if (there || !source.isFile) continue
                val path = listOf(ATTACHMENTS, a.file)
                tree.put(path, source)
                names(listOf(ATTACHMENTS)) += a.file.lowercase()
                keep(FILE_KEY + a.file, Saved(path.joinToString("/"), 1))
                changes++
            }
            // Nach einer Neuinstallation weiß nur noch die Liste, welche Tondatei wem gehört.
            val old = saved[note.id] ?: index.entries.firstOrNull { sound != null && it.value.id == note.id }?.let { Saved(it.key, -1) }
            val dir = if (note.trashed != null) listOf(TRASH_FOLDER) else note.folder.split('/').filter { it.isNotEmpty() }
            val base = fileBase(note)
            val oldPath = old?.path?.split('/')
            val stays = oldPath != null && oldPath.dropLast(1) == dir &&
                Regex(Regex.escape(base) + "( \\(\\d+\\))?\\." + ext).matches(oldPath.last()) && oldPath.last().lowercase() in names(dir)
            if (stays && old.rev == note.rev) continue
            val path = if (stays) oldPath else {
                var n = 0
                var candidate: List<String>
                while (true) {
                    candidate = dir + (if (n == 0) "$base.$ext" else "$base ($n).$ext")
                    val owner = taken[candidate.joinToString("/").lowercase()]
                    val exists = candidate.last().lowercase() in names(dir)
                    if (owner == note.id || (owner == null && (!exists || isOurs(candidate, note.id)))) break
                    n++
                }
                candidate
            }
            if (sound == null) tree.write(path, toMarkdown(note, path.size - 1).toByteArray())
            // Geschnitten: gleicher Platz, aber andere Tondatei.
            else if (!stays || index[path.joinToString("/")]?.files?.first()?.file != note.files[0].file) {
                if (!sound.isFile) continue
                tree.put(path, sound)
            }
            names(dir) += path.last().lowercase()
            val key = path.joinToString("/")
            taken[key.lowercase()] = note.id
            places[note.id] = key
            keep(note.id, Saved(key, note.rev))
            changes++
            // Erst die neue Datei schreiben, dann die alte entfernen.
            if (oldPath != null && old.path.lowercase() != key.lowercase()) {
                removeOwn(tree, oldPath, note.id)
                names(oldPath.dropLast(1)) -= oldPath.last().lowercase()
                taken.remove(old.path.lowercase())
            }
        }
        // Endgültig gelöschte Notizen verschwinden auch aus der Sicherung.
        val alive = notes.filterNot { it.isEmpty || it.locked && secret == null }.mapTo(HashSet()) { it.id }
        saved.filterKeys { it !in alive && isItem(it) }.forEach { (id, s) ->
            removeOwn(tree, s.path.split('/'), id)
            keep(id, null)
            changes++
        }
        val list = writeIndex(notes.filter { it.recording && !it.locked && it.files.isNotEmpty() }.mapNotNull { n -> places[n.id]?.takeIf { !it.endsWith(".md") }?.let { Listed(it, n) } })
        val before = saved[INDEX_KEY]
        if (list.isNotEmpty() || before != null) {
            val rev = list.hashCode().toLong()
            if (before?.rev != rev || INDEX.last() !in names(listOf(ATTACHMENTS))) {
                tree.write(INDEX, list.toByteArray())
                keep(INDEX_KEY, Saved(INDEX.joinToString("/"), rev))
            }
        }
        val used = notes.filterNot { it.recording || it.locked }.flatMapTo(HashSet()) { n -> n.files.map { it.file } }
        saved.keys.filter { it.startsWith(FILE_KEY) && it.removePrefix(FILE_KEY) !in used }.forEach { key ->
            val name = key.removePrefix(FILE_KEY)
            if (name.lowercase() in names(listOf(ATTACHMENTS))) tree.delete(listOf(ATTACHMENTS, name))
            keep(key, null)
            changes++
        }
        return changes
    }

    private fun removeOwn(tree: FileTree, path: List<String>, id: String) {
        val name = path.last()
        if (tree.list(path.dropLast(1)).none { !it.isDir && it.name.equals(name, true) }) return
        // Tondateien tragen keine ID in sich. Hier stehen nur Pfade, die diese App selbst geschrieben hat.
        val own = !name.endsWith(".md") || runCatching { fromMarkdown(String(tree.read(path), Charsets.UTF_8), name, "", 0).id == id }.getOrDefault(false)
        if (own) tree.delete(path)
    }

    /** [files]: alle anderen Dateien, nach Pfad, für Bilder in fremden Notizen. */
    data class Found(val notes: List<Parsed>, val folders: List<String>, val skipped: Int, val files: List<List<String>> = emptyList(), val sounds: Map<String, List<String>> = emptyMap(), val locked: List<List<String>> = emptyList())

    /** Liest einen Ordner mit allen Unterordnern. Versteckte Ordner bleiben außen vor. */
    fun read(tree: FileTree): Found {
        val out = ArrayList<Parsed>()
        val folders = ArrayList<String>()
        val files = ArrayList<List<String>>()
        var skipped = 0
        fun walk(dir: List<String>, depth: Int) {
            if (depth > 20) return
            tree.list(dir).sortedBy { it.name.lowercase() }.forEach { e ->
                if (e.name.startsWith(".")) return@forEach
                val path = dir + e.name
                if (e.isDir) {
                    walk(path, depth + 1)
                    return@forEach
                }
                if (!isText(e.name)) {
                    files += path
                    return@forEach
                }
                val note = runCatching { parseFile(e.name, tree.read(path), dir.joinToString("/"), e.modified) }.getOrNull()
                if (note == null) skipped++ else {
                    out += note
                    if (note.note.folder.isNotEmpty()) folders += note.note.folder
                }
            }
        }
        walk(emptyList(), 0)
        val sounds = HashMap<String, List<String>>()
        if (INDEX in files) {
            val left = files.filter { it.first() != ATTACHMENTS && Attachment(it.last(), "").kind == FileKind.AUDIO }.associateBy { it.joinToString("/").lowercase() }.toMutableMap()
            fun add(p: Parsed, path: List<String>) {
                out += p
                sounds[p.note.files[0].file] = path
                if (p.note.folder.isNotEmpty()) folders += p.note.folder
            }
            runCatching { readIndex(String(tree.read(INDEX), Charsets.UTF_8)) }.getOrDefault(emptyList()).forEach { l -> left.remove(l.path.lowercase())?.let { add(Parsed(l.note.id, l.note), it) } }
            // Am Computer umbenannt, verschoben oder dazugelegt.
            left.values.forEach { path ->
                val a = Attachment.named(path.last())
                val now = System.currentTimeMillis()
                add(Parsed(null, Note(java.util.UUID.randomUUID().toString(), path.last().substringBeforeLast('.'), "", cleanFolder(path.dropLast(1).joinToString("/")), created = now, modified = now, files = listOf(a), recording = true)), path)
            }
        }
        return Found(out, folders.distinct(), skipped, files.filter { it != INDEX && !sealed(it) }, sounds, files.filter(::sealed))
    }

    private fun sealed(path: List<String>) = path.last().endsWith(".$SEALED_EXT", true)

    private fun isText(name: String) = name.substringAfterLast('.', "").lowercase() in setOf("md", "markdown", "txt", "text")

    /** Sucht die Datei zu einem Verweis: erst vom Ordner der Notiz aus, dann vom Hauptordner, dann nur nach dem Namen. */
    fun resolve(ref: Ref, folder: String, files: List<List<String>>): List<String>? {
        val raw = ref.target.substringBefore('?')
        val decoded = runCatching { java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrDefault(raw)
        fun walk(from: List<String>): List<String>? {
            val at = from.toMutableList()
            decoded.replace('\\', '/').split('/').forEach { s ->
                when (s) {
                    "", "." -> {}
                    ".." -> if (at.isEmpty()) return null else at.removeAt(at.lastIndex)
                    else -> at += s
                }
            }
            return at
        }
        val index = files.associateBy { it.joinToString("/").lowercase() }
        val dir = folder.split('/').filter { it.isNotEmpty() }
        return listOf(dir, emptyList()).firstNotNullOfOrNull { d -> walk(d)?.let { index[it.joinToString("/").lowercase()] } }
            ?: files.firstOrNull { it.last().equals(decoded.substringAfterLast('/'), true) }
    }

    /** null: keine Textdatei. */
    fun parseFile(name: String, data: ByteArray, folder: String, time: Long): Parsed? {
        if (!isText(name)) return null
        if (data.size > MAX_IMPORT) throw IOException("$name is too large")
        val text = readText(data.inputStream())?.text ?: return null
        return fromMarkdown(text, name, folder, if (time > 0) time else System.currentTimeMillis())
    }

    data class Merge(val add: List<Note>, val update: List<Note>, val same: Int, val refs: Map<String, List<Ref>> = emptyMap())

    /**
     * Eigene Notizen werden an ihrer ID erkannt. Eine ältere Fassung überschreibt nie eine neuere.
     * Fremde Dateien, die genau so schon da sind, kommen nicht doppelt dazu.
     */
    fun merge(have: List<Note>, found: List<Parsed>): Merge {
        val byId = have.associateBy { it.id }
        val texts = have.mapTo(HashSet()) { Triple(it.title, it.body, it.folder) }
        val add = LinkedHashMap<String, Note>()
        val update = ArrayList<Note>()
        val refs = HashMap<String, List<Ref>>()
        var same = 0
        for (p in found) {
            val n = p.note
            val mine = if (p.id != null) byId[n.id] else null
            when {
                n.isEmpty && p.refs.isEmpty() -> same++
                mine != null -> if (n.modified > mine.modified && (n.copy(rev = 0) != mine.copy(rev = 0))) update += n.copy(rev = mine.rev + 1) else same++
                p.id == null && !texts.add(Triple(n.title, n.body, n.folder)) -> same++
                p.id != null && (add[n.id]?.modified ?: Long.MIN_VALUE) >= n.modified -> same++
                else -> {
                    add[n.id] = n
                    if (p.refs.isNotEmpty()) refs[n.id] = p.refs
                }
            }
        }
        return Merge(add.values.toList(), update, same, refs)
    }
}
