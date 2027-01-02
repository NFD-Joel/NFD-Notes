package com.xaytag.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Besuch aus einer anderen App: Ist erledigt, was sie geteilt hat, kommt sie mit einem Schritt wieder nach vorne.
 * Wer zwischendurch selbst woanders hingeht, ist kein Besuch mehr.
 */
class Visit(private val activity: ComponentActivity) : DefaultLifecycleObserver {
    private var job: Job? = null
    init { activity.lifecycle.addObserver(this) }

    /** [here]: Das Geteilte ist noch offen. Zählt erst, wenn es einmal offen war. */
    fun start(leaving: () -> Unit = {}, here: () -> Boolean) {
        job?.cancel()
        job = activity.lifecycleScope.launch {
            snapshotFlow(here).first { it }
            snapshotFlow(here).first { !it }
            leaving()
            activity.moveTaskToBack(true)
        }
    }
    fun end() { job?.cancel(); job = null }
    override fun onStop(owner: LifecycleOwner) = end()
}
