package com.xaytag.app.core

/** Text mit Auswahl. [start] ist nie größer als [end]. */
data class Edit(val text: String, val start: Int, val end: Int = start)

enum class LineKind { BULLET, CHECK, NUMBER, HEADING, QUOTE }

internal val MARKER = Regex("^(\\s*)([-*+] \\[[ xX]] |[-*+] |\\d{1,9}[.)] |#{1,6} |> )?")
private val CHECK = Regex("^(\\s*[-*+] )\\[([ xX])] ")

private fun lineStart(text: String, at: Int) = text.lastIndexOf('\n', at - 1) + 1
private fun lineEnd(text: String, at: Int) = text.indexOf('\n', at).let { if (it < 0) text.length else it }

/** Macht aus den gewählten Zeilen Listenpunkte, Kästchen und so weiter. Nochmal drücken nimmt es zurück. */
fun toggleLines(e: Edit, kind: LineKind): Edit {
    val from = lineStart(e.text, e.start)
    val to = lineEnd(e.text, if (e.end > e.start && e.text[e.end - 1] == '\n') e.end - 1 else e.end)
    val lines = e.text.substring(from, to).split('\n')
    fun mark(l: String) = MARKER.find(l)!!.groupValues[2]
    fun isKind(m: String) = when (kind) {
        LineKind.CHECK -> '[' in m
        LineKind.BULLET -> m.length == 2 && m[0] in "-*+"
        LineKind.NUMBER -> m.isNotEmpty() && m[0].isDigit()
        LineKind.HEADING -> m.startsWith("#")
        LineKind.QUOTE -> m == "> "
    }
    val used = lines.filter { it.isNotBlank() }.ifEmpty { lines }
    val all = used.all { isKind(mark(it)) }
    var number = 0
    val out = lines.map { l ->
        if (l.isBlank() && lines.size > 1) return@map l
        val m = MARKER.find(l)!!
        val rest = l.substring(m.value.length)
        val new = when (kind) {
            // Überschrift wechselt durch: groß, mittel, klein, keine.
            LineKind.HEADING -> when (mark(l)) { "# " -> "## "; "## " -> "### "; "### " -> ""; else -> "# " }
            LineKind.CHECK -> if (all) "" else if (isKind(mark(l))) mark(l) else "- [ ] "
            LineKind.BULLET -> if (all) "" else "- "
            LineKind.NUMBER -> if (all) "" else "${++number}. "
            LineKind.QUOTE -> if (all) "" else "> "
        }
        m.groupValues[1] + new + rest
    }
    val first = out.first().length - lines.first().length
    val total = out.sumOf { it.length } - lines.sumOf { it.length }
    val text = e.text.replaceRange(from, to, out.joinToString("\n"))
    val start = (e.start + first).coerceIn(from, text.length)
    return Edit(text, start, if (e.start == e.end) start else (e.end + total).coerceIn(start, text.length))
}

fun indent(e: Edit, deeper: Boolean): Edit {
    val from = lineStart(e.text, e.start)
    val to = lineEnd(e.text, e.end)
    val lines = e.text.substring(from, to).split('\n')
    val out = lines.map { l -> if (deeper) "  $l" else l.removePrefix("\t").let { if (it.length < l.length) it else l.drop(l.take(2).takeWhile { c -> c == ' ' }.length) } }
    val first = out.first().length - lines.first().length
    val total = out.sumOf { it.length } - lines.sumOf { it.length }
    val start = (e.start + first).coerceAtLeast(from)
    return Edit(e.text.replaceRange(from, to, out.joinToString("\n")), start, (e.end + total).coerceAtLeast(start))
}

