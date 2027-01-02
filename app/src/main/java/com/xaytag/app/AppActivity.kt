package com.xaytag.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.IntentCompat
import com.xaytag.app.data.Door
import com.xaytag.app.data.Reminders
import com.xaytag.app.ui.NotesModel
import com.xaytag.app.ui.Root
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppActivity : ComponentActivity() {
    private val model: NotesModel by viewModels()
    private val visit = Visit(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Sonst legt Android einen weißen Streifen hinter die drei Knöpfe.
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) handle(intent)
        setContent { AppTheme { Root(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        visit.end()
        handle(intent)
    }

    override fun onPause() {
        super.onPause()
        model.pause()
    }

    override fun onStart() {
        super.onStart()
        model.started()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.stopped()
    }

    /** Geteilter Text oder Dateien aus einer anderen App. */
    private fun handle(intent: Intent) {
        if (intent.action == Reminders.OPEN) {
            val id = intent.data?.schemeSpecificPart ?: return
            intent.action = null
            lifecycleScope.launch {
                snapshotFlow { model.notes.all }.first { it != null }
                model.openReminder(id)
            }
            return
        }
        if (intent.action == Door.SHOW) {
            val id = intent.data?.schemeSpecificPart ?: return
            intent.action = null
            lifecycleScope.launch {
                snapshotFlow { model.notes.all }.first { it != null }
                model.show(id)
            }
            return
        }
        // Von einer Kachel
        if (intent.action == NOTE || intent.action == CHECKLIST || intent.action == RECORD) {
            val what = intent.action
            intent.action = null
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
            lifecycleScope.launch {
                snapshotFlow { model.notes.all }.first { it != null }
                if (what == RECORD) model.wantRecord = true else { model.new(); if (what == CHECKLIST) model.startChecks() }
            }
            return
        }
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(500_000).orEmpty()
        // Nur Adressen anderer Apps annehmen, nie Pfade zu eigenen Dateien.
        val uris = (0 until (intent.clipData?.itemCount ?: 0)).mapNotNull { intent.clipData!!.getItemAt(it).uri }
            .ifEmpty { listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)) }
            .filter { it.scheme == "content" && it.authority != "$packageName.files" }.take(50)
        if (text.isEmpty() && uris.isEmpty()) return
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().take(200)
        val append = intent.getBooleanExtra("com.xaytag.notes.APPEND", false)
        intent.action = null
        lifecycleScope.launch {
            snapshotFlow { model.notes.all }.first { it != null }
            if (!append || !model.append(title, text)) model.new(text, title, uris)
            visit.start { model.screen != com.xaytag.app.ui.Screen.LIST || model.viewing != null }
        }
    }

    companion object {
        const val NOTE = "com.xaytag.app.NOTE"
        const val CHECKLIST = "com.xaytag.app.CHECKLIST"
        const val RECORD = "com.xaytag.app.RECORD"
    }
}
