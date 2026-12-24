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

    // ---- Versteckte Zeichen

    private fun key(e: Edit, add: String) = e.text.replaceRange(e.start, e.end, add).let { typed(e, Edit(it, e.start + add.length)) }
    private fun del(e: Edit) = if (e.start < e.end) key(e, "") else if (e.start == 0) e else typed(e, Edit(e.text.removeRange(e.start - 1, e.start), e.start - 1))
    private fun seen(e: Edit) = show(e.text, if (e.start == e.end) e.start else -1).visible

    @Test fun marksAreHidden() {
        val v = show("# Titel\nEin **fetter**, _kursiver_ und ~~alter~~ `code` [Link](https://a.b) ***beides***\n> Zitat\n2*3*4 snake_case_x")
        assertEquals("Titel\nEin fetter, kursiver und alter code Link beides\n▎ Zitat\n2*3*4 snake_case_x", v.visible)
        for (i in 0..v.visible.length) assertEquals(i, v.toVisible(v.toSource(i)))
        assertEquals("# ", show("# ").visible)
        // Am Anfang der Überschrift schreibt man hinter dem Zeichen weiter
        assertEquals(2, show("# Titel").toSource(0))
    }

    @Test fun typingWithHiddenMarks() {
        var t = e("a |")
        t = toggleWrap(t, "**")
        assertEquals("a ", seen(t))
        for (c in "zwei Worte ") { t = key(t, c.toString()); assertFalse(seen(t), '*' in seen(t)) }
        t = toggleWrap(t, "**")
        assertEquals("a **zwei Worte** |", s(t))
        // Löschen über das Ende hinweg nimmt sichtbare Zeichen, nie ein halbes Paar
        t = del(del(t))
        assertEquals("a **zwei Wort|**", s(t))
        assertEquals("a |", s((1..9).fold(t) { x, _ -> del(x) }))
        assertEquals("a|", s(del(e("a **|**"))))
        assertEquals("|", s(del(e("**|**"))))
        assertEquals("|Titel", s(del(e("# |Titel"))))
        assertEquals("  |x", s(del(e("  - [ ] |x"))))
        assertEquals("|x", s(del(e("|x"))))
        assertEquals("**fett**\n|", s(key(e("**fett|**"), "\n")))
        assertEquals("**fe**\n|**tt**", s(key(e("**fe|tt**"), "\n")))
        assertEquals("\n# |Titel", s(key(e("# |Titel"), "\n")))
        // Cursor weg: leeres Paar verschwindet, Leerzeichen wandern hinaus
        assertEquals("|ab ", s(typed(e("ab **|**"), Edit("ab ****", 0))))
        assertEquals("|a **b** ", s(typed(e("a **b |**"), Edit("a **b **", 0))))
        // Auswahl umfasst immer das ganze Paar
        assertEquals("a |**b**| c", s(typed(e("|a **b** c"), Edit("a **b** c", 2, 5))))
        assertEquals("**w|or|t**", s(typed(e("|**wort**"), Edit("**wort**", 3, 5))))
    }

    @Test fun boldOnParts() {
        assertEquals("**n** _|_**ett**", s(key(e("**n**_|_**ett**"), " ")))
        assertEquals("e **zw** ~~|~~**ei** v", s(key(e("e **zw**~~|~~**ei** v"), " ")))
        assertEquals("n **zw** ~~|~~**ei drei** vier", s(key(e("n **zw**~~|~~**ei drei** vier"), " ")))
        assertEquals("**zw** ~~x|~~**ei**", s(key(e("**zw** ~~|~~**ei**"), "x")))
        assertEquals("**ab** |cd| **ef**", s(toggleWrap(e("**ab |cd| ef**"), "**")))
        assertEquals("**|a b c|**", s(toggleWrap(e("|a **b** c|"), "**")))
        assertEquals("_x_|y|", s(toggleWrap(e("_x_**|y|**"), "**")))
        assertEquals("_**|x|**_", s(toggleWrap(e("_|x|_"), "**")))
        assertEquals("*x*", toggleWrap(e("***|x|***"), "**").text)
    }

    /** Zufällige Eingaben: Auf dem Bildschirm muss immer genau das passieren, was ohne Formatierung passieren würde. */
    @Test fun randomEditing() {
        val r = java.util.Random(7)
        val starts = listOf("eins **zwei drei** vier", "**a** ~~b c~~ d\nneue **Zeile _hier_ und** da", "x _kursiv_ y\n\n**fett**", "wort", "**ab cd ef** **gh**", "a ==gelb _hier_ und== da ==rot **fett**==<!--red--> x")
        var steps = 0
        // Mehrere Formate mitten in einem Wort: dann darf ganz selten ein _ sichtbar werden, mehr nicht.
        var loose = 0
        val bad = ArrayList<String>()
        repeat(20000) { round ->
            var t = Edit(starts[r.nextInt(starts.size)], 0)
            val log = StringBuilder(s(t))
            for (i in 1..12) {
                val v = seen(t)
                val before = show(t.text, if (t.start == t.end) t.start else -1)
                val a = before.toVisible(t.start); val b = before.toVisible(t.end)
                val want: String
                val op = r.nextInt(14)
                when {
                    op < 3 -> { // tippen auf eine Stelle, manchmal eine Auswahl
                        val x = r.nextInt(v.length + 1); val y = if (r.nextInt(3) == 0) r.nextInt(v.length + 1) else x
                        t = typed(t, Edit(t.text, before.toSource(minOf(x, y)), before.toSource(maxOf(x, y)).coerceAtLeast(before.toSource(minOf(x, y)))))
                        want = v
                        log.append("\n  cursor $x $y")
                    }
                    op < 6 -> { t = key(t, listOf("x", " ", "n")[op - 3]); want = v.replaceRange(a, b, listOf("x", " ", "n")[op - 3]); log.append("\n  '${"x n"[op - 3]}'") }
                    op < 9 -> { t = del(t); want = if (a < b) v.removeRange(a, b) else if (a > 0) v.removeRange(a - 1, a) else v; log.append("\n  del") }
                    op > 11 -> { val c = listOf(null, "yellow", "red")[r.nextInt(3)]; t = highlight(t, c); want = v; log.append("\n  marker $c") }
                    op == 9 -> { t = key(t, "\n"); want = v.replaceRange(a, b, "\n"); log.append("\n  enter") }
                    else -> { val m = listOf("**", "~~", "_")[r.nextInt(3)]; t = toggleWrap(t, m); want = v; log.append("\n  $m") }
                }
                log.append("  → ").append("${s(t)}".replace("\n", "⏎"))
                steps++
                if (want != seen(t)) {
                    if (seen(t).replace(Regex("_|==|<!--red-->"), "") == want.replace("_", "")) loose++ else bad += "Runde $round\n$log\n  soll ${want.replace("\n", "⏎")}\n  ist  ${seen(t).replace("\n", "⏎")}"
                    break
                }
            }
        }
        assertTrue("${bad.size} Fehler\n" + bad.sortedBy { it.length }.take(6).joinToString("\n"), bad.isEmpty())
        assertTrue("$loose", loose <= 25)
        assertTrue(steps > 200_000)
    }

    private fun recording(n: Int, title: String, folder: String = "") = note(n, title, "", folder).copy(files = listOf(attach("Recording 2026-01-0$n 10.00.00.m4a", "ton$n")), recording = true)

    @Test fun recordingsInBackup() {
        var a = recording(1, "Vorlesung: Teil 1", "Uni"); val b = recording(2, "Vorlesung Teil 1", "Uni").copy(pinned = true); var c = recording(3, "Idee")
        val n = note(4, "Vorlesung Teil 1", "Text", "Uni")
        assertEquals(4, backup(listOf(a, b, c, n)))
        assertEquals(listOf("Idee.m4a", "Uni/Vorlesung Teil 1 (1).m4a", "Uni/Vorlesung Teil 1.m4a", "Uni/Vorlesung Teil 1.md", "attachments/recordings.tsv"), files())
        assertEquals("ton1", File(tmp.root, "Uni/Vorlesung Teil 1.m4a").readText())
        assertEquals(0, backup(listOf(a, b, c, n)))
        // Zurückholen: alles gleich, auch was nicht im Dateinamen steht
        fun same(want: List<Note>) = Backup.read(LocalTree(tmp.root)).let { f ->
            assertEquals(want.sortedBy { it.id }, f.notes.map { it.note.copy(rev = want.first { w -> w.id == it.note.id }.rev) }.sortedBy { it.id })
            want.filter { it.recording }.forEach { assertEquals("ton" + it.id.last(), File(tmp.root, f.sounds[it.files[0].file]!!.joinToString("/")).readText()) }
        }
        same(listOf(a, b, c, n))
        // Umbenennen, verschieben, Papierkorb
        a = a.copy(title = "Neu", folder = "", rev = 2); c = c.copy(trashed = 9, rev = 2)
        backup(listOf(a, b, c, n))
        assertEquals(listOf("Neu.m4a", "Trash/Idee.m4a", "Uni/Vorlesung Teil 1 (1).m4a", "Uni/Vorlesung Teil 1.md", "attachments/recordings.tsv"), files())
        same(listOf(a, b, c, n))
        // Geschnitten: gleicher Name, neuer Ton
        a = a.copy(files = listOf(attach("neu.m4a", "ton1")), rev = 3)
        File(store(), a.files[0].file).writeText("geschnitten")
        assertEquals(1, backup(listOf(a, b, c, n)))
        assertEquals("geschnitten", File(tmp.root, "Neu.m4a").readText())
        File(store(), a.files[0].file).writeText("ton1"); File(tmp.root, "Neu.m4a").writeText("ton1")
        same(listOf(a, b, c, n))
        // Neu installiert, gleicher Ordner: nichts doppelt
        state.clear()
        backup(listOf(a, b, c, n))
        assertEquals(5, files().size)
        // Fremde Tondatei am selben Platz bleibt
        File(tmp.root, "Fremd.m4a").writeText("fremd")
        val d = recording(5, "Fremd")
        backup(listOf(a, b, c, n, d))
        assertEquals("fremd", File(tmp.root, "Fremd.m4a").readText())
        assertTrue(File(tmp.root, "Fremd (1).m4a").exists())
        // Am Computer dazugelegt oder umbenannt: kommt als Aufnahme mit
        val found = Backup.read(LocalTree(tmp.root)).notes.single { it.id == null }.note
        assertTrue(found.recording && found.title == "Fremd")
        // Gelöscht
        backup(listOf(n))
        assertEquals(listOf("Fremd.m4a", "Uni/Vorlesung Teil 1.md", "attachments/recordings.tsv"), files())
        // Fremder Ordner ohne Liste: Musik wird nicht zur Aufnahme
        val music = tmp.newFolder("musik").also { File(it, "Lied.mp3").writeText("x") }
        assertTrue(Backup.read(LocalTree(music)).notes.isEmpty())
    }

    @Test fun oldRecordingsBecomeOwn() {
        val began = java.time.LocalDateTime.of(2026, 12, 24, 8, 1, 2).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val f = Attachment("x.m4a", "Recording 2026-12-24 08.01.02.m4a")
        val n = Note(id(1), "Recording 2026-12-24 08.01", "", "Uni", created = began, modified = began, files = listOf(f))
        assertTrue(wasRecording(n))
        assertTrue(wasRecording(n.copy(title = "Vorlesung")))
        assertFalse(wasRecording(n.copy(body = "Text")))
        assertFalse(wasRecording(n.copy(title = "Alte Notiz", created = began - 60_000)))
        assertFalse(wasRecording(n.copy(files = listOf(f, f.copy(file = "y.m4a")))))
        assertEquals("Teil 1.m4a", namedSound(n.copy(title = "Teil: 1"))!!.name)
        // Die alte Notizdatei verschwindet aus der Sicherung, die Tondatei kommt an ihren Platz
        val old = n.copy(files = listOf(attach("Recording 2026-12-24 08.01.02.m4a")))
        backup(listOf(old))
        backup(listOf(old.copy(recording = true, rev = 2)))
        assertEquals(listOf("Uni/Recording 2026-12-24 08.01.m4a", "attachments/recordings.tsv"), files())
    }

    @Test fun cutting() {
        val c = Cut(listOf(Part(0, 10_000)))
        val d = c.remove(3000, 6000)
        assertEquals(listOf(Part(0, 3000), Part(6000, 10_000)), d.parts)
        assertEquals(7000, d.length)
        assertEquals(2999, d.toSource(2999)); assertEquals(6000, d.toSource(3000)); assertEquals(10_000, d.toSource(9000))
        assertEquals(listOf(Part(2000, 3000), Part(6000, 7000)), d.keep(2000, 4000).parts)
        assertEquals(listOf(Part(0, 2000), Part(7000, 10_000)), d.remove(2000, 4000).parts)
        assertEquals(c, c.remove(5000, 5000))
        assertEquals(listOf(Part(500, 10_000)), c.remove(0, 500).parts)
        // Gegenprobe mit einer Liste
        val r = java.util.Random(3)
        repeat(2000) {
            var cut = Cut(listOf(Part(0, 400))); var list = (0 until 400).toList()
            repeat(6) {
                val x = r.nextInt(list.size + 1); val y = x + r.nextInt(list.size - x + 1)
                if (r.nextBoolean() && y > x) { cut = cut.keep(x, y); list = list.subList(x, y) } else if (y - x < list.size) { cut = cut.remove(x, y); list = list.subList(0, x) + list.subList(y, list.size) }
            }
            assertEquals(list, cut.parts.flatMap { it.from until it.to })
            assertEquals(list, list.indices.map(cut::toSource))
        }
        val wave = ByteArray(200) { if (it in 60 until 120) 0 else 200.toByte() }
        assertTrue(bars(wave, c, 0, 10_000, 50).let { it[0] > 0.7f && it[20] == 0f && it[49] > 0.7f })
        assertTrue(bars(wave, d, 0, 7000, 50).all { it > 0.7f })
    }

    @Test fun reminderTimes() {
        val z = java.time.ZoneId.of("America/Asuncion")
        fun t(s: String, zone: java.time.ZoneId = z) = java.time.LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
        assertNull(nextTime(1, "", 5, z)); assertNull(nextTime(1, "unsinn", 5, z))
        assertEquals(t("2026-12-25T08:00"), nextTime(t("2026-12-24T08:00"), "daily", t("2026-12-24T08:00"), z))
        // Handy war tagelang aus: gleich der nächste Termin in der Zukunft
        assertEquals(t("2027-01-03T08:00"), nextTime(t("2026-12-24T08:00"), "daily", t("2027-01-02T09:00"), z))
        assertEquals(t("2026-12-28T08:00"), nextTime(t("2026-12-25T08:00"), "weekdays", t("2026-12-25T08:00"), z))
        assertEquals(t("2026-12-31T08:00"), nextTime(t("2026-12-24T08:00"), "weekly", t("2026-12-24T09:00"), z))
        val m = repeatFor("monthly", t("2027-01-31T08:00"), z)
        assertEquals("monthly-31", m)
        val feb = nextTime(t("2027-01-31T08:00"), m, t("2027-01-31T08:00"), z)!!
        assertEquals(t("2027-02-28T08:00"), feb)
        assertEquals(t("2027-03-31T08:00"), nextTime(feb, m, feb, z))
        val leap = nextTime(t("2028-02-29T08:00"), "yearly-29", t("2028-03-01T00:00"), z)!!
        assertEquals(t("2029-02-28T08:00"), leap)
        assertEquals(t("2032-02-29T08:00"), nextTime(leap, "yearly-29", t("2031-06-01T00:00"), z))
        val berlin = java.time.ZoneId.of("Europe/Berlin")
        assertEquals(t("2027-03-28T08:00", berlin), nextTime(t("2027-03-27T08:00", berlin), "daily", t("2027-03-27T08:00", berlin), berlin))
        assertEquals("monthly", repeatKind("monthly-31")); assertEquals("", cleanRepeat("monthly-1; x")); assertEquals("weekly", cleanRepeat("weekly"))
    }

    private val secret = Secret.create("Geheim ä 123", 1000)
    private fun lockedBackup(notes: List<Note>, s: Secret? = secret) =
        Backup.run(LocalTree(tmp.root), notes, HashMap(state), { File(store(), it) }, s, File(tmp.root.parentFile, "temp.lock")) { id, v -> if (v == null) state.remove(id) else state[id] = v }

    @Test fun sealedFiles() {
        val big = Attachment.named("groß.bin").also { File(store(), it.file).writeBytes(ByteArray(200_000) { i -> (i * 7).toByte() }) }
        val exact = Attachment.named("leer.txt").also { File(store(), it.file).writeText("") }
        val n = note(1, "Titel: \"x\"", "Text\n\n---\nmehr\n", "A/B").copy(files = listOf(big, exact), locked = true, pinned = true, trashed = 7000, remind = 9000, repeat = "monthly-31")
        val r = recording(2, "Ton", "C").copy(locked = true)
        for (x in listOf(n, r, note(3, "", "").copy(locked = true, title = "leer"))) {
            val data = java.io.ByteArrayOutputStream().also { Sealed.write(x, secret, { f -> File(store(), f) }, it) }.toByteArray()
            assertFalse(String(data, Charsets.ISO_8859_1).contains("Titel") || String(data, Charsets.ISO_8859_1).contains("groß"))
            val out = tmp.newFolder()
            val (rounds, salt) = Sealed.head(data.inputStream())
            val back = Sealed.read(data.inputStream(), Secret.of("Geheim a\u0308 123", rounds, salt)) { File(out, it) }
            assertEquals(x, back)
            x.files.forEach { assertTrue(File(store(), it.file).readBytes().contentEquals(File(out, it.file).readBytes())) }
            assertTrue(out.list()!!.none { it.endsWith(".part") })
            fun fails(d: ByteArray, s: Secret = secret) = runCatching { Sealed.read(d.inputStream(), s) { File(tmp.newFolder(), it) } }.exceptionOrNull()
            assertTrue(fails(data, Secret.of("falsch", rounds, salt)) is WrongPassword)
            // Jede Veränderung fällt auf
            for (i in listOf(0, 30, 60, data.size / 2, data.size - 1)) assertTrue("$i", fails(data.copyOf().also { it[i] = (it[i] + 1).toByte() }) is java.io.IOException)
            assertTrue(fails(data.copyOf(data.size - 1)) is java.io.IOException)
            if (data.size > 70_000) assertTrue(fails(data.copyOf(60 + 65536 + 16)) is java.io.IOException)
            assertTrue(fails(data + 1) is java.io.IOException)
        }
        // Genau an der Stückgrenze
        for (size in listOf(65_536, 131_072, 65_535)) {
            val a = Attachment("g$size", "g").also { File(store(), it.file).writeBytes(ByteArray(size)) }
            val x = note(5).copy(files = listOf(a), locked = true)
            val data = java.io.ByteArrayOutputStream().also { Sealed.write(x, secret, { f -> File(store(), f) }, it) }.toByteArray()
            val out = tmp.newFolder()
            assertEquals(x, Sealed.read(data.inputStream(), secret) { File(out, it) })
            assertEquals(size.toLong(), File(out, a.file).length())
        }
    }

    @Test fun lockedInBackup() {
        val pic = attach("Bild.jpg")
        var a = note(1, "Geheimnis", "Text", "Uni").copy(files = listOf(pic)); var r = recording(2, "Ton", "Uni"); val c = note(3)
        lockedBackup(listOf(a, r, c), null)
        assertEquals(listOf("T3.md", "Uni/Geheimnis.md", "Uni/Ton.m4a", "attachments/${pic.file}", "attachments/recordings.tsv"), files())
        a = a.copy(locked = true, rev = 2); r = r.copy(locked = true, rev = 2)
        // Ohne Passwort: die lesbaren Fassungen verschwinden
        lockedBackup(listOf(a, r, c), null)
        assertEquals(listOf("T3.md", "attachments/recordings.tsv"), files())
        assertEquals("", File(tmp.root, "attachments/recordings.tsv").readText())
        // Mit Passwort: nur verschlüsselt, ohne Namen
        lockedBackup(listOf(a, r, c))
        val want = listOf("Locked/${id(1)}.nfdlock", "Locked/${id(2)}.nfdlock", "T3.md", "attachments/recordings.tsv")
        assertEquals(want, files())
        assertEquals(0, lockedBackup(listOf(a, r, c)))
        val found = Backup.read(LocalTree(tmp.root))
        assertEquals(2, found.locked.size); assertEquals(1, found.notes.size); assertTrue(found.files.isEmpty()); assertEquals(0, found.skipped)
        fun opened(s: Secret) = found.locked.map { p -> File(tmp.root, p.joinToString("/")).inputStream().use { Sealed.read(it, s) { f -> File(store(), f) } } }
        assertEquals(listOf(a, r).map { it.copy(rev = 1) }, opened(secret))
        // Neues Passwort: alles neu verschlüsselt, das alte öffnet nichts mehr
        val new = Secret.create("anderes", 1000)
        assertEquals(2, lockedBackup(listOf(a, r, c), new))
        assertTrue(runCatching { opened(secret) }.exceptionOrNull() is WrongPassword)
        assertEquals(2, opened(new).size)
        // Entsperrt: wieder lesbar an seinem Platz
        a = a.copy(locked = false, rev = 3); r = r.copy(locked = false, rev = 3)
        lockedBackup(listOf(a, r, c), new)
        assertEquals(listOf("T3.md", "Uni/Geheimnis.md", "Uni/Ton.m4a", "attachments/${pic.file}", "attachments/recordings.tsv"), files())
        // Direkt gesperrt, solange die lesbare Fassung noch da ist
        a = a.copy(locked = true, rev = 4); r = r.copy(locked = true, rev = 4)
        lockedBackup(listOf(a, r, c), new)
        assertEquals(want, files())
        lockedBackup(listOf(c), new)
        assertEquals(listOf("T3.md", "attachments/recordings.tsv"), files())
        assertFalse(File(tmp.root.parentFile, "temp.lock").exists())
    }

    @Test fun remindersInBackupAndSearch() {
        val a = note(1, "A", "Inhalt", "F").copy(remind = 5000, repeat = "weekly"); val r = recording(2, "Ton").copy(remind = 6000)
        backup(listOf(a, r))
        assertEquals(setOf(a, r), Backup.read(LocalTree(tmp.root)).notes.map { it.note }.toSet())
        assertNull(fromMarkdown("---\nremind: 2026-01-01T00:00:00Z\n---\nx", "x.md", "", 1).note.remind)
        // Liste aus 0.3 ohne Erinnerungen
        val old = "Ton.m4a\t${id(2)}\tTon\t\t1\t2\t\t1\tx.m4a\tx.m4a\n"
        assertTrue(readIndex(old).single().note.pinned)
        val l = a.copy(locked = true)
        assertTrue(find(listOf(l), "Inhalt").isEmpty()); assertEquals(1, find(listOf(l), "a f").size)
        assertEquals("Locked note", l.copy(title = " ").publicTitle)
    }

    @Test fun marker() {
        assertEquals("a ==|gelb|== b", s(highlight(e("a |gelb| b"), "yellow")))
        assertEquals("a ==|gelb|==<!--teal--> b", s(highlight(e("a |gelb| b"), "teal")))
        assertEquals("a ==gelb|==<!--red--> b", s(highlight(e("a ge|lb b"), "red")))
        assertEquals("a gelb| b", s(highlight(e("a ==ge|lb==<!--red--> b"), null)))
        assertEquals("a ==gelb|==<!--green--> b", s(highlight(e("a ==ge|lb==<!--red--> b"), "green")))
        assertEquals("==ab== ==|cd|==<!--red--> ==ef==", s(highlight(e("==ab |cd| ef=="), "red")))
        assertEquals("==|ab cd|==<!--red--> ef", s(highlight(e("|ab ==cd|== ef"), "red")))
        assertEquals("- ==eins==\n- ==zwei==", highlight(Edit("- eins\n- zwei", 0, 13), "yellow").text)
        val v = show("Wert ==2.4 Ω==<!--green-->, ==rau==. x==1 && y==2 und a == b\n=====")
        assertEquals("Wert 2.4 Ω, rau. x==1 && y==2 und a == b\n=====", v.visible)
        assertTrue(v.styles.any { it.look == Look.GREEN } && v.styles.any { it.look == Look.YELLOW })
        assertEquals("Wert 2.4 Ω, rau, x==1 && y==2", plainLine("Wert ==2.4 Ω==<!--green-->, ==rau==, x==1 && y==2"))
        assertEquals("==wort|== ", s(typed(e("==wort |=="), Edit("==wort ==", 0)).let { Edit(it.text, 6) }))
    }

    @Test fun checklists() {
        assertNull(parseChecks("")); assertNull(parseChecks("- [ ] a\nText"))
        val c = parseChecks("- [ ] a\n\n  * [X] b\n- [ ]")!!
        assertEquals(listOf(Check("a"), Check("b", true, "  "), Check("")), c)
        assertEquals("- [ ] a\n  - [x] b\n- [ ] ", c.toBody())
        assertEquals(c, parseChecks(c.toBody()))
    }

    @Test fun colorsInBackup() {
        val a = note(1).copy(color = "teal"); val r = recording(2, "Ton").copy(color = "red")
        backup(listOf(a, r))
        assertEquals(setOf(a, r), Backup.read(LocalTree(tmp.root)).notes.map { it.note }.toSet())
        assertEquals("", cleanColor("pink"))
    }
}
