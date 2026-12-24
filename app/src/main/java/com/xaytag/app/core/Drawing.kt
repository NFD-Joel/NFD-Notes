package com.xaytag.app.core

import java.util.Locale
import kotlin.math.hypot

/** Ein Strich: x und y abwechselnd, gemessen auf einem Blatt von 1000 Einheiten Breite. */
data class Stroke(val points: List<Float>, val color: Int, val width: Float)

/** Zeichnung als normale SVG-Datei. Jedes Programm kann sie anzeigen, und hier lässt sie sich weiter bearbeiten. */
data class Drawing(val height: Float, val strokes: List<Stroke>) {
    fun toSvg(): String = buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1000 ${n(height)}\" data-app=\"nfd-notes\">\n")
        append("<rect width=\"1000\" height=\"${n(height)}\" fill=\"#ffffff\"/>\n")
        strokes.forEach { s ->
            append("<polyline fill=\"none\" stroke-linecap=\"round\" stroke-linejoin=\"round\" stroke=\"#")
            append("%06x".format(s.color and 0xFFFFFF)).append("\" stroke-width=\"").append(n(s.width)).append("\" points=\"")
            val p = if (s.points.size == 2) s.points + s.points else s.points
            for (i in p.indices step 2) append(if (i > 0) " " else "").append(n(p[i])).append(',').append(n(p[i + 1]))
            append("\"/>\n")
        }
        append("</svg>\n")
    }

    companion object {
        private fun n(v: Float) = String.format(Locale.US, "%.1f", v).removeSuffix(".0")

        /** null: keine Zeichnung aus dieser App. */
        fun fromSvg(text: String): Drawing? {
            if ("data-app=\"nfd-notes\"" !in text) return null
            val height = Regex("viewBox=\"0 0 1000 ([\\d.]+)\"").find(text)?.groupValues?.get(1)?.toFloatOrNull() ?: return null
            val strokes = Regex("<polyline [^>]*stroke=\"#([0-9a-f]{6})\" stroke-width=\"([\\d.]+)\" points=\"([^\"]*)\"").findAll(text).map { m ->
                val points = m.groupValues[3].split(' ', ',').mapNotNull { it.toFloatOrNull() }
                Stroke(points, m.groupValues[1].toInt(16) or (0xFF shl 24), m.groupValues[2].toFloat())
            }.filter { it.points.size >= 2 && it.points.size % 2 == 0 }.toList()
            return Drawing(height, strokes)
        }
    }
}

/** Trifft der Radierer diesen Strich? */
fun Stroke.isHit(x: Float, y: Float, radius: Float): Boolean {
    val reach = radius + width / 2
    if (points.size == 2) return hypot(points[0] - x, points[1] - y) <= reach
    for (i in 0..points.size - 4 step 2) {
        val ax = points[i]; val ay = points[i + 1]
        val dx = points[i + 2] - ax; val dy = points[i + 3] - ay
        val length = dx * dx + dy * dy
        val t = if (length == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / length).coerceIn(0f, 1f)
        if (hypot(ax + t * dx - x, ay + t * dy - y) <= reach) return true
    }
    return false
}
