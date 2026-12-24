package com.xaytag.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.snapshotFlow
import com.xaytag.app.ui.NotesModel
import com.xaytag.app.ui.Root
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: NotesModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { AppTheme { Root(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onPause() {
        super.onPause()
        model.saveNow()
    }

    /** Geteilter Text aus einer anderen App. */
    private fun handle(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(500_000) ?: return
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().take(200)
        intent.action = null
        lifecycleScope.launch {
            snapshotFlow { model.notes.all }.first { it != null }
            model.new(text, title)
        }
    }
}
