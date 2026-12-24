package com.xaytag.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.xaytag.app.core.ATTACHMENTS
import com.xaytag.app.core.Backup
import com.xaytag.app.core.FileTree
import com.xaytag.app.core.Note
import com.xaytag.app.core.Parsed
import com.xaytag.app.core.Sealed
import com.xaytag.app.core.Secret
import com.xaytag.app.core.WrongPassword
import com.xaytag.app.core.cleanFolder
import com.xaytag.app.core.inFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Alle Notizen im Arbeitsspeicher, jede Änderung geht sofort in die Datenbank.
 * Nur vom Hauptthread benutzen. Geschrieben wird der Reihe nach im Hintergrund.
 */
class Notes(private val context: Context) {
    val store = Attachments(context)
    private val db = Database(context)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var all by mutableStateOf<List<Note>?>(null)
        private set
    var folders by mutableStateOf<List<String>>(emptyList())
        private set
    var backupFolder by mutableStateOf(prefs.getString("backup", null)?.let(Uri::parse))
        private set
    var lastBackup by mutableStateOf(prefs.getLong("lastBackup", 0))
        private set
    var backupError by mutableStateOf<String?>(null)
        private set
    var backingUp by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    /** Farbige Quadrate in den Listen. Aus: alles bleibt grau, die gewählten Farben bleiben gespeichert. */
    var accents by mutableStateOf(prefs.getBoolean("accents", true))
        private set

    fun showAccents(on: Boolean) {
        accents = on
        prefs.edit { putBoolean("accents", on) }
    }

    var trashDays by mutableStateOf(prefs.getInt("trashDays", 30))
        private set
    var hintClosed by mutableStateOf(prefs.getBoolean("hintClosed", false))
        private set
    private var backupJob: Job? = null
    /** Ist die App gerade zu sehen? */
    var visible = false
    var onLoaded: () -> Unit = {}
    /** Nach jeder Änderung, für die Erinnerungen. */
    var onChanged: () -> Unit = {}
    /** Fertig, sobald die Notizen gelesen sind. */
    val ready = CompletableDeferred<Unit>()

    /** Schlüssel für Gesperrtes in der Sicherung. Das Passwort selbst wird nicht gespeichert. */
    var secret by mutableStateOf(readSecret())
        private set
    /** Verschlüsselte Einträge aus einem Import, die noch auf ihr Passwort warten. */
    var waiting by mutableStateOf<Waiting?>(null)

    class Waiting(val tree: FileTree, val paths: List<List<String>>)

    /** Wartet, bis alles bisher Geänderte auf dem Speicher ist. */
    suspend fun flush() = withContext(disk) {}

    init {
        scope.launch {
            runCatching { withContext(disk) { db.notes() to db.folders() } }.onSuccess { (notes, dirs) ->
                all = notes
                folders = withParents(dirs + notes.map { it.folder })
                emptyOldTrash()
                val used = all.orEmpty().flatMapTo(HashSet()) { n -> n.files.map { it.file } }
                write { store.clean(used) }
                ready.complete(Unit)
                onLoaded()
                backup()
            }.onFailure { error = "Your notes could not be read: ${it.message}" }
        }
    }

    private fun write(work: () -> Unit) {
        scope.launch {
            runCatching { withContext(disk) { work() } }.onFailure { error = "Could not save: ${it.message}" }
        }
    }

    operator fun get(id: String): Note? = all?.firstOrNull { it.id == id }

