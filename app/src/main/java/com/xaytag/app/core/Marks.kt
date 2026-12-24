package com.xaytag.app.core

/*
 * Die Zeichen für Fett, Kursiv, Überschrift und so weiter bleiben im Text, damit er normales Markdown ist,
 * werden aber nicht angezeigt. Alles hier sorgt dafür, dass Tippen, Löschen und Auswählen
 * sich so anfühlen, als gäbe es sie nicht, und dass nie ein halbes Paar übrig bleibt.
 */

/** Ein formatiertes Stück: Zeichen davor in [a, b), Zeichen danach in [c, d), der Inhalt dazwischen. */
data class Span(val a: Int, val b: Int, val c: Int, val d: Int, val looks: Set<Look>)

/** Darüber wird nur noch einfacher Text gezeigt, sonst ruckelt das Schreiben. */
const val MAX_STYLED = 60_000

private val PAIRS = listOf("**", "~~", "_")

/** Die leeren Paare um den Cursor, von innen nach außen, nachdem man Fett gedrückt, aber noch nichts geschrieben hat. */
internal fun emptyPairs(text: String, c: Int): List<String> {
    val out = ArrayList<String>()
    var l = c
    var r = c
    while (true) {
        val m = PAIRS.firstOrNull {
            val n = it.length
            it !in out && l >= n && text.startsWith(it, l - n) && text.startsWith(it, r) && text.getOrNull(l - n - 1) != it[0] && text.getOrNull(r + n) != it[0]
        } ?: break
        // "**a**|**b**" sieht genauso aus, ist aber keines.
        if (show(text.removeRange(l, r)).spans.any { it.d == l }) break
        out += m
        l -= m.length
        r += m.length
    }
    return out
}

private fun emptyWidth(text: String, c: Int) = emptyPairs(text, c).sumOf { it.length }

/** Steht der Cursor vor einem Zeichen, das die Anzeige verändert? Nur dann muss sie bei jeder Bewegung neu berechnet werden. */
fun cursorMatters(text: String, c: Int) = c in 0 until text.length && text[c] in "*~_="

fun Shown.looksAt(c: Int): Set<Look> = spans.filter { c in it.b..it.c }.flatMapTo(HashSet()) { it.looks }

private fun Shown.gone(from: Int, to: Int): Boolean {
    var i = from
    while (i < to) i = hidden.firstOrNull { i >= it.first && i < it.second }?.second ?: return false
    return true
}

private data class Change(val from: Int, val to: Int, val text: String)

private fun change(text: String, list: List<Change>, start: Int, end: Int): Edit {
    val out = StringBuilder()
    var at = 0
    var s = start
    var e = end
    list.sortedWith(compareBy({ it.from }, { it.to })).forEach { c ->
        out.append(text, at, c.from).append(c.text)
        at = c.to
        val by = c.text.length - (c.to - c.from)
        if (c.from <= start) s += by
        if (c.from < end) e += by
    }
    out.append(text, at, text.length)
    return Edit(out.toString(), s, maxOf(s, e))
}

private fun spacesBefore(text: String, at: Int): Int {
    var i = at
    while (i > 0 && (text[i - 1] == ' ' || text[i - 1] == '\t')) i--
    return i
}

private fun spacesAfter(text: String, at: Int): Int {
    var i = at
    while (i < text.length && (text[i] == ' ' || text[i] == '\t')) i++
    return i
}

/** Cursor hinter [span] setzen. Leerzeichen am Ende wandern mit hinaus, denn "**so **" ist kein gültiges Fett. */
private fun leave(text: String, at: Int, span: Span): Edit {
    val from = maxOf(spacesBefore(text, at), span.b)
    return Edit(text.substring(0, from) + text.substring(at, span.d) + text.substring(from, at) + text.substring(span.d), span.d)
}

private fun Shown.endingAt(at: Int) = spans.filter { at in it.b..it.c && gone(at, it.c) }.minByOrNull { it.a }

// ---- Fett, kursiv, durchgestrichen

fun toggleWrap(e: Edit, mark: String): Edit {
    val look = when (mark) { "**" -> Look.BOLD; "~~" -> Look.STRIKE; else -> Look.ITALIC }
    val n = mark.length
    return if (e.start == e.end) toggleAt(e, mark, n, look) else if ('\n' in e.text.substring(e.start, e.end).trim()) toggleMany(e, mark, look) else toggleRange(e, mark, n, look)
}

