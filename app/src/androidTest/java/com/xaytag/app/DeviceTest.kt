package com.xaytag.app

import android.content.Context
import android.content.Intent
import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.xaytag.app.core.Note
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context: Context = inst.targetContext
    private val app = context.applicationContext as App
    private val device = UiDevice.getInstance(inst)
    private val shots = File(context.filesDir, "shots").apply { mkdirs() }

    @get:Rule val onFailure = object : TestWatcher() {
        override fun failed(e: Throwable?, d: Description) {
            device.takeScreenshot(File(shots, "FAIL-${d.methodName}.png"))
        }
    }

    private fun <T> main(work: () -> T): T {
        var out: T? = null
        inst.runOnMainSync { out = work() }
        @Suppress("UNCHECKED_CAST") return out as T
    }

    @Before fun setUp() {
        device.pressHome()
        // Der Startbildschirm des Emulators hängt manchmal
        device.wait(androidx.test.uiautomator.Until.findObject(By.pkg("android").text("Wait")), 1500)?.click()
        waitFor("nicht geladen") { main { app.notes.all } != null }
        main {
            app.notes.chooseBackup(null)
            app.notes.showAccents(true)
            if (app.recorder.active) app.recorder.discard()
            app.notes.waiting = null
            app.notes.removePassword()
            com.xaytag.app.data.Sound.stop()
            app.notes.remove(app.notes.all!!.map { it.id })
            app.notes.folders.toList().forEach(app.notes::removeFolder)
        }
    }

    private fun waitFor(what: String, ok: () -> Boolean) = waitFor({ what }, ok)
    /** Der Text entsteht erst am Ende, damit er den letzten Stand nennt. */
    private fun waitFor(what: () -> String, ok: () -> Boolean) {
        repeat(60) { if (ok()) return else Thread.sleep(250) }
        throw AssertionError(what())
    }

    private fun launch() {
        context.startActivity(Intent(context, AppActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        obj("Notes")
    }

    private fun shot(name: String) {
        device.waitForIdle()
        Thread.sleep(700)
        device.takeScreenshot(File(shots, "$name.png"))
    }

    /** Beschriftungen nur aus der App selbst, denn auch Androids Zurück-Knopf heißt "Back". */
    private fun obj(text: String): UiObject2 {
        repeat(40) {
            (device.findObject(By.text(text)) ?: device.findObject(By.desc(text).pkg(context.packageName)))?.let { return it }
            Thread.sleep(200)
        }
        throw AssertionError("'$text' nicht gefunden")
    }
    private fun tap(text: String) {
        repeat(4) {
            try {
                obj(text).click()
                device.waitForIdle()
                return
            } catch (_: StaleObjectException) {
            }
        }
    }
    private fun see(text: String) = assertTrue("'$text' nicht sichtbar", device.wait(Until.hasObject(By.textContains(text)), 10_000))
    private fun field(i: Int) = device.wait(Until.findObjects(By.clazz("android.widget.EditText")), 8000).sortedBy { it.visibleBounds.top }[i]
    private fun shows(text: String) = waitFor({ "zeigt '${field(1).text}' statt '$text'" }) { field(1).text == text }
    private fun body() = main { app.notes.all!!.first { it.trashed == null } }.body
    private fun keys(text: String) {
        inst.sendStringSync(text)
        device.waitForIdle()
    }
    private fun enter() {
        device.pressEnter()
        device.waitForIdle()
    }
    private fun put(vararg n: Pair<String, String>) = main {
        app.notes.put(n.mapIndexed { i, (t, b) -> Note(UUID.randomUUID().toString(), t, b, created = 1000, modified = System.currentTimeMillis() - i * 3_600_000L) })
    }

    @Test fun writeAndCheck() {
        launch()
        see("Nothing here yet")
        tap("New note")
        field(0).text = "Einkauf"
        field(1).click()
        keys("Liste")
        enter()
        tap("Checklist")
        keys("Milch")
        enter()
        keys("Brot")
        enter()
        enter()
        tap("Bold")
        keys("wichtig")
        waitFor("falscher Text: ${body()}") { body() == "Liste\n- [ ] Milch\n- [ ] Brot\n**wichtig**" }
        shot("01-editor")
        // Gezeichnetes Kästchen antippen
        device.pressBack()
        Thread.sleep(800)
        val g = field(1).visibleBounds
        device.click(g.left + 22, g.top + g.height() * 3 / 8)
        waitFor("nicht abgehakt: ${body()} $g") { body().startsWith("Liste\n- [x] Milch\n- [ ] Brot") }
        shot("02-checked")
        tap("Undo")
        waitFor("nicht rückgängig") { body().startsWith("Liste\n- [ ] Milch") }
        tap("Redo")
        waitFor("nicht wiederholt") { body().startsWith("Liste\n- [x] Milch") }
        tap("Back")
        see("Einkauf")
        see("1 of 2")
        // Nichts bleibt von einer leeren Notiz
        tap("New note")
        tap("Back")
        waitFor("leere Notiz blieb") { main { app.notes.all!!.size } == 1 }
        // Nach einem Neustart der Datenbank ist alles noch da
        waitFor("nicht gespeichert") { com.xaytag.app.data.Database(context).notes().single().body.startsWith("Liste\n- [x] Milch") }
    }

    @Test fun checklist() {
        launch()
        tap("New note")
        field(0).text = "Packen"
        field(1).click()
        tap("Checklist")
        obj("Add item")
        Thread.sleep(500)
        keys("Zelt")
        enter()
        keys("Lampe")
        enter()
        keys("Kocher")
        waitFor("falsch: ${body()}") { body() == "- [ ] Zelt\n- [ ] Lampe\n- [ ] Kocher" }
        // Leerer Punkt verschwindet mit der Löschtaste, danach steht man im vorigen
        enter()
        waitFor("kein neuer") { body().endsWith("\n- [ ] ") }
        device.pressDelete()
        waitFor("bleibt: ${body()}") { body().endsWith("Kocher") }
        Thread.sleep(400)
        keys("e")
        waitFor("Cursor falsch: ${body()}") { body().endsWith("Kochere") }
        shot("60-checklist-keyboard")
        device.pressBack()
        tap("Check Lampe")
        waitFor("nicht abgehakt: ${body()}") { body() == "- [ ] Zelt\n- [x] Lampe\n- [ ] Kochere" }
        see("1 of 3")
        obj("Uncheck Lampe")
        shot("61-checklist")
        tap("Uncheck all")
        waitFor("noch abgehakt") { "[x]" !in body() }
        tap("Undo")
        waitFor("nicht zurück") { "[x] Lampe" in body() }
        tap("More")
        shot("62-menu")
        tap("Show as text")
        waitFor("kein Text") { device.findObjects(By.clazz("android.widget.EditText")).size == 2 }
        tap("More")
        tap("Show as checklist")
        obj("Add item")
        tap("More")
        tap("Delete done items")
        waitFor("nicht gelöscht: ${body()}") { body() == "- [ ] Zelt\n- [ ] Kochere" }
        // Ein leerer Punkt bleibt beim Schließen nicht zurück
        tap("Add item")
        waitFor("kein leerer Punkt") { body().endsWith("- [ ] ") }
        tap("Back")
        waitFor("leerer Punkt blieb: ${body()}") { body() == "- [ ] Zelt\n- [ ] Kochere" }
        if (!device.hasObject(By.text("Checklists"))) tap("Back")
        put("Nur Text" to "abc")
        tap("Checklists")
        see("Packen")
        waitFor("Text dabei") { !device.hasObject(By.text("Nur Text")) }
        tap("Packen")
        obj("Add item")
        // Löschen ohne Umweg über das Menü, mit Rückgängig
        tap("Delete")
        see("moved to trash")
        tap("Undo")
        see("Packen")
    }

    @Test fun colorsAndMarker() {
        put("Milch kaufen" to "Text", "Miete" to "Am ersten", "Reise" to "- [x] Pass\n- [ ] Koffer")
        val a = app.notes.store.save("Ton.m4a") { tone(it) }
        main { app.notes.put(listOf(Note("ton", "Interview", "", created = 1, modified = System.currentTimeMillis() - 90_000_000L, files = listOf(a), recording = true, color = "teal"))) }
        launch()
        obj("Miete").longClick()
        tap("Color")
        shot("63-colors")
        tap("Orange")
        waitFor("keine Farbe") { main { app.notes.all!!.single { it.title == "Miete" }.color } == "orange" }
        val id = main { app.notes.all!!.single { it.title == "Reise" }.id }
        main { app.notes.change(listOf(id)) { it.copy(color = "violet", pinned = true) } }
        waitFor("keine Wellenform") { app.notes.store.knownMini(a) != null }
        shot("64-accents")
        waitFor("nicht gespeichert") { com.xaytag.app.data.Database(context).notes().any { it.title == "Miete" && it.color == "orange" } }
        // Schalter aus: alles grau, die Farben bleiben gespeichert
        obj("Folders").click()
        tap("Settings")
        tap("Color accents")
        waitFor("noch an") { !main { app.notes.accents } }
        shot("65-settings")
        tap("Back")
        shot("66-no-accents")
        obj("Miete").longClick()
        obj("Move")
        assertFalse(device.hasObject(By.text("Color")))
        tap("Clear selection")
        assertEquals("orange", main { app.notes.all!!.single { it.title == "Miete" }.color })
        // Textmarker
        tap("Milch kaufen")
        field(1).click()
        tap("Text marker")
        tap("Mark yellow")
        waitFor("nicht markiert: ") { main { app.notes.all!!.single { it.title == "Milch kaufen" }.body } == "==Text==" }
        assertEquals("Text", field(1).text)
        shot("67-marker")
        tap("Mark teal")
        waitFor("andere Farbe") { main { app.notes.all!!.single { it.title == "Milch kaufen" }.body } == "==Text==<!--teal-->" }
        tap("Remove mark")
        waitFor("bleibt") { main { app.notes.all!!.single { it.title == "Milch kaufen" }.body } == "Text" }
    }

    @Test fun darkLook() {
        sh("cmd uimode night yes")
        try {
            put(
                "Wochenplan" to "Das ist ==wichtig== und ==ruhig==<!--teal-->, **fett** auch.\n\n- [x] Pass\n- [ ] Koffer\n\n# Danach\nMehr Text", "Einkauf" to "- [x] Milch\n- [x] Eier\n- [ ] Brot\n- [ ] Kaffee",
                "Miete" to "Am ersten des Monats", "Idee" to "Etwas",
            )
            val a = app.notes.store.save("Ton.m4a") { tone(it) }
            val now = System.currentTimeMillis()
            main {
                app.notes.put(listOf(Note("ton", "Interview", "", created = now, modified = now - 200_000_000, files = listOf(a), recording = true, color = "red")))
                app.notes.change(app.notes.all!!.filter { it.title == "Wochenplan" }.map { it.id }) { it.copy(color = "yellow", pinned = true, remind = now + 9_000_000) }
                app.notes.change(app.notes.all!!.filter { it.title == "Einkauf" }.map { it.id }) { it.copy(color = "green") }
            }
            launch()
            waitFor("keine Wellenform") { app.notes.store.knownMini(a) != null }
            shot("70-dark-list")
            tap("Wochenplan")
            shot("71-dark-note")
            tap("Change reminder")
            see("Tomorrow morning")
            shot("72-dark-reminder")
            tap("Cancel")
            tap("Back")
            tap("Einkauf")
            shot("73-dark-checklist")
            tap("Back")
            tap("Interview")
            shot("74-dark-player")
            tap("Back")
            sh("cmd uimode night no")
            Thread.sleep(1500)
            shot("75-light-list")
            tap("Wochenplan")
            shot("76-light-note")
            tap("Back")
            tap("Einkauf")
            shot("77-light-checklist")
        } finally {
            sh("cmd uimode night no")
        }
    }

    @Test fun lookOfFormatting() {
        put(
            "Alles auf einmal" to "# Überschrift\n## Kleiner\nEin **fetter**, _kursiver_ und ~~alter~~ Text mit `code`.\n\n- [x] erledigt\n- [ ] offen\n  - Unterpunkt\n1. eins\n2. zwei\n> Ein Zitat\n\n[Link](https://example.org)",
        )
        launch()
        shot("03-list")
        tap("Alles auf einmal")
        shot("04-formatting")
    }

    @Test fun foldersSearchAndDrag() {
        put("Eins" to "Apfel", "Zwei" to "Birne", "Drei" to "Kirsche", "Vier" to "Apfelkuchen", "Fünf" to "Pflaume")
        launch()
        fun mid(t: String): Point = obj(t).visibleCenter
        val a = mid("Eins"); val b = mid("Drei")
        device.drag(a.x, a.y, b.x, b.y, 40)
        see("3 selected")
        shot("05-drag")
        tap("Move")
        tap("New folder")
        field(0).text = "Arbeit/Ideen"
        tap("Create")
        see("Moved to Arbeit/Ideen")
        obj("Folders").click()
        see("All notes")
        shot("06-folders")
        tap("Ideen")
        see("Zwei")
        assertFalse(device.hasObject(By.text("Vier")))
        tap("Search")
        field(0).text = "apfel"
        see("Vier")
        see("Eins")
        assertTrue(device.wait(Until.gone(By.text("Zwei")), 5000))
        shot("07-search")
        tap("Back")
        obj("Eins").longClick()
        see("1 selected")
        tap("Delete")
        see("moved to trash")
        tap("Undo")
        see("Eins")
        obj("Eins").longClick()
        tap("Delete")
        assertTrue(device.wait(Until.gone(By.text("Eins")), 5000))
        obj("Folders").click()
        tap("Trash")
        obj("Eins").longClick()
        tap("Restore")
        assertEquals("Arbeit/Ideen", main { app.notes.all!!.single { it.title == "Eins" && it.trashed == null } }.folder)
        // Ordner entfernen löscht keine Notiz
        main { app.notes.removeFolder("Arbeit") }
        assertEquals(5, main { app.notes.all!!.count { it.folder.isEmpty() && it.trashed == null } })
    }

    private fun pickFolder(name: String) {
        // Ordnerauswahl von Android: Unterordner öffnen und freigeben
        val target = device.wait(Until.findObject(By.text(name)), 10_000) ?: throw AssertionError("Ordner $name nicht in der Auswahl")
        target.click()
        device.waitForIdle()
        Thread.sleep(1500)
        shot("08-picker")
        val use = device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("use this folder", java.util.regex.Pattern.CASE_INSENSITIVE))), 8000)
            ?: throw AssertionError("Knopf fehlt")
        use.click()
        (device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("allow", java.util.regex.Pattern.CASE_INSENSITIVE))), 8000) ?: throw AssertionError("Erlauben fehlt")).click()
        device.waitForIdle()
    }

    private fun sh(command: String) = device.executeShellCommand(command)

    @Test fun backupAndRestore() {
        sh("rm -rf /sdcard/Documents/NotizenTest")
        sh("mkdir -p /sdcard/Documents/NotizenTest")
        put("Rezept: Brot" to "Mehl\n- [x] Wasser", "Ohne Ordner" to "Text")
        main { app.notes.change(app.notes.all!!.filter { it.title.startsWith("Rezept") }.map { it.id }) { it.copy(folder = "Küche/Backen", pinned = true) } }
        val picture = app.notes.store.save("Brot.jpg") { it.writeBytes(jpeg(android.graphics.Color.rgb(180, 120, 60))) }
        main { app.notes.change(app.notes.all!!.filter { it.title.startsWith("Rezept") }.map { it.id }) { it.copy(files = listOf(picture)) } }
        val kept = app.notes.store.file(picture).readBytes()
        launch()
        tap("Set up backup")
        tap("Choose backup folder")
        // Die Auswahl startet irgendwo: über das Menü zum Speicher, dann Documents
        if (device.wait(Until.findObject(By.text("Documents")), 6000) == null) {
            device.findObject(By.desc("Show roots"))?.click()
            Thread.sleep(1000)
            device.findObjects(By.pkg("com.android.documentsui")).firstOrNull { it.text?.contains("Android") == true || it.text?.contains("sdk") == true }?.click()
        }
        tap("Documents")
        pickFolder("NotizenTest")
        fun files() = sh("find /sdcard/Documents/NotizenTest -type f").lines().filter { it.isNotBlank() }.map { it.removePrefix("/sdcard/Documents/NotizenTest/").trim() }.sorted()
        waitFor("Sicherung fehlt: ${files()}") { files() == listOf("Küche/Backen/Rezept Brot.md", "Ohne Ordner.md", "attachments/${picture.file}") }
        see("Last backup")
        shot("09-settings")

        // Ändern, App verlassen: sichert von selbst
        val id = main { app.notes.all!!.single { it.title == "Ohne Ordner" }.id }
        main { app.notes.change(listOf(id), true) { it.copy(title = "Umbenannt", body = "Neu") } }
        device.pressHome()
        waitFor("nicht aktualisiert: ${files()}") { files() == listOf("Küche/Backen/Rezept Brot.md", "Umbenannt.md", "attachments/${picture.file}") }
        assertTrue(sh("cat /sdcard/Documents/NotizenTest/Umbenannt.md").endsWith("---\nNeu"))

        // Handy verloren: alles weg, aus dem Ordner zurückholen
        val uri = main { app.notes.backupFolder!! }
        val before = main { app.notes.all!!.sortedBy { it.id } }
        main {
            app.notes.chooseBackup(null)
            app.notes.remove(app.notes.all!!.map { it.id })
        }
        app.notes.store.dir.listFiles()!!.forEach { it.delete() }
        context.contentResolver.persistedUriPermissions.let { assertTrue(it.isEmpty()) }
        launch()
        obj("Folders").click()
        tap("Settings")
        tap("Import a folder")
        Thread.sleep(1500)
        if (!device.hasObject(By.text(java.util.regex.Pattern.compile("use this folder", java.util.regex.Pattern.CASE_INSENSITIVE)))) tap("Documents")
        if (device.hasObject(By.text("NotizenTest")) && !device.hasObject(By.textContains("Umbenannt"))) pickFolder("NotizenTest")
        else pickFolder("Umbenannt.md")
        see("2 notes imported")
        val after = main { app.notes.all!!.sortedBy { it.id } }
        assertEquals(before.map { listOf(it.id, it.title, it.body, it.folder, it.pinned, it.modified, it.files) }, after.map { listOf(it.id, it.title, it.body, it.folder, it.pinned, it.modified, it.files) })
        val photo = after.flatMap { it.files }.single()
        assertTrue(kept.contentEquals(app.notes.store.file(photo).readBytes()))
        assertTrue(uri.toString().contains("NotizenTest"))
    }

    private fun door(action: String?, extras: android.os.Bundle, method: String = "add") = context.contentResolver.call(android.net.Uri.parse("content://${context.packageName}.klaus"), method, action, extras)!!
    private fun undoKlaus(r: android.os.Bundle) = door(null, android.os.Bundle().apply { putString("undo", r.getString("undo")) }, "undo")
    private fun showKlaus(r: android.os.Bundle) = context.startActivity(Intent("com.xaytag.app.SHOW", android.net.Uri.fromParts("klaus", r.getString("id"), null)).setClassName(context.packageName, "com.xaytag.app.AppActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    /** Jede andere App wird abgewiesen, hier die Shell. */
    private fun stranger(action: String): String = inst.uiAutomation.executeShellCommandRwe("content call --uri content://${context.packageName}.klaus --method add --arg $action --extra title:s:Fremd").let { p -> p[1].close(); android.os.ParcelFileDescriptor.AutoCloseInputStream(p[0]).use { it.readBytes() }; android.os.ParcelFileDescriptor.AutoCloseInputStream(p[2]).use { String(it.readBytes()) } }
    @Test fun klausEntersDirectly() {
        fun b(title: String, text: String, append: Boolean = false) = android.os.Bundle().apply { putString(Intent.EXTRA_SUBJECT, title); putString(Intent.EXTRA_TEXT, text); putBoolean("com.xaytag.notes.APPEND", append) }
        fun live() = main { app.notes.all!!.filter { it.trashed == null } }
        val vor = live().size
        assertTrue("SecurityException" in stranger("android.intent.action.SEND")); assertEquals(vor, live().size)
        val r = door(Intent.ACTION_SEND, b("Einkaufsliste", "- [ ] Milch\n- [ ] Brot")); assertEquals("Einkaufsliste", r.getString("title")); assertEquals("Milch, Brot", r.getString("text")); showKlaus(r); see("Brot")
        // Die Liste ist gerade offen: Klaus' Punkte dürfen nicht verloren gehen
        val a = door(Intent.ACTION_SEND, b("lista de compras", "- [ ] Butter\n- [ ] milch", true)); assertEquals("Added to Einkaufsliste", a.getString("title")); assertEquals("Butter", a.getString("text")); see("Butter"); shot("72-klaus-liste")
        device.pressBack(); device.pressBack(); Thread.sleep(800); assertEquals("- [ ] Milch\n- [ ] Brot\n- [ ] Butter", live().first { it.id == a.getString("id") }.body)
        undoKlaus(a); assertEquals("- [ ] Milch\n- [ ] Brot", live().first { it.id == a.getString("id") }.body); undoKlaus(r); assertEquals(vor, live().size)
        val n = door(Intent.ACTION_SEND, b("", "Der Schlüssel ist bei Ana")); assertEquals("Note saved", n.getString("title")); assertNull(door(Intent.ACTION_SEND, b("Einkaufsliste", "- [ ] ")).getString("id"))
    }

    /** Klaus legt Listen an und setzt etwas auf eine vorhandene. */
    @Test fun listFromKlaus() {
        fun send(title: String, text: String, append: Boolean) = context.startActivity(Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(context.packageName).putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, text).putExtra("com.xaytag.notes.APPEND", append).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        launch(); send("Einkaufsliste", "- [ ] Milch\n- [ ] Brot", true); waitFor("neue Liste") { main { app.notes.all!!.count { it.trashed == null } } == 1 }; assertEquals("- [ ] Milch\n- [ ] Brot", body()); shot("70-liste-neu")
        val id = main { app.notes.all!!.first { it.trashed == null }.id }; tap("Back"); Thread.sleep(1000); main { app.notes.change(listOf(id)) { it.copy(body = "- [x] Milch\n- [ ] Brot") } }; Thread.sleep(500)
        send("Lista de compras", "- [ ] Butter\n- [ ] milch", true); see("Butter, Milch added"); shot("71-liste-ergaenzt"); assertEquals("- [ ] Milch\n- [ ] Brot\n- [ ] Butter", body())
        tap("Undo"); waitFor("Rückgängig") { body() == "- [x] Milch\n- [ ] Brot" }; assertEquals(1, main { app.notes.all!!.count { it.trashed == null } })
    }

    @Test fun sharedText() {
        context.startActivity(
            Intent(Intent.ACTION_SEND).setClass(context, AppActivity::class.java).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Seite")
                .putExtra(Intent.EXTRA_TEXT, "https://example.org").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        see("Seite")
        waitFor("nicht angelegt") { main { app.notes.all!!.singleOrNull() }?.body == "https://example.org" }
    }

    /** Aus einer anderen App geteilt: Ein Schritt zurück, und sie ist wieder da. */
    @Test fun backToSender() {
        launch()
        context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); waitFor("Einstellungen") { device.currentPackageName == "com.android.settings" }
        context.startActivity(Intent(Intent.ACTION_SEND).setClass(context, AppActivity::class.java).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Beleg").putExtra(Intent.EXTRA_TEXT, "bezahlt").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        see("Beleg"); tap("Back"); waitFor("nicht zurück") { device.currentPackageName == "com.android.settings" }
        assertEquals("bezahlt", main { app.notes.all!!.single() }.body)
    }

    private fun jpeg(color: Int): ByteArray {
        val b = android.graphics.Bitmap.createBitmap(1200, 900, android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(b).apply { drawColor(color); drawCircle(900f, 300f, 150f, android.graphics.Paint().apply { this.color = android.graphics.Color.YELLOW }) }
        return java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun only() = main { app.notes.all!!.single { it.trashed == null } }

    @Test fun drawAndEdit() {
        put("Skizze" to "Text")
        launch()
        tap("Skizze")
        tap("Attach")
        tap("Drawing")
        val area = obj("Drawing area").visibleBounds
        fun line(x1: Int, y1: Int, x2: Int, y2: Int) = device.swipe(area.left + area.width() * x1 / 100, area.top + area.height() * y1 / 100, area.left + area.width() * x2 / 100, area.top + area.height() * y2 / 100, 30)
        line(20, 20, 80, 20)
        tap("Red")
        line(20, 40, 80, 60)
        tap("Blue")
        line(20, 80, 80, 80)
        tap("Undo")
        tap("Redo")
        shot("20-drawing")
        tap("Eraser")
        line(50, 10, 50, 30)
        tap("Done")
        waitFor("Zeichnung fehlt") { only().files.size == 1 }
        val first = only().files.single()
        assertEquals(2, app.notes.store.drawing(first)!!.strokes.size)
        shot("21-attached")
        // Wieder öffnen und weiter zeichnen
        tap(first.name)
        line(50, 30, 50, 70)
        tap("Back")
        waitFor("nicht ersetzt") { only().files.single() != first }
        assertEquals(3, app.notes.store.drawing(only().files.single())!!.strokes.size)
        obj(first.name).longClick()
        tap("Remove")
        waitFor("nicht entfernt") { only().files.isEmpty() }
        tap("Undo")
        waitFor("nicht zurück") { only().files.size == 1 }
    }

    private fun allow() {
        for (id in listOf("permission_allow_foreground_only_button", "permission_allow_button")) {
            device.wait(Until.findObject(By.res(java.util.regex.Pattern.compile(".*:id/$id"))), 4000)?.click()
        }
    }

    @Test fun recorder() {
        main { app.notes.addFolder("Uni") }
        launch()
        obj("Folders").click()
        tap("Uni")
        tap("Record")
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0) allow()
        obj("Stop and save")
        // Keine Notiz, solange aufgenommen wird
        assertTrue(main { app.notes.all!!.isEmpty() })
        Thread.sleep(3000)
        shot("22-recorder")
        tap("Pause recording")
        see("Paused")
        val before = main { app.recorder.elapsed }
        Thread.sleep(1500)
        assertEquals(before, main { app.recorder.elapsed })
        shot("22b-paused")
        tap("Resume recording")
        // Im Hintergrund geht es weiter
        device.pressHome()
        Thread.sleep(3000)
        assertTrue(main { app.recorder.active && !app.recorder.paused && app.recorder.elapsed > before + 2000 })
        val copy = File(context.cacheDir, "halb.aac")
        main { app.recorder.raw!! }.copyTo(copy, true)
        launch()
        // Kleine Leiste führt zurück zum Rekorder
        shot("27-bar")
        val bar = obj("Pause recording").visibleBounds
        device.click(150, bar.centerY())
        see("Save")
        obj("Uni")
        val total = main { app.recorder.elapsed }
        tap("Stop and save")
        see("Recording saved")
        shot("31-saved")
        tap("Rename")
        see("Rename recording")
        device.findObject(By.clazz("android.widget.EditText")).text = "Vorlesung"
        tap("Rename")
        waitFor("nicht umbenannt") { only().title == "Vorlesung" }
        val n = only()
        assertTrue(n.recording && n.body.isEmpty())
        assertEquals("Uni", n.folder)
        val a = n.files.single()
        assertTrue(a.name, a.name.endsWith(".m4a"))
        val length = kotlinx.coroutines.runBlocking { app.notes.store.length(a) }
        assertTrue("$length statt $total", length in (total - 1500).toInt()..(total + 1500).toInt())
        assertTrue(main { app.recorder.dir.listFiles()!!.isEmpty() })
        put("Eine Notiz" to "mit Text")
        tap("Recordings")
        tap("Play Vorlesung")
        waitFor("spielt nicht") { main { com.xaytag.app.data.Sound.playing } }
        assertFalse(device.hasObject(By.text("Eine Notiz")))
        tap("Vorlesung")
        see("+10 s")
        shot("28-player")
        tap("Speed 1×")
        see("Speed 1.5×")
        tap("Pause")
        waitFor("nicht angehalten") { !main { com.xaytag.app.data.Sound.playing } }
        tap("−10 s")
        tap("Play")
        waitFor("hört nicht auf") { main { com.xaytag.app.data.Sound.current } == null }
        tap("Back")
        tap("All")
        see("Eine Notiz")
        shot("32-mixed")
        obj("Vorlesung").longClick()
        tap("Delete")
        see("1 recording moved to trash")
        tap("Undo")
        see("Vorlesung")
        // Abgebrochene Aufnahme wird beim nächsten Start gerettet, im richtigen Ordner
        copy.copyTo(File(app.recorder.dir, "own_2026-01-02 03.04.05.aac"))
        File(app.recorder.dir, "own_2026-01-02 03.04.05.folder").writeText("Uni")
        main { app.recorder.recover() }
        waitFor("nicht gerettet") { main { app.notes.all!!.any { it.title == "Recording 2026-01-02 03.04" && it.recording && it.folder == "Uni" } } }
        assertTrue(main { app.recorder.dir.listFiles()!!.isEmpty() })
    }

    /** Ton: laut von 0 bis 3 s, still bis 6 s, laut bis 10 s. */
    private fun tone(to: File) {
        val rate = 44100
        val pcm = ShortArray(rate * 10) { i -> if (i / rate in 3..5) 0 else (kotlin.math.sin(i * 2 * Math.PI * 440 / rate) * 20000).toInt().toShort() }
        val format = android.media.MediaFormat.createAudioFormat("audio/mp4a-latm", rate, 1).apply { setInteger("bitrate", 96000); setInteger("aac-profile", 2); setInteger("max-input-size", 1 shl 16) }
        val c = android.media.MediaCodec.createEncoderByType("audio/mp4a-latm")
        c.configure(format, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE)
        c.start()
        val muxer = android.media.MediaMuxer(to.path, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val info = android.media.MediaCodec.BufferInfo()
        var at = 0; var fed = false; var track = -1
        while (true) {
            if (!fed) c.dequeueInputBuffer(5000).takeIf { it >= 0 }?.let { i ->
                val n = minOf(1024, pcm.size - at)
                val time = at * 1_000_000L / rate
                if (n <= 0) { c.queueInputBuffer(i, 0, 0, time, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                else { c.getInputBuffer(i)!!.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(pcm, at, n); c.queueInputBuffer(i, 0, n * 2, time, 0); at += n }
            }
            val o = c.dequeueOutputBuffer(info, 5000)
            if (o == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(c.outputFormat); muxer.start() }
            if (o < 0) continue
            if (info.size > 0 && info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, c.getOutputBuffer(o)!!, info)
            c.releaseOutputBuffer(o, false)
            if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        muxer.stop(); muxer.release(); c.stop(); c.release()
    }

    private fun wave(a: com.xaytag.app.core.Attachment) = com.xaytag.app.data.AudioFiles.wave(context, app.notes.store.file(a)) { true }!!.map { it.toInt() and 0xFF }
    private fun length(a: com.xaytag.app.core.Attachment) = kotlinx.coroutines.runBlocking { app.notes.store.length(a) }

    @Test fun renameAndCut() {
        val a = app.notes.store.save("Ton.m4a") { tone(it) }
        val now = System.currentTimeMillis()
        main { app.notes.put(listOf(Note("ton", "Alter Name", "", created = now, modified = now, files = listOf(a), recording = true))) }
        val full = wave(a)
        assertTrue("${full.size}", full.size in 198..204)
        assertTrue("$full", full.subList(5, 55).all { it > 100 } && full.subList(65, 115).all { it < 20 } && full.subList(125, 195).all { it > 100 })
        launch()
        tap("Alter Name")
        // Name antippen, alles ist ausgewählt, neu schreiben
        tap("Alter Name")
        device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)
        Thread.sleep(1000)
        shot("40-rename")
        keys("Neuer Name")
        enter()
        waitFor("nicht umbenannt: ${only().title}") { only().title == "Neuer Name" }
        see("Neuer Name")
        tap("Edit")
        val w = obj("Waveform").visibleBounds
        waitFor("kein Bild") { !device.hasObject(By.clazz("android.widget.ProgressBar")) }
        Thread.sleep(800)
        shot("41-editor")
        // Griffe auf 30 und 60 Prozent ziehen
        val pad = (32 * context.resources.displayMetrics.density).toInt()
        fun x(p: Int) = w.left + pad + (w.width() - 2 * pad) * p / 100
        device.swipe(x(0), w.centerY(), x(30), w.centerY(), 40)
        device.swipe(x(100), w.centerY(), x(60), w.centerY(), 40)
        see("Selected: ")
        tap("End later")
        shot("42-selected")
        tap("Play")
        waitFor("spielt nicht") { main { com.xaytag.app.data.Sound.playing } }
        waitFor("hält am Ende der Auswahl nicht an") { !main { com.xaytag.app.data.Sound.playing } }
        tap("Cut out")
        Thread.sleep(1000)
        shot("43-cut")
        // Rückgängig und wieder
        tap("Undo")
        see("of 0:09.")
        tap("Redo")
        see("of 0:06.")
        // Zurück fragt nach
        tap("Close editor")
        see("Discard changes?")
        tap("Cancel")
        tap("Save")
        tap("Save as copy")
        waitFor("Kopie fehlt") { main { app.notes.all!!.size } == 2 }
        val copy = main { app.notes.all!!.single { it.id != "ton" } }
        assertEquals("Neuer Name (edited)", copy.title)
        assertTrue(copy.recording && length(copy.files[0]) in 6300..7600)
        val rest = wave(copy.files[0])
        assertTrue("$rest", rest.count { it < 20 } <= 12 && rest.count { it > 100 } > 115)
        assertEquals(a, main { app.notes["ton"]!!.files.single() })
        // Kopie: nur den Anfang behalten und ersetzen, dann rückgängig
        see("Neuer Name (edited)")
        tap("Edit")
        obj("Waveform")
        device.swipe(x(100), w.centerY(), x(40), w.centerY(), 40)
        see("Selected: ")
        tap("Keep only this")
        Thread.sleep(500)
        tap("Save")
        tap("Replace")
        waitFor("nicht ersetzt") { main { app.notes[copy.id]!!.files.single() } != copy.files[0] }
        assertTrue(length(main { app.notes[copy.id]!!.files.single() }) in 2300..3400)
        shot("44-replaced")
        tap("Undo")
        waitFor("nicht zurück") { main { app.notes[copy.id]!!.files.single() } == copy.files[0] }
    }

    private fun shown() = context.getSystemService(android.app.NotificationManager::class.java).activeNotifications.filter { it.id == 2 }
    private fun title(n: android.service.notification.StatusBarNotification) = n.notification.extras.getString("android.title")

    @Test fun reminders() {
        put("Zahnarzt" to "Um vier")
        launch()
        tap("Zahnarzt")
        tap("Set reminder")
        see("Tomorrow morning")
        shot("50-reminder")
        tap("In 1 hour")
        tap("Does not repeat")
        tap("Every week")
        tap("Set")
        if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != 0) device.wait(Until.findObject(By.res(java.util.regex.Pattern.compile(".*:id/permission_allow_button"))), 6000)?.click()
        see("Reminder set for")
        shot("51-set")
        waitFor("nicht gespeichert") { only().repeat == "weekly" && only().remind!! > System.currentTimeMillis() + 3_500_000 }
        tap("Back")
        tap("Reminders")
        see("Zahnarzt")
        see("Every week")
        shot("52-list")
        // Kommt pünktlich, auch wenn die App im Hintergrund ist, und stellt sich auf nächste Woche
        val id = only().id
        val soon = System.currentTimeMillis() + 5000
        main { app.notes.change(listOf(id)) { it.copy(remind = soon) } }
        device.pressHome()
        waitFor("keine Erinnerung") { shown().size == 1 }
        assertTrue("${System.currentTimeMillis() - soon}", System.currentTimeMillis() - soon in 0..4000)
        assertEquals("Zahnarzt", title(shown()[0]))
        assertEquals(soon + 7 * 86_400_000L, only().remind)
        device.openNotification()
        see("Zahnarzt")
        Thread.sleep(800)
        shot("53-notification")
        tap("Zahnarzt")
        waitFor("nicht geöffnet") { device.hasObject(By.clazz("android.widget.EditText").text("Zahnarzt")) }
        waitFor("noch da") { shown().isEmpty() }
        // Einmalig: später, dann erledigt
        main { app.notes.change(listOf(id)) { it.copy(remind = System.currentTimeMillis() - 1000, repeat = "") }; app.reminders.fire() }
        waitFor("verpasste fehlt") { shown().size == 1 }
        main { app.reminders.later(id) }
        waitFor("noch da") { shown().isEmpty() }
        main { app.reminders.fire() }
        Thread.sleep(500)
        assertTrue(shown().isEmpty())
        context.getSharedPreferences("reminders", 0).edit().putLong("snooze:$id", System.currentTimeMillis() + 3000).commit()
        main { app.reminders.fire() }
        waitFor("nach dem Verschieben fehlt sie") { shown().size == 1 }
        shown()[0].notification.actions[0].actionIntent.send()
        waitFor("nicht erledigt") { only().remind == null && shown().isEmpty() }
        // Gesperrt: verrät nichts
        main { app.notes.change(listOf(id)) { it.copy(locked = true, remind = System.currentTimeMillis() - 1000) }; app.reminders.fire() }
        waitFor("fehlt") { shown().size == 1 }
        assertEquals("Locked note", title(shown()[0]))
        assertFalse(shown()[0].notification.extras.toString().contains("Zahnarzt"))
        main { app.notes.change(listOf(id)) { it.copy(trashed = 5) } }
        waitFor("trotz Papierkorb") { shown().isEmpty() }
    }

    @Test fun lockAndUnlock() {
        put("Tagebuch" to "Sehr privat", "Offen" to "Text")
        launch()
        obj("Tagebuch").longClick()
        tap("Lock")
        see("Set up a PIN")
        sh("locksettings set-pin 4711")
        try {
            tap("Lock")
            see("1 note locked")
            waitFor("Text noch zu sehen") { !device.hasObject(By.text("Sehr privat")) }
            shot("54-locked-list")
            fun pin() {
                waitFor("keine PIN-Abfrage") { device.hasObject(By.clazz("android.widget.EditText").pkg("com.android.systemui")) || device.hasObject(By.text("Use PIN")) }
                device.findObject(By.text("Use PIN"))?.click()
                Thread.sleep(1000)
                sh("input text 4711")
                device.pressEnter()
            }
            // Suche verrät nichts
            tap("Search")
            keys("privat")
            see("Nothing found")
            tap("Back")
            tap("Tagebuch")
            // Abbrechen: bleibt zu und fragt nicht endlos
            waitFor("keine Abfrage") { device.hasObject(By.pkg("com.android.systemui").clazz("android.widget.EditText")) }
            Thread.sleep(800)
            repeat(3) { if (device.hasObject(By.pkg("com.android.systemui").clazz("android.widget.EditText"))) { device.pressBack(); Thread.sleep(1200) } }
            see("Unlock")
            Thread.sleep(1500)
            assertFalse(device.hasObject(By.pkg("com.android.systemui").clazz("android.widget.EditText")))
            shot("55-locked")
            assertFalse(device.hasObject(By.text("Sehr privat")))
            tap("Unlock")
            pin()
            waitFor("nicht offen") { device.hasObject(By.text("Sehr privat")) }
            // App verlassen: wieder zu
            device.pressHome()
            Thread.sleep(1500)
            launch2()
            pin()
            waitFor("nicht wieder offen") { device.hasObject(By.text("Sehr privat")) }
            field(1).click()
            keys("Neu ")
            tap("More")
            tap("Remove lock")
            see("no longer locked")
            waitFor("Eingabe fehlt") { main { app.notes.all!!.single { it.title == "Tagebuch" } }.let { !it.locked && "Neu" in it.body } }
        } finally {
            sh("locksettings clear --old 4711")
        }
    }

    /** Wieder nach vorn holen, ohne neu zu starten. */
    private fun launch2() = context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    @Test fun lockedBackupAndRestore() {
        val dir = File(context.cacheDir, "sicherung").apply { deleteRecursively(); mkdirs() }
        val tree = object : com.xaytag.app.core.FileTree {
            fun at(p: List<String>) = p.fold(dir) { d, s -> File(d, s) }
            override fun list(dir: List<String>) = at(dir).listFiles().orEmpty().map { com.xaytag.app.core.FileTree.Entry(it.name, it.isDirectory, it.lastModified()) }
            override fun read(path: List<String>) = at(path).readBytes()
            override fun write(path: List<String>, data: ByteArray) { at(path).parentFile!!.mkdirs(); at(path).writeBytes(data) }
            override fun delete(path: List<String>) { at(path).delete() }
            override fun put(path: List<String>, source: File) { at(path).parentFile!!.mkdirs(); source.copyTo(at(path), true) }
            override fun get(path: List<String>, target: File) { at(path).copyTo(target, true) }
        }
        put("Geheim" to "Text")
        val pic = app.notes.store.save("Bild.jpg") { it.writeBytes(jpeg(android.graphics.Color.RED)) }
        val bytes = app.notes.store.file(pic).readBytes()
        main { app.notes.change(app.notes.all!!.map { it.id }) { it.copy(locked = true, files = listOf(pic)) } }
        launch()
        obj("Folders").click()
        tap("Settings")
        see("1 locked, not in the backup")
        tap("Password for locked items")
        see("Write it down")
        field(0).text = "kurz"
        field(1).text = "kurz"
        tap("Save")
        see("at least 8")
        field(0).text = "sehr geheim"
        field(1).text = "sehr geheim"
        shot("56-password")
        tap("Save")
        see("Locked items are saved encrypted")
        val before = only()
        com.xaytag.app.core.Backup.run(tree, listOf(before), emptyMap(), { File(app.notes.store.dir, it) }, main { app.notes.secret }, File(context.cacheDir, "t")) { _, _ -> }
        assertEquals(listOf("${before.id}.nfdlock"), File(dir, "Locked").list()!!.toList())
        // Neues Handy
        main { app.notes.removePassword(); app.notes.remove(listOf(before.id)) }
        app.notes.store.dir.listFiles()!!.forEach { it.delete() }
        main { app.notes.waiting = com.xaytag.app.data.Notes.Waiting(tree, com.xaytag.app.core.Backup.read(tree).locked) }
        see("1 locked item in this backup")
        field(0).text = "falsch falsch"
        tap("Restore")
        see("Wrong password")
        field(0).text = "sehr geheim"
        tap("Restore")
        waitFor("nicht zurück") { main { app.notes.all!!.size } == 1 }
        assertEquals(before.copy(rev = 1), only().copy(rev = 1))
        assertTrue(bytes.contentEquals(app.notes.store.file(pic).readBytes()))
        waitFor("Passwort nicht übernommen") { main { app.notes.secret } != null }
        main { app.notes.removePassword() }
    }

    @Test fun recordIntoNoteAndDiscard() {
        put("Ton" to "")
        launch()
        tap("Ton")
        tap("Attach")
        tap("Recording")
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0) allow()
        obj("Stop and save")
        // Dabei weiterschreiben
        field(1).click()
        keys("Wichtig")
        Thread.sleep(1500)
        shot("26-in-note")
        tap("Stop and save")
        waitFor("Aufnahme fehlt") { only().files.size == 1 }
        assertTrue(!only().recording && only().body == "Wichtig")
        device.pressBack()
        Thread.sleep(500)
        if (!device.hasObject(By.text("Checklists"))) tap("Back")
        // Verwerfen hinterlässt nichts
        tap("Record")
        obj("Stop and save")
        tap("Discard recording")
        see("Discard recording?")
        device.findObjects(By.text("Discard")).maxByOrNull { it.visibleBounds.right }!!.click()
        waitFor("läuft noch") { !main { app.recorder.active } }
        obj("Checklists")
        assertEquals(1, main { app.notes.all!!.size })
        assertTrue(main { app.recorder.dir.listFiles()!!.isEmpty() })
    }

    @Test fun marksStayHidden() {
        launch()
        tap("New note")
        field(1).click()
        tap("Bold")
        keys("sehr wichtig ")
        shows("sehr wichtig ")
        shot("29-bold")
        tap("Bold")
        keys("normal")
        waitFor({ "falsch: ${body()}" }) { body() == "**sehr wichtig** normal" }
        shows("sehr wichtig normal")
        repeat(8) { device.pressDelete() }
        waitFor({ "falsch gelöscht: ${body()}" }) { body() == "**sehr wichti**" }
        enter()
        tap("Heading")
        keys("Titel")
        waitFor({ "Überschrift: ${body()}" }) { body() == "**sehr wichti**\n# Titel" }
        shows("sehr wichti\nTitel")
        // Lange drücken wählt ein Wort, dann unfett
        val f = field(1).visibleBounds
        device.swipe(f.left + 200, f.top + 30, f.left + 200, f.top + 30, 200)
        Thread.sleep(700)
        shot("30-selected")
        tap("Bold")
        waitFor("nicht aufgeteilt: ${body()}") { body().startsWith("sehr **wichti**") || body().startsWith("**sehr** wichti") }
    }

    /** Schnelles Tippen und Löschen, damit im Editor nichts verloren geht. */
    @Test fun fastTyping() {
        launch()
        tap("New note")
        field(1).click()
        repeat(12) { n ->
            keys("Wort$n normal")
            shows("Wort$n normal")
            repeat(7) { device.pressDelete() }
            shows("Wort$n")
            repeat("Wort$n".length) { device.pressDelete() }
            shows("")
        }
    }

    @Test fun sharedPictureAndViewer() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "Urlaub am See.jpg").apply { writeBytes(jpeg(android.graphics.Color.rgb(30, 100, 180))) }
        // Über den Speicher von Android teilen, wie es die Galerie macht
        val uri = context.contentResolver.insert(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            android.content.ContentValues().apply { put("_display_name", "Urlaub am See.jpg"); put("mime_type", "image/jpeg") },
        )!!
        context.contentResolver.openOutputStream(uri)!!.use { it.write(file.readBytes()) }
        context.startActivity(
            Intent(Intent.ACTION_SEND).setClass(context, AppActivity::class.java).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        waitFor("Bild fehlt") { main { app.notes.all!!.singleOrNull() }?.files?.size == 1 }
        val a = only().files.single()
        assertTrue(a.name.startsWith("Urlaub am See"))
        assertTrue(file.readBytes().contentEquals(app.notes.store.file(a).readBytes()))
        tap(a.name)
        obj("Close picture")
        shot("24-viewer")
        // Nach unten wischen schließt das Bild.
        device.swipe(device.displayWidth / 2, device.displayHeight * 35 / 100, device.displayWidth / 2, device.displayHeight * 70 / 100, 12)
        assertTrue(device.wait(Until.gone(By.desc("Close picture")), 4000))
        tap("Back"); Thread.sleep(1000); launch2()
        see("1 attachment")
        shot("25-list")
        // Notiz nur mit Bild bleibt erhalten
        assertEquals(1, main { app.notes.all!!.size })
        context.contentResolver.delete(uri, null, null)
    }

    @Test fun oldDatabaseUpgrades() {
        context.deleteDatabase("old.db")
        context.openOrCreateDatabase("old.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE notes (id TEXT PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL, folder TEXT NOT NULL, pinned INTEGER NOT NULL, created INTEGER NOT NULL, modified INTEGER NOT NULL, trashed INTEGER, rev INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE folders (path TEXT PRIMARY KEY)")
            db.execSQL("CREATE TABLE gone (id TEXT PRIMARY KEY, time INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE saved (id TEXT PRIMARY KEY, path TEXT NOT NULL, rev INTEGER NOT NULL)")
            db.execSQL("INSERT INTO notes VALUES ('a','Alt','Inhalt','F',1,5,6,NULL,3)")
            db.execSQL("ALTER TABLE notes ADD COLUMN files TEXT NOT NULL DEFAULT ''")
            db.execSQL("INSERT INTO notes VALUES ('b','Recording 2026-12-24 08.01','','F',0,5,6,NULL,3,'x.m4a\tRecording 2026-12-24 08.01.02.m4a')")
            db.version = 2
        }
        val db = com.xaytag.app.data.Database(context, "old.db")
        assertEquals(listOf("b"), db.notes().filter { it.recording }.map { it.id })
        db.remove(listOf("b"))
        val n = db.notes().single()
        assertEquals(Note("a", "Alt", "Inhalt", "F", true, 5, 6, null, 3), n)
        val with = n.copy(files = listOf(com.xaytag.app.core.Attachment.named("x.pdf")))
        db.put(listOf(with))
        assertEquals(with, db.notes().single())
        db.close()
        context.deleteDatabase("old.db")
    }

    private fun launchers() = context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0).map { it.activityInfo.name.substringAfterLast('.') }

    @Test fun iconColors() {
        assertEquals(listOf("MainActivity"), launchers())
        // Icon auf den Startbildschirm legen, um zu sehen, was beim Umfärben damit passiert
        device.pressHome()
        Thread.sleep(1500)
        device.swipe(device.displayWidth / 2, device.displayHeight * 4 / 5, device.displayWidth / 2, device.displayHeight / 5, 20)
        device.wait(Until.findObject(By.text("NFD Notes")), 6000)?.let { it.visibleCenter.let { p -> device.drag(p.x, p.y, device.displayWidth / 2, device.displayHeight / 2, 120) } }
        Thread.sleep(1500)
        device.pressHome()
        shot("80-home-blue")
        val onHome = device.hasObject(By.text("NFD Notes"))
        try {
            launch()
            tap("Folders")
            tap("Settings")
            tap("App icon")
            obj("Soft grey")
            shot("81-picker")
            tap("Soft violet")
            waitFor("nicht umgestellt: ${launchers()}") { launchers() == listOf("IconSoftViolet") }
            Thread.sleep(4000)
            val stays = device.hasObject(By.desc("Soft violet"))
            shot("82-picked")
            device.pressHome()
            Thread.sleep(3000)
            shot("83-home-violet")
            android.util.Log.e("NFD", "Startbildschirm vorher $onHome, nachher ${device.hasObject(By.text("NFD Notes"))}; App bleibt offen: $stays")
            // Startet über das neue Icon, Teilen und Erinnerungen hängen nicht an der Farbe
            context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            obj("Notes")
            launch()
            tap("Folders")
            tap("Settings")
            tap("App icon")
            tap("Green")
            waitFor("nicht umgestellt: ${launchers()}") { launchers() == listOf("IconGreen") }
        } finally {
            com.xaytag.app.ui.AppIcon(context, "com.xaytag.app.MainActivity", "com.xaytag.app.Icon").choose(com.xaytag.app.ui.ICON_COLORS[0])
        }
        assertEquals(listOf("MainActivity"), launchers())
    }
}
