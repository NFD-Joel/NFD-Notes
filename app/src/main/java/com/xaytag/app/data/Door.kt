package com.xaytag.app.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import com.xaytag.app.App
import com.xaytag.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Eingang für Klaus: trägt ohne Nachfrage ein. Deshalb kommt nur NFD Voice herein, erkannt an seiner Signatur.
 * Alle anderen Apps können weiterhin nur etwas vorschlagen, das der Nutzer selbst speichert.
 */
abstract class Door : ContentProvider() {
    /** [id] öffnet später den Eintrag, [undo] macht ihn rückgängig. */
    class Done(val id: String, val title: String, val text: String, val undo: String)

    protected val app get() = context!!.applicationContext as App
    /** null: Es fehlt etwas, dann öffnet Klaus die App zum Ergänzen. */
    protected abstract suspend fun add(i: Intent): Done?
    protected abstract suspend fun undo(what: String)

    private fun known(): Boolean {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return true
        val pm = context!!.packageManager; val name = callingPackage ?: return false
        if (name != VOICE) return false
        // Testfassungen kommen vom selben Rechner und haben deshalb dieselbe Signatur
        if (BuildConfig.DEBUG && pm.checkSignatures(uid, Process.myUid()) == PackageManager.SIGNATURE_MATCH) return true
        return pm.hasSigningCertificate(name, CERT.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), PackageManager.CERT_INPUT_SHA256)
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (!known()) throw SecurityException("Only NFD Voice may do this")
        val i = Intent(arg).putExtras(extras ?: Bundle())
        return runBlocking { withTimeout(10_000) { withContext(Dispatchers.Main) {
            val out = Bundle()
            when (method) {
                "add" -> add(i)?.let { out.putString("id", it.id); out.putString("title", it.title); out.putString("text", it.text); out.putString("undo", it.undo) }
                "undo" -> i.getStringExtra("undo")?.let { undo(it) }
            }
            out
        } } }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    companion object {
        /** So öffnet die Meldung den Eintrag. */
        const val SHOW = "com.xaytag.app.SHOW"
        private const val VOICE = "com.xaytag.voice"
        private const val CERT = "878f1907463cb7808f0780b6ad9afa3cee80b0fe4eb6671e5101ed1cb62a1f4e"
    }
}
