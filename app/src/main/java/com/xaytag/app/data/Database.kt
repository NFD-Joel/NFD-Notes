package com.xaytag.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.xaytag.app.core.Note
import com.xaytag.app.core.Saved
import com.xaytag.app.core.decodeFiles
import com.xaytag.app.core.encodeFiles
import com.xaytag.app.core.wasRecording

class Database(context: Context, name: String = "notes.db") : SQLiteOpenHelper(context, name, null, 5) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE notes (id TEXT PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL, folder TEXT NOT NULL, " +
                "pinned INTEGER NOT NULL, created INTEGER NOT NULL, modified INTEGER NOT NULL, trashed INTEGER, rev INTEGER NOT NULL, " +
                "files TEXT NOT NULL DEFAULT '', recording INTEGER NOT NULL DEFAULT 0, " +
                "locked INTEGER NOT NULL DEFAULT 0, remind INTEGER, repeat TEXT NOT NULL DEFAULT '', color TEXT NOT NULL DEFAULT '')",
        )
        db.execSQL("CREATE TABLE folders (path TEXT PRIMARY KEY)")
        // Merkt sich endgültig gelöschte Notizen, damit der spätere Abgleich sie nicht zurückholt.
        db.execSQL("CREATE TABLE gone (id TEXT PRIMARY KEY, time INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE saved (id TEXT PRIMARY KEY, path TEXT NOT NULL, rev INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        // 2: Anhänge
        if (old < 2) db.execSQL("ALTER TABLE notes ADD COLUMN files TEXT NOT NULL DEFAULT ''")
        if (old < 3) db.execSQL("ALTER TABLE notes ADD COLUMN recording INTEGER NOT NULL DEFAULT 0")
        // 4: Sperren und Erinnerungen
        if (old < 4) {
            db.execSQL("ALTER TABLE notes ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE notes ADD COLUMN remind INTEGER")
            db.execSQL("ALTER TABLE notes ADD COLUMN repeat TEXT NOT NULL DEFAULT ''")
        }
        // 5: Farbakzente
        if (old < 5) db.execSQL("ALTER TABLE notes ADD COLUMN color TEXT NOT NULL DEFAULT ''")
        // 3: Aufnahmen sind keine Notizen mehr. Erst hier, denn zum Lesen müssen alle Spalten da sein.
        if (old < 3) {
            read(db).filter(::wasRecording).forEach { db.execSQL("UPDATE notes SET recording=1, rev=rev+1 WHERE id=?", arrayOf(it.id)) }
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    fun notes(): List<Note> = read(readableDatabase)

    private fun read(db: SQLiteDatabase): List<Note> = db.query("notes", null, null, null, null, null, null).use { c ->
        fun i(name: String) = c.getColumnIndexOrThrow(name)
        generateSequence { if (c.moveToNext()) c else null }.map {
            Note(
                it.getString(i("id")), it.getString(i("title")), it.getString(i("body")), it.getString(i("folder")), it.getInt(i("pinned")) == 1,
                it.getLong(i("created")), it.getLong(i("modified")), if (it.isNull(i("trashed"))) null else it.getLong(i("trashed")), it.getLong(i("rev")), decodeFiles(it.getString(i("files"))), it.getInt(i("recording")) == 1,
                it.getInt(i("locked")) == 1, if (it.isNull(i("remind"))) null else it.getLong(i("remind")), it.getString(i("repeat")), it.getString(i("color")),
            )
        }.toList()
    }

    fun put(list: List<Note>) = change { db ->
        list.forEach { n ->
            db.insertWithOnConflict(
                "notes", null,
                ContentValues().apply {
                    put("id", n.id); put("title", n.title); put("body", n.body); put("folder", n.folder); put("pinned", if (n.pinned) 1 else 0)
                    put("created", n.created); put("modified", n.modified); put("trashed", n.trashed); put("rev", n.rev); put("files", encodeFiles(n.files)); put("recording", if (n.recording) 1 else 0)
                    put("locked", if (n.locked) 1 else 0); put("remind", n.remind); put("repeat", n.repeat); put("color", n.color)
                },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
            db.delete("gone", "id=?", arrayOf(n.id))
        }
    }

    fun remove(ids: Collection<String>) = change { db ->
        ids.forEach { id ->
            db.delete("notes", "id=?", arrayOf(id))
            db.insertWithOnConflict("gone", null, ContentValues().apply { put("id", id); put("time", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun folders(): List<String> = readableDatabase.rawQuery("SELECT path FROM folders", null).use { c ->
        generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList()
    }

    fun setFolders(paths: Collection<String>) = change { db ->
        db.delete("folders", null, null)
        paths.forEach { db.insertWithOnConflict("folders", null, ContentValues().apply { put("path", it) }, SQLiteDatabase.CONFLICT_IGNORE) }
    }

    fun saved(): Map<String, Saved> = readableDatabase.rawQuery("SELECT id, path, rev FROM saved", null).use { c ->
        generateSequence { if (c.moveToNext()) c.getString(0) to Saved(c.getString(1), c.getLong(2)) else null }.toMap()
    }

    fun setSaved(id: String, saved: Saved?) {
        if (saved == null) writableDatabase.delete("saved", "id=?", arrayOf(id))
        else writableDatabase.insertWithOnConflict(
            "saved", null, ContentValues().apply { put("id", id); put("path", saved.path); put("rev", saved.rev) }, SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun clearSaved() {
        writableDatabase.delete("saved", null, null)
    }

    private fun change(work: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            work(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