    private fun withParents(paths: List<String>): List<String> = paths.filter { it.isNotEmpty() }.flatMap { p ->
        val parts = p.split('/')
        parts.indices.map { parts.subList(0, it + 1).joinToString("/") }
    }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)

    fun put(changed: List<Note>) {
        if (changed.isEmpty()) return
        val byId = changed.associateBy { it.id }
        val old = all.orEmpty()
        val known = old.mapTo(HashSet()) { it.id }
        all = old.map { byId[it.id] ?: it } + changed.filter { it.id !in known }
        val dirs = withParents(folders + changed.map { it.folder })
        val newDirs = dirs != folders
        folders = dirs
        write {
            db.put(changed)
            if (newDirs) db.setFolders(dirs)
        }
        onChanged()
    }

    /** [touch]: Inhalt geändert, die Notiz rückt nach oben. */
    fun change(ids: Collection<String>, touch: Boolean = false, how: (Note) -> Note) {
        val now = System.currentTimeMillis()
        val set = ids.toSet()
        put(all.orEmpty().filter { it.id in set }.mapNotNull { n ->
            how(n).takeIf { it != n }?.copy(rev = n.rev + 1, modified = if (touch) now else n.modified)
        })
    }

    fun remove(ids: Collection<String>) {
        val set = ids.toSet()
        all = all.orEmpty().filterNot { it.id in set }
        write { db.remove(set) }
        onChanged()
    }

    fun keepTrash(days: Int) {
        trashDays = days
        prefs.edit { putInt("trashDays", days) }
        emptyOldTrash()
    }

    fun closeHint() {
        hintClosed = true
        prefs.edit { putBoolean("hintClosed", true) }
    }

    private fun emptyOldTrash() {
        if (trashDays <= 0) return
        val limit = System.currentTimeMillis() - trashDays * 86_400_000L
        all.orEmpty().filter { (it.trashed ?: Long.MAX_VALUE) < limit }.map { it.id }.let { if (it.isNotEmpty()) remove(it) }
    }

    // ---- Ordner

    fun addFolder(path: String) {
        val clean = cleanFolder(path)
        if (clean.isEmpty()) return
        folders = withParents(folders + clean)
        saveFolders()
    }

    private fun saveFolders() {
        val dirs = folders
        write { db.setFolders(dirs) }
    }

    fun renameFolder(old: String, new: String) {
        val target = cleanFolder(new)
        if (target.isEmpty() || target == old || inFolder(target, old)) return
        fun moved(p: String) = if (inFolder(p, old)) target + p.removePrefix(old) else p
        folders = withParents(folders.map(::moved))
        saveFolders()
        change(all.orEmpty().filter { inFolder(it.folder, old) }.map { it.id }) { it.copy(folder = moved(it.folder)) }
    }

    /** Die Notizen darin rutschen eine Ebene höher, gelöscht wird keine. */
    fun removeFolder(path: String) {
        val up = path.substringBeforeLast('/', "")
        change(all.orEmpty().filter { inFolder(it.folder, path) }.map { it.id }) { it.copy(folder = up) }
        folders = folders.filterNot { inFolder(it, path) }
        saveFolders()
    }

    // ---- Sicherung und Import

    fun chooseBackup(uri: Uri?) {
        backupFolder?.let { runCatching { context.contentResolver.releasePersistableUriPermission(it, FLAGS) } }
        if (uri != null) context.contentResolver.takePersistableUriPermission(uri, FLAGS)
        backupFolder = uri
        backupError = null
        lastBackup = 0
        prefs.edit { putString("backup", uri?.toString()); putLong("lastBackup", 0) }
        write { db.clearSaved() }
        backup()
    }

    fun backup() {
        val folder = backupFolder ?: return
        val notes = all ?: return
        if (backupJob?.isActive == true) return
        val key = secret
        backingUp = true
        backupJob = scope.launch {
            val result = runCatching {
                withContext(disk) { Backup.run(SafTree(context, folder), notes, db.saved(), { File(store.dir, it) }, key, File(context.cacheDir, "sealed.tmp"), db::setSaved) }
            }
            backingUp = false
            result.onSuccess {
                backupError = null
                lastBackup = System.currentTimeMillis()
                prefs.edit { putLong("lastBackup", lastBackup) }
                // Während der Sicherung kam noch etwas dazu.
                if (all !== notes && all != notes || key !== secret) {
                    backupJob = null
                    backup()
                }
            }.onFailure {
                backupError = if (it is SecurityException || it is IllegalArgumentException) "The backup folder is gone. Choose it again." else it.message ?: "Backup failed"
            }
        }
    }

    suspend fun importFolder(uri: Uri): String {
        val tree = SafTree(context, uri)
        val found = withContext(Dispatchers.IO) { Backup.read(tree) }
        val text = take(found.notes, found.skipped, tree, found.files, found.sounds)
        if (found.locked.isEmpty()) return text
        val key = secret
        // Eigene Sicherung mit demselben Passwort: nicht noch einmal fragen.
        val same = key != null && runCatching { withContext(Dispatchers.IO) { open(tree, found.locked[0]) { Sealed.head(it) } }.let { (n, salt) -> n == key.iterations && salt.contentEquals(key.salt) } }.getOrDefault(false)
        if (same) return text + ", " + unseal(Waiting(tree, found.locked)) { _, _ -> key!! }
        waiting = Waiting(tree, found.locked)
        return text
    }

    private fun <T> open(tree: FileTree, path: List<String>, use: (InputStream) -> T): T {
        val temp = File(context.cacheDir, "sealed.in")
        try {
            tree.get(path, temp)
            return temp.inputStream().buffered().use(use)
        } finally {
            temp.delete()
        }
    }

    private suspend fun unseal(w: Waiting, key: (Int, ByteArray) -> Secret): String {
        var failed = 0
        val found = withContext(Dispatchers.IO) {
            w.paths.mapNotNull { path ->
                try {
                    val s = open(w.tree, path) { Sealed.head(it) }.let { (n, salt) -> key(n, salt) }
                    val note = open(w.tree, path) { input -> Sealed.read(input, s) { File(store.dir, it) } }
                    Parsed(note.id, note)
                } catch (e: WrongPassword) {
                    // Nur ein Teil mit anderem Passwort: den Rest trotzdem holen.
                    if (w.paths.size == 1 || path == w.paths[0]) throw e
                    failed++
                    null
                } catch (_: Exception) {
                    failed++
                    null
                }
            }
        }
        val m = Backup.merge(all.orEmpty(), found)
        put(m.add + m.update)
        return listOfNotNull(
            "${plural(m.add.size, "locked item")} restored", m.update.size.takeIf { it > 0 }?.let { "$it updated" },
            m.same.takeIf { it > 0 }?.let { "$it already here" }, failed.takeIf { it > 0 }?.let { "$it could not be opened" },
        ).joinToString(", ")
    }

    /** Öffnet die wartenden Einträge. Wirft [WrongPassword]. */
    suspend fun unlockImport(password: String): String {
        val w = waiting ?: return ""
        val keys = HashMap<String, Secret>()
        val text = unseal(w) { n, salt -> keys.getOrPut("$n:${salt.contentToString()}") { Secret.of(password, n, salt) } }
        waiting = null
        if (secret == null) keys.values.firstOrNull()?.let(::keepSecret)
        return text
    }

    // ---- Passwort für Gesperrtes in der Sicherung

    private fun readSecret(): Secret? {
        fun bytes(name: String) = prefs.getString(name, null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        return Secret(prefs.getInt("secretRounds", 0).takeIf { it > 0 } ?: return null, bytes("secretSalt") ?: return null, bytes("secretKey") ?: return null)
    }

    private fun keepSecret(s: Secret?) {
        secret = s
        fun text(b: ByteArray?) = b?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
        prefs.edit { putInt("secretRounds", s?.iterations ?: 0); putString("secretSalt", text(s?.salt)); putString("secretKey", text(s?.key)) }
        backup()
    }

    suspend fun setPassword(password: String) = keepSecret(withContext(Dispatchers.Default) { Secret.create(password) })
    fun removePassword() = keepSecret(null)

    suspend fun importFiles(uris: List<Uri>): String {
        var skipped = 0
        val found = withContext(Dispatchers.IO) {
            uris.mapNotNull { uri ->
                runCatching {
                    val (name, time) = context.contentResolver.query(
                        uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null,
                    )!!.use { it.moveToFirst(); it.getString(0) to it.getLong(1) }
                    Backup.parseFile(name, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }, "", time)
                }.getOrNull().also { if (it == null) skipped++ }
            }
        }
        return take(found, skipped, null, emptyList(), emptyMap())
    }

    private suspend fun take(found: List<Parsed>, skipped: Int, tree: FileTree?, files: List<List<String>>, sounds: Map<String, List<String>>): String {
        val m = Backup.merge(all.orEmpty(), found)
        var missing = 0
        // Anhänge zuerst holen, damit keine Notiz auf eine fehlende Datei zeigt.
        val ready = withContext(Dispatchers.IO) {
            (m.add + m.update).map { n ->
                val own = n.files.filter { a ->
                    val target = store.file(a)
                    if (target.isFile) return@filter true
                    val part = File(store.dir, a.file + ".part")
                    runCatching {
                        tree!!.get(sounds[a.file] ?: listOf(ATTACHMENTS, a.file), part)
                        if (!part.renameTo(target)) throw IOException()
                    }.onFailure { part.delete(); missing++ }.isSuccess
                }
                val foreign = m.refs[n.id].orEmpty().mapNotNull { ref ->
                    runCatching {
                        val path = Backup.resolve(ref, n.folder, files) ?: throw IOException()
                        store.save(path.last()) { tree!!.get(path, it) }
                    }.onFailure { missing++ }.getOrNull()
                }
                n.copy(files = own + foreign)
            }.filterNot { it.isEmpty || it.recording && it.files.isEmpty() }
        }
        put(ready)
        val parts = listOfNotNull(
            "${count(m.add)} imported", m.update.size.takeIf { it > 0 }?.let { "$it updated" },
            m.same.takeIf { it > 0 }?.let { "$it already here" }, skipped.takeIf { it > 0 }?.let { "${plural(it, "other file")} skipped" },
            missing.takeIf { it > 0 }?.let { "${plural(it, "attachment")} not found" },
        )
        return parts.joinToString(", ")
    }

    companion object {
        private const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}

/** "2 notes", "1 recording" oder gemischt "3 items". */
fun count(list: Collection<Note>) = plural(list.size, noun(list))
fun noun(list: Collection<Note>) = if (list.none { it.recording }) "note" else if (list.all { it.recording }) "recording" else "item"

fun plural(count: Int, noun: String) = if (count == 1) "1 $noun" else "$count ${noun}s"