/** Nach Enter geht die Liste weiter. Enter auf einem leeren Punkt beendet sie. null: nichts zu tun. */
fun continueList(old: String, new: Edit): Edit? {
    val at = new.start
    if (new.start != new.end || at == 0 || new.text[at - 1] != '\n' || new.text.length <= old.length) return null
    if (new.text.count { it == '\n' } != old.count { it == '\n' } + 1) return null
    val from = lineStart(new.text, at - 1)
    val line = new.text.substring(from, at - 1)
    val m = MARKER.find(line)!!
    val mark = m.groupValues[2]
    if (mark.isEmpty() || mark.startsWith("#")) return null
    val space = m.groupValues[1]
    if (line.length == m.value.length) {
        if (lineEnd(new.text, at) != at) return null
        return Edit(new.text.removeRange(from, at), from)
    }
    val next = when {
        '[' in mark -> mark[0] + " [ ] "
        mark[0].isDigit() -> (mark.takeWhile { it.isDigit() }.toLong() + 1).toString() + mark.dropWhile { it.isDigit() }
        else -> mark
    }
    val add = space + next
    return Edit(new.text.substring(0, at) + add + new.text.substring(at), at + add.length)
}

/** Stelle des Zeichens zwischen den Klammern, wenn [at] in einem Kästchen liegt. */
fun checkboxAt(text: String, at: Int): Int? {
    if (at !in 0..text.length) return null
    val from = lineStart(text, at)
    val m = CHECK.find(text.substring(from, lineEnd(text, at))) ?: return null
    return (from + m.groupValues[1].length + 1).takeIf { at < from + m.value.length }
}

fun toggleCheckbox(text: String, box: Int): String = text.replaceRange(box, box + 1, if (text[box] == ' ') "x" else " ")

/** Erledigte und alle Kästchen, für die Liste. */
fun checkCount(text: String): Pair<Int, Int> {
    var done = 0
    var all = 0
    text.lineSequence().forEach { l ->
        CHECK.find(l)?.let {
            all++
            if (it.groupValues[2] != " ") done++
        }
    }
    return done to all
}

private val MARKED = Regex("(?<!\\w)==(?=[^\\s=])(.+?)(?<=[^\\s=])==(?:<!--\\w+-->)?|(?<=\\w)==(?=[^\\s=])(.+?)(?<=[^\\s=])==(?:<!--\\w+-->)?(?!\\w)")