/** Neben dem gleichen Zeichen wäre ein neues Paar nicht zu erkennen. */
private fun free(text: String, c: Int, mark: String) = text.getOrNull(c - 1) != mark[0] && text.getOrNull(c) != mark[0]

private fun toggleAt(e: Edit, mark: String, n: Int, look: Look): Edit {
    val c = e.start
    // Schon eingeschaltete, noch leere Formate kurz herausnehmen und danach wieder einsetzen.
    val open = emptyPairs(e.text, c)
    if (open.isNotEmpty()) {
        val w = open.sumOf { it.length }
        val plain = Edit(e.text.removeRange(c - w, c + w), c - w)
        val out = if (mark in open) plain else toggleAt(plain, mark, n, look)
        return (open - mark).filter { free(out.text, out.start, it) }.reversed().fold(out) { x, m -> Edit(x.text.substring(0, x.start) + m + m + x.text.substring(x.start), x.start + m.length) }
    }
    val s = show(e.text, c)
    // Direkt neben einem solchen Stück: dort weiterschreiben, statt ein zweites anzufangen.
    if (s.spans.none { look in it.looks && c in it.b..it.c }) {
        s.spans.firstOrNull { look in it.looks && s.gone(minOf(it.d, c), c) && it.d <= c && it.d - it.c == n }?.let { return Edit(e.text, it.c) }
        s.spans.firstOrNull { look in it.looks && it.a == c }?.let { return Edit(e.text, it.b) }
    }
    // In Code und Links gibt es kein Fett: davor oder dahinter weiterschreiben geht, mittendrin nicht.
    val sp = s.spans.lastOrNull { look in it.looks && c in it.b..it.c }
        ?: return if (s.spans.any { c in it.b..it.c && (Look.CODE in it.looks || Look.LINK in it.looks) }) e
        else if (!free(e.text, c, mark) || look == Look.ITALIC && word(e.text.getOrNull(c - 1)) && word(e.text.getOrNull(c))) e else Edit(e.text.substring(0, c) + mark + mark + e.text.substring(c), c + n)
    if (s.gone(c, sp.c)) return leave(e.text, c, sp)
    if (s.gone(sp.b, c)) return Edit(e.text, sp.a)
    // Mittendrin: aufteilen, dazwischen geht es normal weiter.
    if (s.spans.any { it.a >= sp.b && it.d <= sp.c && c > it.a && c < it.d }) return change(e.text, unmark(e.text, sp, n), c, c)
    val left = spacesBefore(e.text, c)
    val right = spacesAfter(e.text, c)
    if (look == Look.ITALIC && left == right) return e
    return Edit(e.text.substring(0, left) + mark + e.text.substring(left, right) + mark + e.text.substring(right), c + n)
}

/** Nimmt [n] Zeichen auf jeder Seite weg. Bei "***" bleibt so das andere Format stehen. */
private fun unmark(text: String, sp: Span, n: Int) = listOf(
    Change(sp.a, sp.b, text.substring(sp.a, sp.b).drop(n)), Change(sp.c, sp.d, text.substring(sp.c, sp.d).drop(n)),
)

