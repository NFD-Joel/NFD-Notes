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
        Backup.run(LocalTree(dir), notes, HashMap(state)) { id, s -> if (s == null) state.remove(id) else state[id] = s }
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
        assertEquals(2, f.skipped)
    }
}
