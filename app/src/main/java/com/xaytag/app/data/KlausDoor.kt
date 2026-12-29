package com.xaytag.app.data

import android.content.Intent
import com.xaytag.app.core.*
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Was auf eine Liste kam: neue Punkte und solche, die schon abgehakt waren. */
class Added(val id: String, val new: List<String>, val reopened: List<String>)

/** Setzt Punkte auf eine vorhandene Checkliste mit diesem Namen. null: Es gibt keine. */
fun Notes.addToList(title: String, text: String): Added? {
    val wanted = parseChecks(text)?.map { it.text.trim() }?.filter { it.isNotBlank() } ?: return null
    val note = all.orEmpty().filter { it.trashed == null && !it.locked && !it.recording && parseChecks(it.body) != null && sameList(it.heading, title) }.maxByOrNull { it.modified } ?: return null
    val now = parseChecks(note.body)!!.filter { it.text.isNotBlank() }
    // Steht es schon offen darauf, nicht doppelt. Abgehaktes wird wieder offen.
    val add = wanted.filter { w -> now.none { it.text.equals(w, true) } }
    val again = now.filter { c -> c.done && wanted.any { it.equals(c.text, true) } }.map { it.text }
    change(listOf(note.id), touch = true) { it.copy(body = (now.map { c -> if (c.text in again) c.copy(done = false) else c } + add.map { Check(it) }).toBody()) }
    return Added(note.id, add, again)
}
/** Nimmt nur zurück, was dazukam. Was inzwischen sonst geändert wurde, bleibt. */
fun Notes.takeBack(a: Added) = change(listOf(a.id), touch = true) { n ->
    val left = a.new.toMutableList()
    n.copy(body = (parseChecks(n.body) ?: return@change n).filterNot { c -> left.remove(c.text) }.map { c -> if (c.text in a.reopened) c.copy(done = true) else c }.toBody())
}

class KlausDoor : Door() {
    private suspend fun settle() { kotlinx.coroutines.yield(); app.notes.flush() }
    override suspend fun add(i: Intent): Done? {
        val notes = app.notes; notes.ready.await(); app.beforeOutside()
        val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(500_000).trim(); val title = i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().take(200).trim()
        val items = parseChecks(text)?.map { it.text.trim() }?.filter { it.isNotBlank() }
        if (text.isEmpty() || items != null && items.isEmpty()) return null
        val old = if (i.getBooleanExtra("com.xaytag.notes.APPEND", false)) notes.addToList(title, text) else null
        if (old != null) {
            app.afterOutside(old.id); settle(); notes.backup()
            val name = notes[old.id]!!.heading; val fresh = old.new + old.reopened
            return Done(old.id, if (fresh.isEmpty()) "Already on $name" else "Added to $name", fresh.ifEmpty { items.orEmpty() }.joinToString(), JSONObject().put("id", old.id).put("new", JSONArray(old.new)).put("reopened", JSONArray(old.reopened)).toString())
        }
        val now = System.currentTimeMillis(); val note = Note(UUID.randomUUID().toString(), title, text, "", created = now, modified = now)
        notes.put(listOf(note)); settle(); notes.backup()
        return Done(note.id, if (items != null) title.ifEmpty { "New checklist" } else "Note saved", items?.joinToString() ?: text, JSONObject().put("note", note.id).toString())
    }
    override suspend fun undo(what: String) {
        val notes = app.notes; notes.ready.await(); app.beforeOutside(); val o = JSONObject(what)
        fun list(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        val note = o.optString("note")
        if (note.isNotEmpty()) { notes.change(listOf(note)) { it.copy(trashed = System.currentTimeMillis()) }; app.afterOutside(note) }
        else { val a = Added(o.getString("id"), list("new"), list("reopened")); notes.takeBack(a); app.afterOutside(a.id) }
        settle()
    }
}