private fun toggleRange(e: Edit, mark: String, n: Int, look: Look): Edit {
    val text = e.text
    val s = show(text)
    var a = e.start
    var b = e.end
    fun trim() {
        while (a < b) a = s.hidden.firstOrNull { a >= it.first && a < it.second }?.second ?: if (text[a].isWhitespace()) a + 1 else break
        while (b > a) b = s.hidden.firstOrNull { b > it.first && b <= it.second }?.first ?: if (text[b - 1].isWhitespace()) b - 1 else break
    }
    trim()
    if (a >= b) return e
    val sp = s.spans.firstOrNull { look in it.looks && a >= it.b && b <= it.c }
    // Kursiv nur in ganzen Wörtern.
    if (look == Look.ITALIC) {
        while (true) {
            var next = b
            while (true) next = s.hidden.firstOrNull { next >= it.first && next < it.second }?.second ?: break
            if (word(text.getOrNull(next)) && word(text[b - 1])) b = next + 1 else break
        }
        if (sp != null) while (a > 0 && word(text[a - 1]) && word(text[a])) a--
    }
    if (sp != null) {
        val whole = s.gone(sp.b, a) to s.gone(b, sp.c)
        val from = spacesBefore(text, a)
        val to = spacesAfter(text, b)
        val left = whole.first || s.gone(sp.b, from)
        val right = whole.second || s.gone(to, sp.c)
        val inner = s.spans.filter { it.a >= sp.b && it.d <= sp.c }
        val crossing = (!left && inner.any { a > it.a && a < it.d }) || (!right && inner.any { b > it.a && b < it.d })
        if (crossing) return change(text, unmark(text, sp, n), a, b)
        val (open, close) = unmark(text, sp, n)
        // Bei "***" lässt sich nur das Ganze ändern.
        if (sp.b - sp.a != n && !(left && right)) return change(text, listOf(open, close), a, b)
        return change(text, listOf(if (left) open else Change(from, from, mark), if (right) close else Change(to, to, mark)), a, b)
    }
    // Was nur halb in der Auswahl liegt, kommt ganz hinein. Sonst würden sich die Zeichen überkreuzen.
    var again = true
    while (again) {
        again = false
        for (x in s.spans) {
            val solid = Look.CODE in x.looks || Look.LINK in x.looks || look in x.looks
            val touches = if (look in x.looks) a <= x.d && b >= x.a else a < x.d && b > x.a
            val inside = a >= x.b && b <= x.c
            val around = a <= x.a && b >= x.d
            if (touches && !around && (solid || !inside)) {
                a = minOf(a, x.a)
                b = maxOf(b, x.d)
                again = true
            }
        }
    }
    val old = s.spans.filter { look in it.looks && it.a >= a && it.d <= b }.flatMap { unmark(text, it, n) }
    val inner = change(text.substring(a, b), old.map { Change(it.from - a, it.to - a, it.text) }, 0, 0).text
    return Edit(text.substring(0, a) + mark + inner + mark + text.substring(b), a + n, a + n + inner.length)
}

private fun toggleMany(e: Edit, mark: String, look: Look): Edit {
    val from = e.text.lastIndexOf('\n', e.start - 1) + 1
    val to = e.text.indexOf('\n', if (e.text[e.end - 1] == '\n') e.end - 1 else e.end).let { if (it < 0) e.text.length else it }
    val lines = e.text.substring(from, to).split('\n')
    fun rest(l: String) = MARKER.find(l)!!.value.length
    fun marked(l: String) = show(l).let { s -> s.spans.any { look in it.looks && s.gone(rest(l), it.b) && s.gone(it.c, l.trimEnd().length) } }
    // Eine Zeile zählt nur ganz: Bei mehreren Zeilen ist fast immer der ganze Absatz gemeint.
    val used = lines.filter { rest(it) < it.trimEnd().length }
    val all = used.isNotEmpty() && used.all(::marked)
    val out = lines.joinToString("\n") { l -> if (l !in used || (!all && marked(l))) l else toggleRange(Edit(l, rest(l), l.length), mark, mark.length, look).text }
    return Edit(e.text.replaceRange(from, to, out), from, from + out.length)
}

// ---- Textmarker

/** Farben für Markierungen und Einträge, überall gleich benannt. Blau fehlt mit Absicht: Das heißt in den Apps "aktiv". */
val COLORS = listOf("yellow", "orange", "red", "green", "teal", "violet")
private val MARKERS = listOf(Look.YELLOW, Look.ORANGE, Look.RED, Look.GREEN, Look.TEAL, Look.VIOLET)
fun markerLook(color: String?): Look = MARKERS[COLORS.indexOf(color).coerceAtLeast(0)]
fun markerColor(looks: Collection<Look>): String? = MARKERS.indexOfFirst { it in looks }.takeIf { it >= 0 }?.let(COLORS::get)

/** Gelb ist die übliche Schreibweise ==Text==. Andere Farben stehen dahinter als Kommentar, den andere Programme nicht anzeigen. */
private fun closing(color: String) = if (color == "yellow") "==" else "==<!--$color-->"

