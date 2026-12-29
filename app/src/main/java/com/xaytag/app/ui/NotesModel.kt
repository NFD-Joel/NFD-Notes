package com.xaytag.app.ui

import android.app.Activity
import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.xaytag.app.App
import com.xaytag.app.core.Attachment
import com.xaytag.app.core.Check
import com.xaytag.app.core.Drawing
import com.xaytag.app.core.Edit
import com.xaytag.app.core.History
import com.xaytag.app.core.NOTE_ORDER
import com.xaytag.app.core.Note
import com.xaytag.app.core.Stroke
import com.xaytag.app.core.continueList
import com.xaytag.app.core.find
import com.xaytag.app.core.inFolder
import com.xaytag.app.core.parseChecks
import com.xaytag.app.core.toBody
import com.xaytag.app.core.typed
import com.xaytag.app.data.addToList
import com.xaytag.app.data.takeBack
import com.xaytag.app.data.Sound
import com.xaytag.app.data.Unlock
import com.xaytag.app.data.count
import com.xaytag.app.data.stamp
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Place {
    data object All : Place
    data object Checklists : Place
    data object Recordings : Place
    data object Reminders : Place
    data class Folder(val path: String) : Place
    data object Trash : Place
}

enum class Screen { LIST, EDITOR, SETTINGS, DRAWING, RECORDER, PLAYER, CUT }

data class Message(val text: String, val action: String = "Undo", val undo: (() -> Unit)? = null)

class NotesModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as App
    val notes = app.notes
    val store get() = notes.store
    val recorder = app.recorder

    private val before: () -> Unit = { saveNow() }
    private val after: (String) -> Unit = { outside(it) }

    init {
        app.beforeOutside = before
        app.afterOutside = after
        // Android darf die App beenden, während die Kamera offen ist. Danach geht es in derselben Notiz weiter.
        saved.get<String>("open")?.let { id ->
            viewModelScope.launch {
                snapshotFlow { notes.all }.first { it != null }
                if (openId == null) open(id)
            }
        }
    }
    var screen by mutableStateOf(Screen.LIST)
        private set
    var place by mutableStateOf<Place>(Place.All)
        private set
    var searching by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
    var selection by mutableStateOf<Set<String>>(emptySet())
    var message by mutableStateOf<Message?>(null)
    var importing by mutableStateOf(false)
        private set
    var listState = LazyListState()
        private set

    val shown: List<Note> by derivedStateOf {
        val all = notes.all.orEmpty()
        val p = place
        val base = when {
            p == Place.Trash -> all.filter { it.trashed != null }
            p == Place.Checklists && !searching -> all.filter { n -> n.trashed == null && !n.recording && !n.locked && parseChecks(n.body) != null }
            p == Place.Recordings && !searching -> all.filter { n -> n.trashed == null && n.recording }
            p == Place.Reminders && !searching -> all.filter { it.trashed == null && it.remind != null }
            // Die Suche geht immer über alle Notizen.
            p is Place.Folder && !searching -> all.filter { it.trashed == null && it.folder == p.path }
            else -> all.filter { it.trashed == null }
        }.filterNot { it.isEmpty }
        if (searching && query.isNotBlank()) find(base.sortedWith(NOTE_ORDER), query)
        else if (p == Place.Reminders && !searching) base.sortedBy { it.remind }
        else if (p == Place.Trash) base.sortedByDescending { it.trashed } else base.sortedWith(NOTE_ORDER)
    }

    fun go(to: Place) {
        saveNow()
        place = to
        screen = Screen.LIST
        endSearch()
        listState = LazyListState()
    }

    fun startSearch() {
        selection = emptySet()
        searching = true
    }

    fun endSearch() {
        searching = false
        query = ""
        selection = emptySet()
    }

    fun settings() {
        screen = Screen.SETTINGS
    }

    fun back() {
        when {
            viewing != null -> viewing = null
            screen == Screen.DRAWING -> closeDrawing()
            // Die Aufnahme läuft weiter, unten in der Liste ist sie zu sehen.
            screen == Screen.RECORDER || screen == Screen.PLAYER -> screen = Screen.LIST
            screen == Screen.CUT -> closeCutter()
            screen == Screen.EDITOR -> closeEditor()
            screen == Screen.SETTINGS -> screen = Screen.LIST
            selection.isNotEmpty() -> selection = emptySet()
            searching -> endSearch()
            else -> place = Place.All
        }
    }

    val canGoBack get() = screen != Screen.LIST || selection.isNotEmpty() || searching || place != Place.All

    fun toggle(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }

    // ---- Sperren

    /** Gilt für alles Gesperrte, bis man die App verlässt. */
    var unlocked by mutableStateOf(false)
        private set
    /** Wartet auf Fingerabdruck oder PIN und läuft danach. */
    var asking by mutableStateOf<(() -> Unit)?>(null)
    private var prompting = false
    private var asked: String? = null
    /** Android öffnet gleich seine Auswahl für Fotos, Dateien oder die Kamera und kommt zurück. */
    var expecting = false
    private var left = 0L

    /** Der gerade offene Eintrag, egal auf welchem Bildschirm. */
    val current: Note? get() = when (screen) {
        Screen.EDITOR, Screen.DRAWING -> openId
        Screen.PLAYER -> playerId
        Screen.CUT -> cutting?.noteId
        else -> null
    }?.let { notes[it] }

    fun started() {
        if (expecting && (Unlock.phoneIsLocked(app) || SystemClock.elapsedRealtime() - left > 180_000)) relock()
        expecting = false
    }

    fun stopped() {
        left = SystemClock.elapsedRealtime()
        if (!expecting) relock()
    }

    private fun relock() {
        unlocked = false
        if (!prompting) asked = null
    }

    fun askOnce(id: String) {
        if (asked == id || prompting) return
        asked = id
        asking = {}
    }

    fun unlock(activity: Activity) {
        val then = asking ?: return
        asking = null
        if (prompting) return
        prompting = true
        Unlock.ask(activity, "Unlock notes") { ok, why ->
            prompting = false
            if (ok) {
                unlocked = true
                then()
            } else if (why != null) message = Message(why)
        }
    }

    /** Führt [work] sofort aus, oder erst nach dem Entsperren, wenn etwas davon gesperrt ist. */
    fun guarded(ids: Collection<String>, work: () -> Unit) {
        if (!unlocked && ids.any { notes[it]?.locked == true }) asking = work else work()
    }

    fun lock(ids: Set<String>) {
        if (!Unlock.phoneIsSecure(app)) {
            message = Message("Set up a PIN or fingerprint in Android's settings first")
            return
        }
        val on = ids.any { notes[it]?.locked == false }
        fun work() {
            selection = emptySet()
            saveNow()
            val what = countOf(ids)
            notes.change(ids) { it.copy(locked = on) }
            message = if (on && notes.backupFolder != null && notes.secret == null) Message("$what locked. Not in the backup until you set a password.", "Set up") { closeAll(); settings() }
            else Message(if (on) "$what locked" else "$what no longer locked")
        }
        // Aus dem offenen Eintrag heraus: erst zeigen, dass man selbst wieder hineinkommt.
        if (!unlocked && (!on || current != null)) asking = ::work else work()
    }

    private fun closeAll() {
        if (screen == Screen.CUT) closeCutter(true)
        if (screen == Screen.DRAWING) closeDrawing()
        if (screen == Screen.EDITOR) closeEditor()
        screen = Screen.LIST
    }

    fun leaveLocked() {
        viewing = null
        asked = null
        closeAll()
    }

    // ---- Erinnerungen

    fun remind(id: String, time: Long?, repeat: String) {
        app.reminders.done(id)
        notes.change(listOf(id)) { it.copy(remind = time, repeat = if (time == null) "" else repeat) }
        message = when {
            time == null -> Message("Reminder removed")
            !app.reminders.allowed -> Message("Allow notifications for NFD Notes, or the reminder stays silent")
            else -> Message("Reminder set for ${whenText(app, time)}")
        }
    }

    /** Aus der Benachrichtigung geöffnet: damit ist sie erledigt. */
    fun openReminder(id: String) {
        val n = notes[id]?.takeIf { it.trashed == null } ?: return
        viewing = null
        saveNow()
        closeAll()
        app.reminders.done(n.id)
        open(id)
    }

    // ---- Auswahl

    fun trash(ids: Set<String>) {
        selection = emptySet()
        // Eine leere Notiz ist nach dem Schließen schon weg.
        if (ids.none { notes[it] != null }) return
        val what = countOf(ids)
        if (Sound.current in ids.mapNotNull { notes[it]?.files?.firstOrNull()?.file }) Sound.stop()
        // Auch die laufende Aufnahme kommt so mit in den Papierkorb, statt verloren zu gehen.
        if (recorder.noteId in ids) recorder.stop()
        val now = System.currentTimeMillis()
        notes.change(ids) { it.copy(trashed = now, pinned = false) }
        message = Message("$what moved to trash") { notes.change(ids) { it.copy(trashed = null) } }
    }

    fun countOf(ids: Set<String>) = count(ids.mapNotNull { notes[it] })

    fun restore(ids: Set<String>) {
        selection = emptySet()
        notes.change(ids) { it.copy(trashed = null) }
        message = Message("${countOf(ids)} restored")
    }

    fun erase(ids: Set<String>) {
        selection = emptySet()
        val what = countOf(ids)
        notes.remove(ids)
        message = Message("$what deleted")
    }

    fun paint(ids: Set<String>, color: String) {
        selection = emptySet()
        notes.change(ids) { it.copy(color = color) }
    }

    fun pin(ids: Set<String>) {
        val on = ids.any { notes[it]?.pinned == false }
        selection = emptySet()
        notes.change(ids) { it.copy(pinned = on) }
    }

    fun move(ids: Set<String>, folder: String) {
        selection = emptySet()
        notes.change(ids) { it.copy(folder = folder) }
        message = Message("Moved to ${folder.ifEmpty { "no folder" }}")
    }

    fun renameFolder(old: String, name: String) {
        val new = (old.substringBeforeLast('/', "") + "/" + name.replace('/', ' ')).trim('/')
        notes.renameFolder(old, new)
        if ((place as? Place.Folder)?.path == old) place = Place.Folder(com.xaytag.app.core.cleanFolder(new))
    }

    fun removeFolder(path: String) {
        notes.removeFolder(path)
        if ((place as? Place.Folder)?.path?.let { inFolder(it, path) } == true) place = Place.All
    }

    fun runImport(work: suspend () -> String) {
        if (importing) return
        importing = true
        viewModelScope.launch {
            message = Message(runCatching { work() }.getOrElse { it.message ?: "Import failed" })
            importing = false
        }
    }

    fun importFolder(uri: Uri) = runImport { notes.importFolder(uri) }
    fun importFiles(uris: List<Uri>) = runImport { notes.importFiles(uris) }

    // ---- Schreiben

    var openId by mutableStateOf<String?>(null)
        private set
    var title by mutableStateOf("")
        private set
    var body by mutableStateOf(TextFieldValue())
        private set
    var history by mutableStateOf(History())
        private set
    /** Zählt hoch, damit die Knöpfe für Rückgängig neu geprüft werden. */
    var steps by mutableStateOf(0)
        private set
    var fresh = false
        private set
    private var saveJob: Job? = null

    fun new(text: String = "", title: String = "", uris: List<Uri> = emptyList()) {
        saveNow()
        val now = System.currentTimeMillis()
        val note = Note(UUID.randomUUID().toString(), title, text, (place as? Place.Folder)?.path.orEmpty(), created = now, modified = now)
        notes.put(listOf(note))
        open(note.id, uris.isEmpty())
        attach(uris)
    }

    /** Setzt Punkte auf eine vorhandene Checkliste mit diesem Namen und öffnet sie. false: Es gibt keine. */
    fun append(title: String, text: String): Boolean {
        saveNow()
        val a = notes.addToList(title, text) ?: return false
        open(a.id)
        val fresh = a.new + a.reopened
        message = Message(if (fresh.isEmpty()) "Already on the list" else "${fresh.joinToString()} added") { if (openId == a.id) saveNow(); notes.takeBack(a); if (openId == a.id) open(a.id) }
        return true
    }

    /** Aus der Meldung von Klaus. */
    fun show(id: String) {
        if (notes[id]?.takeIf { it.trashed == null } == null) { message = Message("This note no longer exists"); return }
        viewing = null
        saveNow()
        closeAll()
        open(id)
    }

    private fun outside(id: String) {
        if (openId != id || screen != Screen.EDITOR) return
        if (notes[id]?.trashed == null) open(id) else closeEditor()
    }

    fun open(id: String, new: Boolean = false) {
        val note = notes[id] ?: return
        if (note.recording) {
            playerId = id
            screen = Screen.PLAYER
            return
        }
        fresh = new
        openId = id
        saved["open"] = id
        title = note.title
        body = TextFieldValue(note.body, TextRange(if (new) note.body.length else 0))
        history = History()
        asList = parseChecks(note.body) != null
        readChecks()
        screen = Screen.EDITOR
    }

    // ---- Aufnahmen

    var playerId by mutableStateOf<String?>(null)
        private set
    /** Aufnahme, die gerade umbenannt wird. */
    var renaming by mutableStateOf<String?>(null)

    fun rename(id: String, name: String) = notes.change(listOf(id)) { it.copy(title = name) }

    // ---- Schneiden

    var cutting by mutableStateOf<AudioEdit?>(null)
        private set
    private var cutFrom = Screen.LIST

    fun canCut(a: Attachment) = a.file.substringAfterLast('.') in setOf("m4a", "aac")

    fun cut(noteId: String, a: Attachment) {
        saveNow()
        Sound.stop()
        viewModelScope.launch {
            val length = store.length(a)
            if (length < 1000) {
                message = Message(if (length == 0) "This recording can't be edited" else "This recording is too short to edit")
                return@launch
            }
            cutFrom = screen
            cutting = AudioEdit(app, viewModelScope, noteId, a, store.file(a), length)
            screen = Screen.CUT
        }
    }

    fun closeCutter(sure: Boolean = false) {
        val e = cutting ?: return
        if (e.changed && !sure) {
            e.askClose = true
            return
        }
        screen = cutFrom
        cutting = null
        e.close()
    }

    /** Das Original wird nie überschrieben, sondern ausgetauscht. So geht auch danach noch Rückgängig. */
    fun saveCut(replace: Boolean) {
        val e = cutting ?: return
        viewModelScope.launch {
            val old = e.attachment
            val name = old.name.substringBeforeLast('.') + (if (replace) "" else " (edited)") + ".m4a"
            val new = runCatching { e.result()?.let { f -> withContext(Dispatchers.IO) { f.inputStream().use { store.save(name, it) } } } }.getOrNull()
            if (new == null) {
                message = Message("The edited recording could not be saved")
                return@launch
            }
            val n = notes[e.noteId]
            closeCutter(true)
            if (n == null) return@launch
            if (replace) {
                notes.change(listOf(n.id)) { x -> x.copy(files = x.files.map { if (it == old) new else it }) }
                message = Message("Recording changed") {
                    Sound.stop()
                    notes.change(listOf(n.id)) { x -> x.copy(files = x.files.map { if (it == new) old else it }) }
                }
            } else if (n.recording) {
                val now = System.currentTimeMillis()
                val copy = n.copy(id = UUID.randomUUID().toString(), title = n.title + " (edited)", pinned = false, modified = now, rev = 1, files = listOf(new))
                notes.put(listOf(copy))
                if (screen == Screen.PLAYER) playerId = copy.id
                message = Message("Saved as a copy")
            } else {
                notes.change(listOf(n.id), touch = true) { x -> x.copy(files = x.files.flatMap { if (it == old) listOf(it, new) else listOf(it) }) }
                message = Message("Saved as a copy")
            }
        }
    }

    /** Eine Kachel will aufnehmen, die Ansicht fragt vorher nach dem Mikrofon. */
    var wantRecord by mutableStateOf(false)

    fun showRecorder() {
        closeEditor()
        screen = Screen.RECORDER
    }

    fun leaveRecorder() {
        if (screen == Screen.RECORDER) screen = Screen.LIST
    }

    fun typeTitle(text: String) {
        title = text.replace("\n", " ")
        saveSoon()
    }

    private fun TextFieldValue.edit() = Edit(text, selection.min, selection.max)
    private fun Edit.value() = TextFieldValue(text, TextRange(start, end))

    fun type(new: TextFieldValue) {
        val old = body
        val wanted = new.edit()
        // Hält die versteckten Zeichen in Ordnung.
        val out = typed(old.edit(), wanted)
        if (out.text == old.text) {
            body = if (out == wanted) new else TextFieldValue(out.text, if (new.selection.reversed) TextRange(out.end, out.start) else TextRange(out.start, out.end))
            return
        }
        val list = if (new.composition == null || out.text.length > old.text.length) continueList(old.text, out) else null
        if (new.text != old.text) history.changed(old.edit(), list != null)
        body = list?.value() ?: if (out == wanted) new else out.value()
        steps++
        saveSoon()
    }

    /** Ein Knopf aus der Leiste. */
    fun apply(how: (Edit) -> Edit) {
        val old = body.edit()
        val new = how(old)
        if (new == old) return
        if (new.text != old.text) history.changed(old, true)
        body = new.value()
        steps++
        saveSoon()
    }

    // ---- Checkliste

    /** Steht erst beim Öffnen fest, damit die Ansicht nicht mitten im Schreiben umspringt. */
    var asList by mutableStateOf(false)
        private set
    var checks by mutableStateOf<List<CheckRow>>(emptyList())
        private set
    var focusCheck by mutableStateOf<Int?>(null)
    private var nextCheck = 0
    private fun row(c: Check) = CheckRow(nextCheck++, c)

    private fun readChecks() {
        val old = checks
        checks = if (!asList) emptyList() else parseChecks(body.text).orEmpty().mapIndexed { i, c -> old.getOrNull(i)?.copy(check = c) ?: row(c) }
    }

    fun showAsList(on: Boolean) {
        asList = on
        checks = emptyList()
        readChecks()
    }

    fun startChecks() {
        asList = true
        checks = emptyList()
        setChecks(listOf(row(Check(""))), true)
        focusCheck = checks[0].id
    }

    private fun setChecks(new: List<CheckRow>, own: Boolean) {
        history.changed(body.edit(), own)
        checks = new
        body = TextFieldValue(new.map { it.check }.toBody())
        steps++
        saveSoon()
    }

    fun typedIn(old: TextFieldValue, new: TextFieldValue): TextFieldValue = typed(old.edit(), new.edit()).let { if (it == new.edit()) new else it.value() }

    fun editCheck(id: Int, text: String) {
        if (checks.any { it.id == id && it.check.text != text }) setChecks(checks.map { if (it.id == id) it.copy(check = it.check.copy(text = text)) else it }, false)
    }

    fun toggleCheck(id: Int) = setChecks(checks.map { if (it.id == id) it.copy(check = it.check.copy(done = !it.check.done)) else it }, true)
    fun uncheckAll() = setChecks(checks.map { it.copy(check = it.check.copy(done = false)) }, true)

    fun removeDone() {
        setChecks(checks.filter { !it.check.done }, true)
        message = Message("Done items deleted") { undo() }
    }

    fun addCheck() {
        // Ein leerer Punkt reicht, statt noch einen anzulegen.
        val empty = checks.firstOrNull { !it.check.done && it.check.text.isBlank() }
        val new = empty ?: row(Check(""))
        if (empty == null) {
            val at = checks.indexOfLast { !it.check.done } + 1
            setChecks(checks.toMutableList().apply { add(at, new) }, true)
        }
        focusCheck = new.id
    }

    /** Enter mitten im Punkt: Der Rest kommt in einen neuen darunter. */
    fun splitCheck(id: Int, before: String, after: String) {
        val i = checks.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return
        if (before.isBlank() && after.isBlank()) return
        val new = row(Check(after, false, checks[i].check.indent))
        setChecks(checks.toMutableList().apply { set(i, checks[i].copy(check = checks[i].check.copy(text = before))); add(i + 1, new) }, true)
        focusCheck = new.id
    }

    fun pasteChecks(id: Int, text: String) {
        val i = checks.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return
        val lines = text.split('\n')
        if (lines.size == 2 && lines[1].isBlank()) return splitCheck(id, lines[0], "")
        val parts = lines.filter { it.isNotBlank() }.map { l -> parseChecks(l)?.single() ?: Check(l.trim()) }
        if (parts.isEmpty()) return
        val new = parts.mapIndexed { n, c -> if (n == 0) checks[i].copy(check = checks[i].check.copy(text = c.text)) else row(c) }
        setChecks(checks.toMutableList().apply { removeAt(i); addAll(i, new) }, true)
        focusCheck = new.last().id
    }

    fun removeCheck(id: Int) {
        val i = checks.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return
        val before = checks.take(i).lastOrNull { it.check.done == checks[i].check.done }
        setChecks(checks.filter { it.id != id }, true)
        focusCheck = before?.id
    }

    fun undo() = step(history.undo(body.edit()))
    fun redo() = step(history.redo(body.edit()))
    private fun step(to: Edit?) {
        body = (to ?: return).value()
        readChecks()
        steps++
        saveSoon()
    }

    private fun saveSoon() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(400)
            saveNow()
        }
    }

    fun saveNow() {
        saveJob?.cancel()
        val id = openId ?: return
        val t = title
        val b = body.text
        notes.change(listOf(id), touch = true) { it.copy(title = t, body = b) }
    }

    fun closeEditor() {
        val id = openId ?: return
        // Leere Punkte am Ende nicht behalten.
        if (asList && checks.any { it.check.text.isBlank() }) body = TextFieldValue(checks.map { it.check }.filter { it.text.isNotBlank() }.toBody())
        saveNow()
        // Leere Notizen gar nicht erst behalten.
        if (notes[id]?.isEmpty == true && recorder.noteId != id) notes.remove(listOf(id))
        openId = null
        saved.remove<String>("open")
        Sound.stop()
        screen = Screen.LIST
    }

    override fun onCleared() {
        // Eine neue Ansicht kann schon übernommen haben
        if (app.beforeOutside === before) app.beforeOutside = {}
        if (app.afterOutside === after) app.afterOutside = {}
        saveNow()
        Sound.stop()
        cutting?.close()
    }

    // ---- Anhänge

    /** Wie viele Dateien gerade kopiert werden. */
    var adding by mutableStateOf(0)
        private set
    var viewing by mutableStateOf<Pair<List<Attachment>, Int>?>(null)
        private set

    fun view(list: List<Attachment>, a: Attachment) {
        viewing = list to list.indexOf(a).coerceAtLeast(0)
    }

    fun closeView() {
        viewing = null
    }

    private fun addTo(id: String, work: () -> List<Attachment>) {
        adding++
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { work() } }
                .onSuccess { new -> if (new.isNotEmpty()) notes.change(listOf(id), touch = true) { it.copy(files = it.files + new) } }
                .onFailure { message = Message(it.message ?: "Could not add the file") }
            adding--
        }
    }

    fun attach(uris: List<Uri>) {
        val id = openId ?: return
        // Jede einzeln, damit eine unlesbare Datei die anderen nicht aufhält.
        uris.forEach { uri -> addTo(id) { listOf(store.take(uri)) } }
    }

    fun newPhoto(): Uri {
        val dir = File(getApplication<Application>().cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "Photo ${stamp()}.jpg")
        saved["photo"] = file.path
        return FileProvider.getUriForFile(getApplication(), "${getApplication<Application>().packageName}.files", file)
    }

    fun photoTaken(ok: Boolean) {
        val file = saved.remove<String>("photo")?.let(::File) ?: return
        val id = openId ?: saved.get<String>("open")
        if (!ok || id == null || file.length() == 0L) file.delete()
        else addTo(id) { listOf(file.inputStream().use { store.save(file.name, it) }).also { file.delete() } }
    }

    /** [own]: eigenständige Aufnahme im gerade offenen Ordner. Sonst kommt sie in die offene Notiz. */
    fun record(own: Boolean) {
        if (recorder.active) {
            message = Message("A recording is already running")
            return
        }
        saveNow()
        val id = if (own) null else openId ?: return
        if (!recorder.start(id, if (own) (place as? Place.Folder)?.path.orEmpty() else "")) message = Message("The microphone can't be used right now")
        else if (own) screen = Screen.RECORDER
    }

    fun detach(id: String, a: Attachment) {
        val at = notes[id]?.files?.indexOf(a) ?: return
        if (Sound.current == a.file) Sound.stop()
        notes.change(listOf(id), touch = true) { it.copy(files = it.files - a) }
        message = Message("${a.name} removed") { notes.change(listOf(id)) { n -> n.copy(files = n.files.toMutableList().apply { add(at.coerceIn(0, size), a) }) } }
    }

    // ---- Zeichnen

    var strokes by mutableStateOf<List<Stroke>>(emptyList())
        private set
    var drawHeight by mutableStateOf(0f)
        private set
    private var drawingFile: Attachment? = null
    private var drawingSaved: List<Stroke> = emptyList()
    private var strokesBack by mutableStateOf<List<List<Stroke>>>(emptyList())
    private var strokesForward by mutableStateOf<List<List<Stroke>>>(emptyList())
    val canUndoStroke get() = strokesBack.isNotEmpty()
    val canRedoStroke get() = strokesForward.isNotEmpty()

    fun draw(a: Attachment?) {
        saveNow()
        val old = a?.let { store.drawing(it) }
        if (a != null && old == null) {
            message = Message("This picture can't be edited here")
            return
        }
        drawingFile = a
        strokes = old?.strokes.orEmpty()
        drawingSaved = strokes
        drawHeight = old?.height ?: 0f
        strokesBack = emptyList()
        strokesForward = emptyList()
        screen = Screen.DRAWING
    }

    /** Ein neues Blatt bekommt die Form des Bildschirms. */
    fun sizeDrawing(height: Float) {
        if (drawHeight == 0f) drawHeight = height
    }

    private fun step(before: List<Stroke>, after: List<Stroke>) {
        strokesBack = (strokesBack + listOf(before)).takeLast(200)
        strokesForward = emptyList()
        strokes = after
    }

    fun addStroke(s: Stroke) = step(strokes, strokes + s)
    fun showStrokes(list: List<Stroke>) {
        strokes = list
    }
    fun erased(before: List<Stroke>, after: List<Stroke>) {
        if (after.size != before.size) step(before, after)
    }

    fun undoStroke() {
        val last = strokesBack.lastOrNull() ?: return
        strokesBack = strokesBack.dropLast(1)
        strokesForward = strokesForward + listOf(strokes)
        strokes = last
    }

    fun redoStroke() {
        val next = strokesForward.lastOrNull() ?: return
        strokesForward = strokesForward.dropLast(1)
        strokesBack = strokesBack + listOf(strokes)
        strokes = next
    }

    /** Jede Fassung wird eine neue Datei und ersetzt die alte in der Notiz. */
    private fun saveDrawing() {
        val id = openId ?: return
        if (screen != Screen.DRAWING || strokes == drawingSaved || drawHeight == 0f) return
        val old = drawingFile
        if (strokes.isEmpty()) {
            if (old != null) notes.change(listOf(id), touch = true) { it.copy(files = it.files - old) }
            drawingFile = null
        } else {
            val svg = Drawing(drawHeight, strokes).toSvg()
            val new = runCatching { store.save(old?.name ?: "Drawing ${stamp()}.svg") { it.writeText(svg) } }.getOrElse {
                message = Message(it.message ?: "Could not save the drawing")
                return
            }
            notes.change(listOf(id), touch = true) { n -> n.copy(files = if (old in n.files) n.files.map { if (it == old) new else it } else n.files + new) }
            drawingFile = new
        }
        drawingSaved = strokes
    }

    fun closeDrawing() {
        saveDrawing()
        screen = Screen.EDITOR
    }

    fun pause() {
        saveNow()
        saveDrawing()
    }
}
