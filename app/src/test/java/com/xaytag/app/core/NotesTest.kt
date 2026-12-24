package com.xaytag.app.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalTree(private val root: File) : FileTree {
    private fun at(p: List<String>) = p.fold(root) { f, s -> File(f, s) }
    override fun list(dir: List<String>) = at(dir).listFiles().orEmpty().map { FileTree.Entry(it.name, it.isDirectory, it.lastModified()) }
    override fun read(path: List<String>) = at(path).readBytes()
    override fun write(path: List<String>, data: ByteArray) = at(path).run { parentFile!!.mkdirs(); writeBytes(data) }
    override fun put(path: List<String>, source: File) { at(path).parentFile!!.mkdirs(); source.copyTo(at(path), true) }
    override fun get(path: List<String>, target: File) { at(path).copyTo(target, true) }
    override fun delete(path: List<String>) { at(path).delete() }
}

class NotesTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(n)
    private fun note(n: Int, title: String = "T$n", body: String = "b$n", folder: String = "", time: Long = n * 1000L) =
        Note(id(n), title, body, folder, false, time, time)
    /** "|" steht für den Cursor, zwei davon für eine Auswahl. */
    private fun e(s: String): Edit {
        val a = s.indexOf('|'); val b = s.lastIndexOf('|')
        return if (a == b) Edit(s.removeRange(a, a + 1), a) else Edit(s.replace("|", ""), a, b - 1)
    }
    private fun s(e: Edit?) = e?.let { if (it.start == it.end) it.text.substring(0, it.start) + "|" + it.text.substring(it.start)
        else it.text.substring(0, it.start) + "|" + it.text.substring(it.start, it.end) + "|" + it.text.substring(it.end) }

    @Test fun wrap() {
        assertEquals("a **|b c|** d", s(toggleWrap(e("a |b c| d"), "**")))
        assertEquals("a |b c| d", s(toggleWrap(e("a **|b c|** d"), "**")))
        assertEquals("a |b| d", s(toggleWrap(e("a |**b**| d"), "**")))
        assertEquals("a **|** b", s(toggleWrap(e("a | b"), "**")))
        assertEquals("a | b", s(toggleWrap(e("a **|** b"), "**")))
        assertEquals("**|wort|** x", s(toggleWrap(e("|wort |x"), "**")))
        val many = toggleWrap(e("|- eins\n\n- [ ] zwei|"), "**")
        assertEquals("- **eins**\n\n- [ ] **zwei**", many.text)
        assertEquals("- eins\n\n- [ ] zwei", toggleWrap(many, "**").text)
        assertEquals("|  |", s(toggleWrap(e("|  |"), "**")))
    }

    @Test fun lines() {
        assertEquals("- [ ] a|b", s(toggleLines(e("a|b"), LineKind.CHECK)))
        assertEquals("a|b", s(toggleLines(e("- [x] a|b"), LineKind.CHECK)))
        assertEquals("- a|b", s(toggleLines(e("- [x] a|b"), LineKind.BULLET)))
        assertEquals("- [ ] |", s(toggleLines(e("|"), LineKind.CHECK)))
        assertEquals("1. a\n2. b\n\n3. c", toggleLines(e("|- a\nb\n\nc|"), LineKind.NUMBER).text)
        assertEquals("- [x] a\n- [ ] b", toggleLines(e("|- [x] a\nb|"), LineKind.CHECK).text)
        assertEquals("x\n  - |a\ny", s(toggleLines(e("x\n  |a\ny"), LineKind.BULLET)))
        var h = e("T|")
        val seen = List(4) { h = toggleLines(h, LineKind.HEADING); h.text }
        assertEquals(listOf("# T", "## T", "### T", "T"), seen)
        assertEquals("|a", s(toggleLines(e("- |a"), LineKind.BULLET)))
        assertEquals("|a", s(toggleLines(e("|- a"), LineKind.BULLET)))
        assertEquals("  - a|", s(indent(e("- a|"), true)))
        assertEquals("- a|", s(indent(e("  - a|"), false)))
        assertEquals("|a", s(indent(e("|a"), false)))
    }

    @Test fun enterContinuesLists() {
        fun enter(before: String): String? {
            val b = e(before)
            return s(continueList(b.text, Edit(b.text.substring(0, b.start) + "\n" + b.text.substring(b.start), b.start + 1)))
        }
        assertEquals("- a\n- |", enter("- a|"))
        assertEquals("- [x] a\n- [ ] |", enter("- [x] a|"))
        assertEquals("  9. a\n  10. |", enter("  9. a|"))
        assertEquals("- a\n- |b", enter("- a|b"))
        assertEquals("- a\n|", enter("- a\n- |"))
        assertNull(enter("a|"))
        assertNull(enter("# a|"))
        assertNull(continueList("- a", Edit("- a\nb\n", 6)))
        assertNull(continueList("- a\n", Edit("- a", 3)))
    }

    @Test fun checkboxes() {
        val t = "x\n  - [ ] a\n- [X] b\n- c"
        assertNull(checkboxAt(t, 0))
        val box = checkboxAt(t, 4)!!
        assertEquals("x\n  - [x] a\n- [X] b\n- c", toggleCheckbox(t, box))
        assertNull(checkboxAt(t, 10))
        assertEquals(1 to 2, checkCount(t))
        assertNull(checkboxAt("- [ ] ", 6))
    }

    @Test fun showKeepsLength() {
        val t = "# Titel\n- [ ] offen **fett**\n- [x] fertig\n* punkt _kursiv_\n1. eins\n> Zitat\n`code` [L](https://a.b) https://c.d/e_f_g\n```\n**nicht**\n```\n2*3*4 snake_case_x ~~weg~~"
        val v = show(t)
        assertEquals(t.length, v.text.length)
        assertTrue(v.styles.all { it.start in 0..t.length && it.end in it.start..t.length })
        fun has(look: Look, part: String) = v.styles.any { it.look == look && t.substring(it.start, it.end) == part }
        assertTrue(has(Look.H1, "# Titel") && has(Look.BOLD, "fett") && has(Look.DONE, "fertig") && has(Look.ITALIC, "kursiv"))
        assertTrue(has(Look.CODE, "code") && has(Look.LINK, "L") && has(Look.QUOTE, "Zitat") && has(Look.STRIKE, "weg") && has(Look.CODE, "**nicht**"))
        assertFalse(has(Look.BOLD, "nicht"))
        assertFalse(v.styles.any { it.look == Look.ITALIC && t.substring(it.start, it.end) != "kursiv" })
        assertEquals(listOf("https://a.b", "https://c.d/e_f_g"), v.links.map { it.third })
        assertTrue(v.text.contains("☐") && v.text.contains("☑") && v.text.contains("• punkt"))
        for (x in listOf("", "\n", "- [ ] ", "- ", "#", "```", "**", "****", "[](", "- [ ]")) assertEquals(x.length, show(x).text.length)
    }

    @Test fun historyGroupsTyping() {
        var t = 0L
        val h = History { t }
        h.changed(Edit("", 0), false); t += 100
        h.changed(Edit("a", 1), false); t += 100
        h.changed(Edit("ab", 2), true)
        assertEquals("ab", h.undo(Edit("**ab**", 2))!!.text)
        assertEquals("", h.undo(Edit("ab", 2))!!.text)
        assertFalse(h.canUndo)
        assertEquals("ab", h.redo(Edit("", 0))!!.text)
        h.changed(Edit("ab", 2), false)
        assertFalse(h.canRedo)
    }

    @Test fun headingsAndSearch() {
        assertEquals("Milch", note(1, "", "\n- [ ] **Milch**\n- Brot").copy().heading.removePrefix("☐ "))
        assertEquals("Brot", note(1, "", "Milch\n- Brot").preview)
        val list = listOf(note(1, "Einkauf", "Milch und Brot"), note(2, "Brot backen", "Mehl"), note(3, "x", "y", "Rezepte/Brot"))
        assertEquals(listOf(id(2), id(1), id(3)), find(list, "brot").map { it.id })
        assertEquals(listOf(id(1)), find(list, "BROT milch").map { it.id })
        assertTrue(find(list, "  ").isEmpty())
        assertTrue(inFolder("A/B", "A") && !inFolder("AB", "A"))
        assertEquals("a b/c", cleanFolder("/a:b//c./"))
    }

    @Test fun markdownRoundTrip() {
        for (n in listOf(
            note(1, "Mit \"Zitat\" \\ und: Doppelpunkt", "Text\n\n---\nid: x\n---\n"),
            note(2, "", ""), note(3, "---", "---\na: b\n---\nx"), note(4, "ü", "\n\nleer davor"),
            note(5).copy(pinned = true, trashed = 99_000, folder = "A/B"),
        )) {
            val p = fromMarkdown(toMarkdown(n), "egal.md", n.folder, 5)
            assertEquals(n.id, p.id)
            assertEquals(n, p.note)
        }
        val foreign = fromMarkdown("# Rezept #\r\n\r\nMehl", "datei.md", "Küche", 77)
        assertNull(foreign.id)
        assertEquals("Rezept" to "Mehl", foreign.note.title to foreign.note.body)
        assertEquals("datei", fromMarkdown("---\n\nText", "datei.txt", "", 1).note.title)
        assertEquals("---\n\nText", fromMarkdown("---\n\nText", "datei.txt", "", 1).note.body)
        val other = fromMarkdown("---\ntitle: 'It''s'\ntags:\n  - a\ncreated: 2024-01-02T03:04:05Z\n---\nBody", "z.md", "", 9)
        assertEquals("It's" to "Body", other.note.title to other.note.body)
        assertEquals(1704164645000, other.note.created)
    }

    private val state = HashMap<String, Saved>()
    private fun backup(notes: List<Note>, dir: File = tmp.root) =
        Backup.run(LocalTree(dir), notes, HashMap(state), { File(store(), it) }) { id, s -> if (s == null) state.remove(id) else state[id] = s }
    private fun store() = File(tmp.root.parentFile, tmp.root.name + "-store").apply { mkdirs() }
    private fun files() = tmp.root.walk().filter { it.isFile }.map { it.relativeTo(tmp.root).path }.sorted().toList()

    @Test fun backupFollowsChanges() {
        File(tmp.root, "T1.md").writeText("fremd")
        var a = note(1); var b = note(2, "Gleich", "eins", "Arbeit"); val c = note(3, "gleich", "zwei", "Arbeit")
        assertEquals(3, backup(listOf(a, b, c)))
        assertEquals(listOf("Arbeit/Gleich.md", "Arbeit/gleich (1).md", "T1 (1).md", "T1.md"), files())
        assertEquals(0, backup(listOf(a, b, c)))
        a = a.copy(title = "Neu", rev = 2)
        b = b.copy(trashed = 5, rev = 2)
        assertEquals(2, backup(listOf(a, b, c)))
        assertEquals(listOf("Arbeit/gleich (1).md", "Neu.md", "T1.md", "Trash/Gleich.md"), files())
        assertEquals("fremd", File(tmp.root, "T1.md").readText())
        // Vom Nutzer gelöschte Sicherung kommt zurück
        File(tmp.root, "Neu.md").delete()
        assertEquals(1, backup(listOf(a, b, c)))
        // Endgültig gelöscht
        assertEquals(1, backup(listOf(a, c)))
        assertEquals(listOf("Arbeit/gleich (1).md", "Neu.md", "T1.md"), files())
        // Eine fremde Datei am alten Platz bleibt stehen
        File(tmp.root, "Neu.md").writeText("jetzt fremd")
        backup(listOf(c))
        assertEquals("jetzt fremd", File(tmp.root, "Neu.md").readText())
    }

    @Test fun restoreAfterReinstall() {
        val notes = listOf(note(1, folder = "A/B"), note(2).copy(pinned = true), note(3).copy(trashed = 9000, folder = "A"))
        backup(notes)
        val found = Backup.read(LocalTree(tmp.root))
        val m = Backup.merge(emptyList(), found.notes)
        assertEquals(notes.sortedBy { it.id }, m.add.sortedBy { it.id })
        // Neue Installation sichert in denselben Ordner: keine doppelten Dateien
        state.clear()
        val before = files()
        backup(m.add)
        assertEquals(before, files())
        assertEquals(3, Backup.merge(m.add, Backup.read(LocalTree(tmp.root)).notes).same)
    }

    @Test fun mergeNeverOverwritesNewer() {
        val mine = note(1, time = 5000)
        val older = Parsed(mine.id, mine.copy(body = "alt", modified = 4000))
        val newer = Parsed(mine.id, mine.copy(body = "neu", modified = 6000))
        assertEquals(1, Backup.merge(listOf(mine), listOf(older)).same)
        assertEquals(listOf("neu" to 2L), Backup.merge(listOf(mine), listOf(newer)).update.map { it.body to it.rev })
        val foreign = fromMarkdown("Hallo", "a.txt", "", 1)
        val once = Backup.merge(emptyList(), listOf(foreign, fromMarkdown("Hallo", "a.txt", "", 2)))
        assertEquals(1, once.add.size)
        assertTrue(Backup.merge(once.add, listOf(fromMarkdown("Hallo", "a.txt", "", 3))).add.isEmpty())
    }

    @Test fun importSkipsOtherFiles() {
        File(tmp.root, "Ordner/tief").mkdirs()
        File(tmp.root, "Ordner/tief/n.TXT").writeBytes("Grüße".toByteArray(Charsets.ISO_8859_1))
        File(tmp.root, "bild.png").writeBytes(byteArrayOf(1, 0, 2))
        File(tmp.root, "kaputt.txt").writeBytes(byteArrayOf(1, 0, 2))
        File(tmp.root, ".obsidian").mkdirs(); File(tmp.root, ".obsidian/x.md").writeText("x")
        val f = Backup.read(LocalTree(tmp.root))
        assertEquals("Ordner/tief" to "Grüße", f.notes.single().note.let { it.folder to it.body })
        assertEquals(1, f.skipped)
        assertEquals(listOf(listOf("bild.png")), f.files)
    }

    @org.junit.After fun cleanStore() { store().deleteRecursively() }

    private fun attach(name: String, data: String = name) = Attachment.named(name).also { File(store(), it.file).writeText(data) }

    @Test fun attachmentNames() {
        val a = Attachment.named("Mein Foto (1) [ü].JPG")
        assertEquals("Mein Foto (1) [ü].JPG", a.name)
        assertTrue(a.file, Regex("[0-9a-f]{12}-Mein_Foto_1_ü\\.jpg").matches(a.file))
        assertEquals(FileKind.IMAGE, a.kind)
        assertEquals("file", Attachment.named("???").file.substringAfter('-'))
        assertFalse(Attachment.named("../../x/y.txt").file.contains('/'))
        val list = listOf(a, Attachment.named("b.m4a"))
        assertEquals(list, decodeFiles(encodeFiles(list)))
        assertTrue(decodeFiles("").isEmpty())
    }

    @Test fun attachmentsRoundTrip() {
        val a = attach("Foto.jpg"); val b = attach("Plan [2].pdf"); val c = attach("Alt.jpg")
        var one = note(1, folder = "A/B").copy(files = listOf(a, b))
        val two = note(2, "", "").copy(files = listOf(c))
        assertEquals("Alt.jpg", two.heading)
        assertEquals(5, backup(listOf(one, two)))
        val text = File(tmp.root, "A/B/T1.md").readText()
        assertTrue(text, text.contains("![Foto.jpg](../../attachments/${a.file})") && text.contains("[Plan (2).pdf](../../attachments/${b.file})"))
        assertTrue(File(tmp.root, "A/B/../../attachments/${a.file}").exists())
        assertEquals(0, backup(listOf(one, two)))
        val back = Backup.read(LocalTree(tmp.root)).notes.first { it.id == one.id }.note
        assertEquals(one.body, back.body)
        assertEquals(one.files.map { it.file }, back.files.map { it.file })
        // Anhang entfernt: verschwindet auch aus der Sicherung, andere bleiben
        one = one.copy(files = listOf(b), rev = 2)
        assertEquals(2, backup(listOf(one, two)))
        assertEquals(setOf(b.file, c.file), File(tmp.root, "attachments").list()!!.toSet())
        // Fehlt die Datei auf dem Handy, bricht die Sicherung nicht ab
        File(store(), "weg").delete()
        backup(listOf(one, two, note(3).copy(files = listOf(Attachment("weg", "weg")))))
        assertTrue(File(tmp.root, "T3.md").exists())
        // Text, der nur so aussieht wie der Block
        val odd = note(9, "x", "a\n\n<!-- attachments -->\nkein Link")
        assertEquals(odd, fromMarkdown(toMarkdown(odd), "x.md", "", 1).note)
    }

    @Test fun foreignPictures() {
        val (text, refs) = takeRefs("Vorher\n\n![Bild](img/a%20b.png \"T\")\n\n![[Skizze.jpg|300]]\n\n[Datei](../x.pdf) [Web](https://a.b/c.png) [Notiz](n.md) ![](https://a.b/d.png)")
        assertEquals("Vorher\n\nDatei [Web](https://a.b/c.png) [Notiz](n.md) ![](https://a.b/d.png)", text)
        assertEquals(listOf("img/a%20b.png", "Skizze.jpg", "../x.pdf"), refs.map { it.target })
        val files = listOf(listOf("N", "img", "a b.png"), listOf("Medien", "skizze.JPG"), listOf("x.pdf"))
        assertEquals(files, refs.map { Backup.resolve(it, "N", files) })
        assertNull(Backup.resolve(Ref("../../../etc/passwd.txt", ""), "N", files))
        assertEquals("Text ohne alles\n\n\n\nx", takeRefs("Text ohne alles\n\n\n\nx").first)
    }

    @Test fun drawings() {
        val d = Drawing(1500f, listOf(Stroke(listOf(1.25f, 2f, 300f, 400.5f), 0xFF1155CC.toInt(), 6f), Stroke(listOf(5f, 5f), 0xFF000000.toInt(), 12f)))
        val back = Drawing.fromSvg(d.toSvg())!!
        assertEquals(1500f, back.height)
        assertEquals(listOf(0xFF1155CC.toInt(), 0xFF000000.toInt()), back.strokes.map { it.color })
        assertEquals(400.5f, back.strokes[0].points[3])
        assertEquals(back, Drawing.fromSvg(back.toSvg()))
        assertNull(Drawing.fromSvg("<svg viewBox=\"0 0 1000 5\"></svg>"))
        val s = Stroke(listOf(0f, 0f, 100f, 0f), 0, 4f)
        assertTrue(s.isHit(50f, 10f, 10f))
        assertFalse(s.isHit(50f, 20f, 10f))
        assertFalse(s.isHit(130f, 0f, 10f))
        assertTrue(d.strokes[1].isHit(8f, 5f, 1f))
    }
}