/** Markiert die Auswahl, ohne Auswahl das Wort am Cursor. [color] null nimmt die Markierung weg. */
fun highlight(e: Edit, color: String?): Edit {
    if (e.start < e.end && '\n' in e.text.substring(e.start, e.end).trim()) {
        val from = e.text.lastIndexOf('\n', e.start - 1) + 1
        val to = e.text.indexOf('\n', e.end).let { if (it < 0) e.text.length else it }
        var at = from
        val out = e.text.substring(from, to).split('\n').joinToString("\n") { l ->
            val a = maxOf(e.start - at, MARKER.find(l)!!.value.length).coerceAtMost(l.length)
            val b = (e.end - at).coerceIn(a, l.length)
            at += l.length + 1
            if (l.substring(a, b).isBlank()) l else highlight(Edit(l, a, b), color).text
        }
        return Edit(e.text.substring(0, from) + out + e.text.substring(to), from, from + out.length)
    }
    // Leerzeichen am Ende eines Formats erst hinausschieben, sonst ist es danach nicht mehr gültig.
    if (e.start == e.end && e.start > 0 && emptyWidth(e.text, e.start) == 0 && e.text[e.start - 1].isWhitespace()) {
        val before = show(e.text, e.start)
        before.endingAt(e.start)?.let { sp ->
            val from = maxOf(spacesBefore(e.text, e.start), sp.b)
            val out = highlight(Edit(leave(e.text, e.start, sp).text, from), color).text
            return Edit(out, show(out).toSource(before.toVisible(e.start)))
        }
    }
    if (e.start == e.end) emptyWidth(e.text, e.start).takeIf { it > 0 }?.let { return highlight(Edit(e.text.removeRange(e.start - it, e.start + it), e.start - it), color) }
    val text = e.text
    val s = show(text, if (e.start == e.end) e.start else -1)
    if (s.fences.any { e.start >= it.first && e.start <= it.second }) return e
    fun marker(x: Span) = x.looks.any { it in MARKERS }
    var a = e.start
    var b = e.end
    if (a == b) {
        val here = s.spans.lastOrNull { marker(it) && a in it.b..it.c }
        if (here != null) {
            a = here.b
            b = here.c
        } else {
            while (a > 0 && word(text[a - 1])) a--
            while (b < text.length && word(text[b])) b++
        }
    }
    while (a < b) a = s.hidden.firstOrNull { a >= it.first && a < it.second }?.second ?: if (text[a].isWhitespace()) a + 1 else break
    while (b > a) b = s.hidden.firstOrNull { b > it.first && b <= it.second }?.first ?: if (text[b - 1].isWhitespace()) b - 1 else break
    if (a >= b) return e
    // Andere Formate, die nur halb in der Auswahl liegen, kommen ganz hinein.
    var again = true
    while (again) {
        again = false
        for (x in s.spans) {
            if (a >= x.d || b <= x.a || (a <= x.a && b >= x.d)) continue
            val inside = a >= x.b && b <= x.c
            val cuts = if (marker(x)) s.spans.any { it !== x && it.a >= x.b && it.d <= x.c && ((a > it.a && a < it.d) || (b > it.a && b < it.d)) }
            else !inside || Look.CODE in x.looks || Look.LINK in x.looks
            if (cuts) {
                a = minOf(a, x.a)
                b = maxOf(b, x.d)
                again = true
            }
        }
        if (word(text.getOrNull(a - 1)) && word(text.getOrNull(b)) && word(text[b - 1])) {
            while (word(text.getOrNull(b))) b++
            again = true
        }
    }
    val touched = s.spans.filter { marker(it) && it.a < b && it.d > a }
    val left = touched.firstOrNull { a > it.b && a < it.d }
    val right = touched.firstOrNull { b < it.c && b > it.a }
    fun piece(from: Int, to: Int, x: Span): String {
        val t = text.substring(from, to)
        if (t.isBlank()) return t
        return t.takeWhile { it == ' ' } + "==" + t.trim() + closing(markerColor(x.looks)!!) + t.takeLastWhile { it == ' ' }
    }
    val head = text.substring(0, left?.a ?: touched.minOfOrNull { it.a }?.coerceAtMost(a) ?: a) + if (left != null) piece(left.b, a, left) else ""
    val tail = (if (right != null) piece(b, right.c, right) else "") + text.substring(right?.d ?: touched.maxOfOrNull { it.d }?.coerceAtLeast(b) ?: b)
    val old = touched.flatMap { listOf(it.a to it.b, it.c to it.d) }
    val inner = StringBuilder()
    for (i in a until b) if (old.none { i >= it.first && i < it.second }) inner.append(text[i])
    val start = head.length + if (color != null) 2 else 0
    val out = head + (if (color != null) "==$inner" + closing(color) else inner.toString()) + tail
    return if (e.start == e.end) Edit(out, start + inner.length) else Edit(out, start, start + inner.length)
}

