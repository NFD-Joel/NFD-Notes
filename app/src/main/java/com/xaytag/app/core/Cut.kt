package com.xaytag.app.core

/** Stück der Originalaufnahme, in Millisekunden. */
data class Part(val from: Int, val to: Int) {
    val length get() = to - from
}

/** Welche Stücke der Aufnahme übrig sind. Das Original bleibt unberührt, bis gespeichert wird. */
data class Cut(val parts: List<Part>) {
    val length get() = parts.sumOf { it.length }

    /** Nur [from] bis [to] behalten, gemessen in der schon geschnittenen Fassung. */
    fun keep(from: Int, to: Int) = Cut(slice(from, to))

    /** [from] bis [to] herausschneiden. */
    fun remove(from: Int, to: Int) = Cut(join(slice(0, from) + slice(to, length)))

    fun toSource(t: Int): Int {
        var left = t
        for (p in parts) {
            if (left < p.length) return p.from + left
            left -= p.length
        }
        return parts.lastOrNull()?.to ?: 0
    }

    private fun slice(from: Int, to: Int): List<Part> {
        val out = ArrayList<Part>()
        var at = 0
        for (p in parts) {
            val a = maxOf(from - at, 0)
            val b = minOf(to - at, p.length)
            if (b > a) out += Part(p.from + a, p.from + b)
            at += p.length
        }
        return out
    }

    private fun join(list: List<Part>) = list.fold(ArrayList<Part>()) { out, p ->
        val last = out.lastOrNull()
        if (last != null && last.to == p.from) out[out.lastIndex] = Part(last.from, p.to) else out += p
        out
    }
}

/** Abstand der Werte in der Wellenform. */
const val WAVE_STEP = 50

/** Höchster Wert je Balken zwischen [from] und [to] der geschnittenen Fassung. [wave]: 0 bis 255 alle [WAVE_STEP] ms. */
fun bars(wave: ByteArray, cut: Cut, from: Int, to: Int, count: Int): FloatArray = FloatArray(maxOf(count, 0)) { i ->
    val a = from + ((to - from).toLong() * i / count).toInt()
    val b = maxOf(from + ((to - from).toLong() * (i + 1) / count).toInt(), a + 1)
    var top = 0
    var t = a
    while (t < b) {
        if (t in 0 until cut.length) top = maxOf(top, (wave.getOrNull(cut.toSource(t) / WAVE_STEP)?.toInt() ?: 0) and 0xFF)
        t += WAVE_STEP
    }
    top / 255f
}
