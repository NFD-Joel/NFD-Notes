package com.xaytag.app.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Wiederholung als Text, so wie sie auch in der Sicherung steht: "", "daily", "weekdays", "weekly", "monthly-31", "yearly-29".
 * Die Zahl ist der gewünschte Tag. Sonst würde aus dem 31. nach einem Februar für immer der 28.
 */
val REPEATS = listOf("" to "Does not repeat", "daily" to "Every day", "weekdays" to "Monday to Friday", "weekly" to "Every week", "monthly" to "Every month", "yearly" to "Every year")

fun repeatFor(kind: String, time: Long, zone: ZoneId): String =
    if (kind == "monthly" || kind == "yearly") "$kind-${Instant.ofEpochMilli(time).atZone(zone).dayOfMonth}" else kind

fun repeatKind(repeat: String): String = repeat.substringBefore('-').takeIf { k -> REPEATS.any { it.first == k } } ?: ""

/** Nur bekannte Werte aus einer Datei übernehmen. */
fun cleanRepeat(text: String): String = text.takeIf { Regex("daily|weekdays|weekly|(monthly|yearly)-\\d\\d?").matches(it) } ?: ""

/** Nächster Termin nach [after]. null: wiederholt sich nicht. Die Uhrzeit bleibt auch bei Zeitumstellung gleich. */
fun nextTime(time: Long, repeat: String, after: Long, zone: ZoneId): Long? {
    val kind = repeatKind(repeat)
    if (kind.isEmpty()) return null
    val first = Instant.ofEpochMilli(time).atZone(zone)
    val day = repeat.substringAfter('-', "").toIntOrNull()?.coerceIn(1, 31) ?: first.dayOfMonth
    fun at(month: YearMonth): ZonedDateTime = month.atDay(minOf(day, month.lengthOfMonth())).atTime(first.toLocalTime()).atZone(zone)
    var n = 1L
    while (n < 40_000) {
        val t = when (kind) {
            "daily", "weekdays" -> first.plusDays(n)
            "weekly" -> first.plusWeeks(n)
            "monthly" -> at(YearMonth.from(first).plusMonths(n))
            else -> at(YearMonth.from(first).plusYears(n))
        }
        val free = kind == "weekdays" && (t.dayOfWeek == DayOfWeek.SATURDAY || t.dayOfWeek == DayOfWeek.SUNDAY)
        if (!free && t.toInstant().toEpochMilli() > after) return t.toInstant().toEpochMilli()
        n++
    }
    return null
}