// ---- Tippen

/** Was aus einer Eingabe der Tastatur werden soll. Meist genau [new]. */
fun typed(old: Edit, new: Edit): Edit {
    if (maxOf(old.text.length, new.text.length) > MAX_STYLED) return new
    val out = raw(old, new)
    return if (out.text == old.text) out else mend(old, out)
}

private fun word(c: Char?) = c != null && c.isLetterOrDigit()

/**
 * Markdown verlangt, dass ein Format direkt am Wort beginnt und kursiv nur ganze Wörter erfasst.
 * Passt das nach einer Eingabe nicht mehr, rücken die Zeichen an die richtige Stelle.
 */
private fun mend(old: Edit, new: Edit): Edit {
    val spans = show(old.text, if (old.start == old.end) old.start else -1).spans
    if (spans.isEmpty()) return new
    var p = 0
    val max = minOf(old.text.length, new.text.length)
    while (p < max && old.text[p] == new.text[p]) p++
    var tail = 0
    while (tail < max - p && old.text[old.text.length - 1 - tail] == new.text[new.text.length - 1 - tail]) tail++
    val shift = new.text.length - old.text.length
    fun map(i: Int) = if (i < p) i else if (i >= old.text.length - tail) i + shift else -1
    var text = new.text
    var start = new.start
    var end = new.end
    // Anfang des vorderen Zeichens, Länge, Anfang des hinteren.
    class At(val sp: Span, var a: Int, val n: Int, var c: Int)
    val list = spans.sortedBy { it.d - it.a }.mapNotNull { sp ->
        val a = map(sp.a)
        val c = map(sp.c)
        At(sp, a, sp.b - sp.a, c).takeIf { a >= 0 && c >= 0 && a + it.n <= c && text.startsWith(old.text.substring(sp.a, sp.b), a) && text.startsWith(old.text.substring(sp.c, sp.d), c) }
    }.toMutableList()
    fun moveAll(f: (Int) -> Int) = list.forEach { it.a = f(it.a); it.c = f(it.c) }
    fun drop(from: Int, to: Int) {
        text = text.removeRange(from, to)
        fun f(i: Int) = if (i <= from) i else maxOf(from, i - (to - from))
        start = f(start); end = f(end)
        moveAll(::f)
    }
    for (x in list.toList()) {
        // Leerzeichen am Anfang gehören davor.
        val from = x.a + x.n
        val to = spacesAfter(text, from).coerceAtMost(x.c)
        if (to > from) {
            text = text.substring(0, x.a) + text.substring(from, to) + text.substring(x.a, from) + text.substring(to)
            val a = x.a
            fun f(i: Int) = if (i in a until from) i + to - from else if (i in from until to) i - x.n else i
            fun cursor(i: Int) = if (i in a until from) a else f(i)
            start = cursor(start); end = cursor(end)
            moveAll(::f)
            if (x.a + x.n == x.c && !(start == x.c && end == x.c)) {
                val m = x.a
                drop(m, x.c + x.sp.d - x.sp.c)
                list -= x
                continue
            }
        }
        if (x.n != 1 || text[x.a] != '_') continue
        val next = text.getOrNull(x.c + 1)
        val other = list.firstOrNull { it !== x && it.a == x.c + 1 && it.n == 1 && next == '_' }
        if (other != null) {
            // Zwei kursive Stücke stoßen aneinander und werden eins.
            val a = x.a
            drop(x.c, x.c + 2)
            list -= x
            other.a = a
        } else if (word(next)) {
            val c = x.c
            var stop = c + 1
            while (word(text.getOrNull(stop))) stop++
            text = text.substring(0, c) + text.substring(c + 1, stop) + "_" + text.substring(stop)
            fun cursor(i: Int) = if (i in c + 1..stop) i - 1 else i
            start = cursor(start); end = cursor(end)
            moveAll { if (it == c) stop - 1 else if (it in c + 1 until stop) it - 1 else it }
        }
    }
    return Edit(text, start, maxOf(start, end))
}

