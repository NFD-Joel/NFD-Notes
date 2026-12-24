package com.xaytag.app.ui

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xaytag.app.App
import com.xaytag.app.core.Edit
import com.xaytag.app.core.History
import com.xaytag.app.core.NOTE_ORDER
import com.xaytag.app.core.Note
import com.xaytag.app.core.continueList
import com.xaytag.app.core.find
import com.xaytag.app.core.inFolder
import com.xaytag.app.data.plural
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface Place {
    data object All : Place
    data class Folder(val path: String) : Place
    data object Trash : Place
}

enum class Screen { LIST, EDITOR, SETTINGS }

data class Message(val text: String, val undo: (() -> Unit)? = null)

class NotesModel(app: Application) : AndroidViewModel(app) {
    val notes = (app as App).notes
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
            // Die Suche geht immer über alle Notizen.
            p is Place.Folder && !searching -> all.filter { it.trashed == null && it.folder == p.path }
            else -> all.filter { it.trashed == null }
        }.filterNot { it.isEmpty }
        if (searching && query.isNotBlank()) find(base.sortedWith(NOTE_ORDER), query)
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

    // ---- Auswahl

    fun trash(ids: Set<String>) {
        selection = emptySet()
        val now = System.currentTimeMillis()
        notes.change(ids) { it.copy(trashed = now, pinned = false) }
        message = Message("${plural(ids.size, "note")} moved to trash") { notes.change(ids) { it.copy(trashed = null) } }
    }

    fun restore(ids: Set<String>) {
        selection = emptySet()
        notes.change(ids) { it.copy(trashed = null) }
        message = Message("${plural(ids.size, "note")} restored")
    }

    fun erase(ids: Set<String>) {
        selection = emptySet()
        notes.remove(ids)
        message = Message("${plural(ids.size, "note")} deleted")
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

    fun new(text: String = "", title: String = "") {
        saveNow()
        val now = System.currentTimeMillis()
        val note = Note(UUID.randomUUID().toString(), title, text, (place as? Place.Folder)?.path.orEmpty(), created = now, modified = now)
        notes.put(listOf(note))
        open(note.id, true)
    }

    fun open(id: String, new: Boolean = false) {
        val note = notes[id] ?: return
        fresh = new
        openId = id
        title = note.title
        body = TextFieldValue(note.body, TextRange(if (new) note.body.length else 0))
        history = History()
        screen = Screen.EDITOR
    }

    fun typeTitle(text: String) {
        title = text.replace("\n", " ")
        saveSoon()
    }

    private fun TextFieldValue.edit() = Edit(text, selection.min, selection.max)
    private fun Edit.value() = TextFieldValue(text, TextRange(start, end))

    fun type(new: TextFieldValue) {
        val old = body
        if (new.text == old.text) {
            body = new
            return
        }
        val list = if (new.composition == null || new.text.length > old.text.length) continueList(old.text, new.edit()) else null
        history.changed(old.edit(), list != null)
        body = list?.value() ?: new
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

    fun undo() = step(history.undo(body.edit()))
    fun redo() = step(history.redo(body.edit()))
    private fun step(to: Edit?) {
        body = (to ?: return).value()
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
        saveNow()
        // Leere Notizen gar nicht erst behalten.
        if (notes[id]?.isEmpty == true) notes.remove(listOf(id))
        openId = null
        screen = Screen.LIST
    }

    override fun onCleared() = saveNow()
}