fun plainLine(line: String): String {
    val m = MARKER.find(line)!!
    val mark = m.groupValues[2]
    val box = if ('[' in mark) (if (mark[3] == ' ') "☐ " else "☑ ") else ""
    val rest = line.substring(m.value.length)
    if (rest.isBlank()) return ""
    if (Regex("^([-*_])(\\s*\\1){2,}\\s*$").matches(line.trim())) return ""
    return box + rest.replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1").replace(MARKED) { it.groupValues[1].ifEmpty { it.groupValues[2] } }.replace(Regex("\\*\\*|~~|`"), "").replace(Regex("(?<!\\w)_|_(?!\\w)"), "").replace(Regex("(?<![\\w*])\\*([^\\s*][^*]*)\\*(?![\\w*])"), "$1").trim()
}

// ---- Aussehen beim Schreiben

enum class Look { H1, H2, H3, BOLD, ITALIC, STRIKE, CODE, LINK, MARK, DONE, QUOTE, BOX, YELLOW, ORANGE, RED, GREEN, TEAL, VIOLET }
data class Styled(val start: Int, val end: Int, val look: Look)

/**
 * [text] ist gleich lang wie das Original, mit Punkten statt Strichen und Kästchen statt [ ].
 * [hidden]: Bereiche, die nicht angezeigt werden, darunter [heads], die Zeichen vor Überschriften.
 * [fences]: Zeilen in Codeblöcken.
 */
class Shown(
    val text: String, val styles: List<Styled>, val links: List<Triple<Int, Int, String>>,
    val spans: List<Span>, val hidden: List<Pair<Int, Int>>, val heads: List<Pair<Int, Int>>, val fences: List<Pair<Int, Int>>,
    /** Kästchen: Stelle und ob abgehakt. */
    val boxes: List<Pair<Int, Boolean>>,
) {
    private val forward = IntArray(text.length + 1)
    private val back: IntArray

    /** Was wirklich auf dem Bildschirm steht. */
    val visible: String

    init {
        val out = StringBuilder()
        val source = ArrayList<Int>()
        var next = 0
        for (i in 0..text.length) {
            while (next < hidden.size && hidden[next].second <= i) next++
            forward[i] = out.length
            if (source.size == out.length) source += i
            if (i < text.length && (next >= hidden.size || i < hidden[next].first)) out.append(text[i])
        }
        visible = out.toString()
        back = source.toIntArray()
        heads.forEach { (a, b) -> back[forward[a]] = b }
        // Hinter einem Textmarker schreibt man ohne Farbe weiter, sonst käme man am Textende nie wieder heraus.
        spans.sortedByDescending { it.a }.forEach { if (markerColor(it.looks) != null) back[forward[it.d]] = maxOf(back[forward[it.d]], it.d) }
    }

    fun toVisible(i: Int) = forward[i.coerceIn(0, text.length)]

    /** Am Ende eines fetten Wortes geht es fett weiter, davor nicht. */
    fun toSource(i: Int) = back[i.coerceIn(0, visible.length)]
}

private val INLINE = Regex(
    "`([^`\\n]+)`" +
        "|\\[([^]\\n]+)]\\((\\S+?)\\)" +
        "|\\*\\*\\*(?=[^\\s*])([^*\\n]+?)(?<=\\S)\\*\\*\\*(?!\\*)" +
        "|\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*" +
        "|~~(?=\\S)(.+?)(?<=\\S)~~" +
        "|(?<![\\w_])_(?=[^\\s_])(.+?)(?<=[^\\s_])_(?![\\w_])" +
        // Direkt hinter einem Wort, während man davor noch schreibt.
        "|(?<=[^\\W_])_(?=[^\\s_])([^_\\n]+?)(?<=[^\\s_])_(?![\\w_])" +
        "|(?<![\\w*])\\*(?=[^\\s*])([^*\\n]+?)(?<=[^\\s*])\\*(?![\\w*])" +
        "|(https?://[^\\s<>)]+)" +
        // Textmarker. Nicht mitten in Ausdrücken wie x==1 && y==2.
        "|(?<!\\w)==(?=[^\\s=])(.+?)(?<=[^\\s=])==(?:<!--(\\w+)-->)?" +
        "|(?<=\\w)==(?=[^\\s=])(.+?)(?<=[^\\s=])==(?:<!--(\\w+)-->)?(?!\\w)",
)

/** [cursor]: Dort darf ein leeres Paar stehen oder ein Leerzeichen vor dem Ende, solange man schreibt. */
fun show(text: String, cursor: Int = -1): Shown {
    val out = StringBuilder(text)
    val probe = StringBuilder(text)
    val styles = ArrayList<Styled>()
    val links = ArrayList<Triple<Int, Int, String>>()
    val spans = ArrayList<Span>()
    val heads = ArrayList<Pair<Int, Int>>()
    val fences = ArrayList<Pair<Int, Int>>()
    val boxes = ArrayList<Pair<Int, Boolean>>()
    val pairs = if (cursorMatters(text, cursor)) emptyPairs(text, cursor) else emptyList()
    if (pairs.isNotEmpty()) {
        val n = pairs.sumOf { it.length }
        for (i in cursor - n until cursor + n) probe.setCharAt(i, '<')
    } else if (cursorMatters(text, cursor)) {
        var i = cursor - 1
        while (i >= 0 && (text[i] == ' ' || text[i] == '\t')) probe.setCharAt(i--, '<')
    }
    fun inline(from: Int, to: Int) {
        if (from >= to) return
        for (m in INLINE.findAll(probe.substring(from, to))) {
            val a = from + m.range.first
            val b = from + m.range.last + 1
            val g = m.groups
            fun mark(n: Int, deeper: Boolean, vararg looks: Look) {
                looks.forEach { styles += Styled(a + n, b - n, it) }
                spans += Span(a, a + n, b - n, b, looks.toSet())
                if (deeper) inline(a + n, b - n)
            }
            when {
                g[1] != null -> mark(1, false, Look.CODE)
                g[2] != null -> {
                    val mid = a + 1 + g[2]!!.value.length
                    styles += Styled(a + 1, mid, Look.LINK)
                    spans += Span(a, a + 1, mid, b, setOf(Look.LINK))
                    links += Triple(a, b, g[3]!!.value)
                }
                g[4] != null -> mark(3, false, Look.BOLD, Look.ITALIC)
                g[5] != null -> mark(2, true, Look.BOLD)
                g[6] != null -> mark(2, true, Look.STRIKE)
                g[7] != null || g[8] != null || g[9] != null -> mark(1, true, Look.ITALIC)
                g[11] != null || g[13] != null -> {
                    val look = markerLook((g[12] ?: g[14])?.value)
                    val end = a + 2 + (g[11] ?: g[13])!!.value.length
                    styles += Styled(a + 2, end, look)
                    spans += Span(a, a + 2, end, b, setOf(look))
                    inline(a + 2, end)
                }
                g[10] != null -> {
                    styles += Styled(a, b, Look.LINK)
                    links += Triple(a, b, g[10]!!.value)
                }
            }
        }
    }
    var at = 0
    var code = false
    text.split('\n').forEach { line ->
        val end = at + line.length
        val fence = line.trimStart().startsWith("```")
        if (fence || code) {
            fences += at to end
            if (line.isNotEmpty()) styles += Styled(at, end, if (fence) Look.MARK else Look.CODE)
            if (fence) code = !code
        } else {
            val m = MARKER.find(line)!!
            val mark = m.groupValues[2]
            val p = at + m.groupValues[1].length
            val rest = at + m.value.length
            when {
                '[' in mark -> {
                    val done = mark[3] != ' '
                    // "- [ ] " hat sechs Zeichen: Kästchen an die Stelle der Klammer, der Rest wird leer.
                    out.replace(p, p + 6, if (done) "☑     " else "☐     ")
                    styles += Styled(p, p + 1, Look.BOX)
                    boxes += p to done
                    if (done && rest < end) styles += Styled(rest, end, Look.DONE)
                }
                mark.isNotEmpty() && mark[0] in "-*+" -> out.replace(p, p + 1, "•")
                mark.isNotEmpty() && mark[0].isDigit() -> styles += Styled(p, rest, Look.MARK)
                mark == "> " -> {
                    out.replace(p, p + 1, "▎")
                    styles += Styled(p, rest, Look.MARK)
                    styles += Styled(rest, end, Look.QUOTE)
                }
                mark.startsWith("#") -> {
                    // Solange noch nichts dahinter steht, bleibt das Zeichen zu sehen, sonst wirkt der Knopf wie kaputt.
                    if (rest < end) heads += p to rest else styles += Styled(p, rest, Look.MARK)
                    styles += Styled(p, end, when (mark.length) { 2 -> Look.H1; 3 -> Look.H2; else -> Look.H3 })
                }
            }
            inline(rest, end)
        }
        at = end + 1
    }
    var inner = 0
    for (pair in pairs) {
        val n = inner + pair.length
        spans += Span(cursor - n, cursor - inner, cursor + inner, cursor + n, setOf(when (pair) { "**" -> Look.BOLD; "~~" -> Look.STRIKE; else -> Look.ITALIC }))
        inner = n
    }
    val hidden = (heads + spans.flatMap { listOf(it.a to it.b, it.c to it.d) }).sortedBy { it.first }
    return Shown(out.toString(), styles.filter { it.start < it.end }, links, spans, hidden, heads, fences, boxes)
}

/** Rückgängig und Wiederholen. Schnelles Tippen zählt als ein Schritt. */
class History(private val limit: Int = 200, private val now: () -> Long = System::currentTimeMillis) {
    private val back = ArrayDeque<Edit>()
    private val forward = ArrayDeque<Edit>()
    private var last = 0L
    val canUndo get() = back.isNotEmpty()
    val canRedo get() = forward.isNotEmpty()

    /** [old]: Stand vor der Änderung. [own]: eigener Schritt, etwa ein Knopf in der Leiste. */
    fun changed(old: Edit, own: Boolean) {
        val t = now()
        if (own || back.isEmpty() || forward.isNotEmpty() || t - last > 1200) {
            back.addLast(old)
            if (back.size > limit) back.removeFirst()
        }
        forward.clear()
        last = if (own) 0 else t
    }

    fun undo(current: Edit): Edit? = back.removeLastOrNull()?.also { forward.addLast(current); last = 0 }
    fun redo(current: Edit): Edit? = forward.removeLastOrNull()?.also { back.addLast(current); last = 0 }
}