private fun raw(old: Edit, new: Edit): Edit {
    if (old.text == new.text) return moved(old, new)
    if (new.start != new.end) return new
    val rest = new.text.length - new.start
    val q = old.text.length - rest
    if (q < 0 || !old.text.regionMatches(q, new.text, new.start, rest)) return new
    var p = 0
    while (p < minOf(q, new.start) && old.text[p] == new.text[p]) p++
    val add = new.text.substring(p, new.start)
    val cursor = if (old.start == old.end) old.start else -1
    val s = show(old.text, cursor)
    return when {
        add.isEmpty() && q == p + 1 && cursor == q -> backspace(old.text, q, s)
        add == "\n" && p == q -> enter(old.text, p, s)
        // Neue Zeilen mitten in Formatiertem: erst löschen, dann Zeile für Zeile einfügen.
        '\n' in add && s.spans.any { p in it.b..it.c || q in it.b..it.c || (p < it.d && q > it.a) } -> {
            var e = if (p < q) typed(Edit(old.text, p, q), Edit(old.text.removeRange(p, q), p)) else old
            add.split('\n').forEachIndexed { i, line ->
                if (i > 0) e = typed(e, Edit(e.text.substring(0, e.start) + "\n" + e.text.substring(e.start), e.start + 1))
                if (line.isNotEmpty()) e = typed(e, Edit(e.text.substring(0, e.start) + line + e.text.substring(e.start), e.start + line.length))
            }
            e
        }
        p == q -> new
        else -> cut(old.text, s, p, q, add)
    }
}

/** Ersetzt [p, q) durch [add] und räumt Zeichen weg, deren Partner fehlt oder zwischen denen nichts mehr steht. */
private fun cut(text: String, s: Shown, p: Int, q: Int, add: String): Edit {
    val gone = BooleanArray(text.length) { it in p until q }
    s.heads.forEach { (a, b) -> if ((a until b).any { gone[it] }) (a until b).forEach { gone[it] = true } }
    s.spans.sortedBy { it.d - it.a }.forEach { sp ->
        val hit = (sp.a until sp.b).any { gone[it] } || (sp.c until sp.d).any { gone[it] }
        val empty = (sp.b until sp.c).all { gone[it] } && !(add.isNotBlank() && p >= sp.b && q <= sp.c)
        if (hit || empty) {
            (sp.a until sp.b).forEach { gone[it] = true }
            (sp.c until sp.d).forEach { gone[it] = true }
        }
    }
    val before = (0 until p).filterNot { gone[it] }.joinToString("") { text[it].toString() }
    val after = (q until text.length).filterNot { gone[it] }.joinToString("") { text[it].toString() }
    return Edit(before + add + after, before.length + add.length)
}

private fun backspace(text: String, q: Int, s: Shown): Edit {
    emptyWidth(text, q).takeIf { it > 0 }?.let {
        val at = q - it
        val plain = text.removeRange(at, q + it)
        return if (at == 0) Edit(plain, 0) else backspace(plain, at, show(plain, at))
    }
    var p = q
    while (true) p = s.hidden.firstOrNull { p > it.first && p <= it.second && it !in s.heads }?.first ?: break
    // Direkt hinter einem Listenpunkt oder am Anfang einer Überschrift: die Zeile wird wieder normal.
    val from = text.lastIndexOf('\n', q - 1) + 1
    if (s.fences.none { from >= it.first && from <= it.second }) {
        val m = MARKER.find(text.substring(from, text.indexOf('\n', q).let { if (it < 0) text.length else it }))!!
        if (m.groupValues[2].isNotEmpty() && p == from + m.value.length) {
            val a = from + m.groupValues[1].length
            return Edit(text.removeRange(a, p), q - (p - a))
        }
    }
    if (p == 0) return Edit(text, q)
    val size = if (p > 1 && text[p - 1].isLowSurrogate()) 2 else 1
    return cut(text, s, p - size, p, "")
}

