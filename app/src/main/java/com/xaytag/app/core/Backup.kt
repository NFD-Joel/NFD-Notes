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
const val MAX_IMPORT = 1_000_000

private fun fileBase(note: Note) = cleanSegment(note.heading).take(60).trim().trim('.').ifEmpty { "Untitled" }

object Backup {
    /**
     * Schreibt nur, was sich geändert hat, und liefert den neuen Stand. [keep] bekommt jeden Schritt sofort,
     * damit ein Abbruch nichts durcheinanderbringt. Fremde Dateien im Ordner werden nie angefasst.
     */
    fun run(tree: FileTree, notes: List<Note>, saved: Map<String, Saved>, local: (String) -> File, keep: (String, Saved?) -> Unit): Int {
        var changes = 0
        val taken = HashMap<String, String>()
        saved.filterKeys { !it.startsWith(FILE_KEY) }.forEach { (id, s) -> taken[s.path.lowercase()] = id }
        val listings = HashMap<List<String>, MutableSet<String>>()
        fun names(dir: List<String>) = listings.getOrPut(dir) { tree.list(dir).mapTo(HashSet()) { it.name.lowercase() } }
        fun isOurs(path: List<String>, id: String) = runCatching {
            fromMarkdown(String(tree.read(path), Charsets.UTF_8), path.last(), "", 0).id == id
        }.getOrDefault(false)

        val copied = HashSet<String>()
        for (note in notes) {
            if (note.isEmpty) continue
            // Anhänge zuerst, damit kein Link ins Leere zeigt.
            for (a in note.files) {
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
            val old = saved[note.id]
            val dir = if (note.trashed != null) listOf(TRASH_FOLDER) else note.folder.split('/').filter { it.isNotEmpty() }
            val base = fileBase(note)
            val oldPath = old?.path?.split('/')
            val stays = oldPath != null && oldPath.dropLast(1) == dir &&
                Regex(Regex.escape(base) + "( \\(\\d+\\))?\\.md").matches(oldPath.last()) && oldPath.last().lowercase() in names(dir)
            if (stays && old.rev == note.rev) continue
            val path = if (stays) oldPath else {
                var n = 0
                var candidate: List<String>
                while (true) {
                    candidate = dir + (if (n == 0) "$base.md" else "$base ($n).md")
                    val owner = taken[candidate.joinToString("/").lowercase()]
                    val exists = candidate.last().lowercase() in names(dir)
                    if (owner == note.id || (owner == null && (!exists || isOurs(candidate, note.id)))) break
                    n++
                }
                candidate
            }
            tree.write(path, toMarkdown(note, path.size - 1).toByteArray())
            names(dir) += path.last().lowercase()
            val key = path.joinToString("/")
            taken[key.lowercase()] = note.id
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
        val alive = notes.filterNot { it.isEmpty }.mapTo(HashSet()) { it.id }
        saved.filterKeys { it !in alive && !it.startsWith(FILE_KEY) }.forEach { (id, s) ->
            removeOwn(tree, s.path.split('/'), id)
            keep(id, null)
            changes++
        }
        val used = notes.flatMapTo(HashSet()) { n -> n.files.map { it.file } }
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
        val own = runCatching { fromMarkdown(String(tree.read(path), Charsets.UTF_8), name, "", 0).id == id }.getOrDefault(false)
        if (own) tree.delete(path)
    }

    /** [files]: alle anderen Dateien, nach Pfad, für Bilder in fremden Notizen. */
    data class Found(val notes: List<Parsed>, val folders: List<String>, val skipped: Int, val files: List<List<String>> = emptyList())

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
        return Found(out, folders.distinct(), skipped, files)
    }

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
