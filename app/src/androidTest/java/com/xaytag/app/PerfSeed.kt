package com.xaytag.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xaytag.app.core.Note
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Legt viele Notizen an. Danach misst scripts/device-test.sh Start und Scrollen. Läuft nur, wenn ausdrücklich verlangt. */
@RunWith(AndroidJUnit4::class)
class PerfSeed {
    @Test fun seed() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("seed") == "yes")
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext.applicationContext as App
        while (true) {
            var ready = false
            inst.runOnMainSync { ready = app.notes.all != null }
            if (ready) break
            Thread.sleep(100)
        }
        inst.runOnMainSync {
            app.notes.remove(app.notes.all!!.map { it.id })
            app.notes.closeHint()
            val now = System.currentTimeMillis()
            app.notes.put(List(600) { i ->
                val body = if (i % 3 == 0) (1..8).joinToString("\n") { "- [${if (it % 2 == 0) "x" else " "}] Punkt $it" } else "Ein **längerer** Text mit _Format_ und noch etwas mehr Inhalt. ".repeat(6)
                Note("00000000-0000-4000-8000-%012d".format(i), "Notiz Nummer $i", body, if (i % 4 == 0) "Arbeit/Ideen" else "", false, now - i * 3_600_000L, now - i * 3_600_000L)
            })
        }
        Thread.sleep(3000)
    }
}