private fun enter(text: String, p: Int, s: Shown): Edit {
    emptyWidth(text, p).takeIf { it > 0 }?.let {
        val plain = text.removeRange(p - it, p + it)
        return enter(plain, p - it, show(plain, p - it))
    }
    s.heads.firstOrNull { it.second == p }?.let { return Edit(text.substring(0, it.first) + "\n" + text.substring(it.first), p + 1) }
    s.endingAt(p)?.let { sp ->
        val out = leave(text, p, sp)
        return enter(out.text, out.start, show(out.text))
    }
    var at = p
    s.spans.filter { p in it.b..it.c && s.gone(it.b, p) }.minByOrNull { it.a }?.let { at = it.a }
    val open = s.spans.filter { at >= it.b && at <= it.c }.sortedBy { it.a }
    open.firstOrNull { Look.LINK in it.looks }?.let { return Edit(text.substring(0, it.d) + "\n" + text.substring(it.d), it.d + 1) }
    if (open.isEmpty()) return Edit(text.substring(0, at) + "\n" + text.substring(at), at + 1)
    val left = spacesBefore(text, at)
    val right = spacesAfter(text, at)
    val close = open.reversed().joinToString("") { text.substring(it.c, it.d) }
    val head = text.substring(0, left) + close + text.substring(left, at) + "\n"
    return Edit(head + text.substring(at, right) + open.joinToString("") { text.substring(it.a, it.b) } + text.substring(right), head.length)
}

/** Nur der Cursor oder die Auswahl hat sich bewegt. */
private fun moved(old: Edit, new: Edit): Edit {
    if (old == new) return new
    var e = new
    if (old.start == old.end) {
        var c = old.start
        val n = emptyWidth(old.text, c)
        if (n > 0) {
            val at = c
            fun to(i: Int) = if (i <= at - n) i else if (i >= at + n) i - 2 * n else at - n
            e = Edit(old.text.removeRange(at - n, at + n), to(new.start), to(new.end))
            c -= n
        }
        if (c > 0 && e.text[c - 1].isWhitespace()) show(e.text, c).endingAt(c)?.let { sp ->
            val out = leave(e.text, c, sp)
            val spaces = c - maxOf(spacesBefore(e.text, c), sp.b)
            fun to(i: Int) = if (i <= c - spaces || i >= sp.d) i else if (i < c) i + sp.d - c else sp.d
            e = Edit(out.text, to(e.start), to(e.end))
        }
    }
    return if (e.start == e.end) snap(e.text, e.start, old.start) else balance(e)
}

/** Kein Cursor zwischen versteckten Zeichen. Mit den Pfeiltasten geht es über sie hinweg. */
private fun snap(text: String, at: Int, from: Int): Edit {
    val s = show(text, at)
    val left = at < from
    s.heads.firstOrNull { at >= it.first && at < it.second }?.let { return Edit(text, if (left && from == it.second && it.first > 0) it.first - 1 else it.second) }
    if (emptyWidth(text, at) > 0) return Edit(text, at)
    var x = at
    val range = s.hidden.firstOrNull { x > it.first && x < it.second } ?: return Edit(text, at)
    if (left) {
        x = range.first
        while (true) x = s.hidden.firstOrNull { x > it.first && x <= it.second && it !in s.heads }?.first ?: break
        if (from == range.second && x > 0) x -= if (x > 1 && text[x - 1].isLowSurrogate()) 2 else 1
    } else {
        x = range.second
        while (true) x = s.hidden.firstOrNull { x >= it.first && x < it.second }?.second ?: break
        if (from == range.first && x < text.length) x += if (text[x].isHighSurrogate()) 2 else 1
    }
    return Edit(text, x.coerceIn(0, text.length))
}

/** Eine Auswahl enthält von einem Paar immer beide Zeichen oder keines. */
private fun balance(e: Edit): Edit {
    val s = show(e.text)
    var a = e.start
    var b = e.end
    repeat(8) {
        val was = a to b
        for (sp in s.spans) {
            if (a > sp.a && a < sp.b) a = sp.b
            if (b > sp.c && b < sp.d) b = sp.c
            val open = a <= sp.a && b >= sp.b
            val close = a <= sp.c && b >= sp.d
            if (open && !close && b <= sp.c) { if (s.gone(b, sp.c)) b = sp.d else if (s.gone(a, sp.a)) a = sp.b }
            if (close && !open && a >= sp.b) { if (s.gone(sp.b, a)) a = sp.a else if (s.gone(sp.d, b)) b = sp.c }
        }
        if (was == a to b) return Edit(e.text, a, maxOf(a, b))
    }
    return Edit(e.text, a, maxOf(a, b))
}
