package com.xaytag.app.core

/** Ein Punkt einer Checkliste. */
data class Check(val text: String, val done: Boolean = false, val indent: String = "")

private val LINE = Regex("^(\\s*)[-*+] \\[([ xX])] ?(.*)$")

/** Punkte, wenn der Text nur aus Kästchen besteht. Sonst null, dann ist es eine gewöhnliche Notiz. */
fun parseChecks(body: String): List<Check>? {
    val lines = body.split('\n').filter { it.isNotBlank() }
    if (lines.isEmpty()) return null
    return lines.map { l -> LINE.matchEntire(l)?.let { Check(it.groupValues[3], it.groupValues[2] != " ", it.groupValues[1]) } ?: return null }
}

/** Verschiedene Namen für die Einkaufsliste, denn gesprochen wird mal so, mal so. */
private val SHOPPING = setOf("einkaufsliste", "einkauf", "einkaufen", "lista de compras", "lista de la compra", "lista del super", "lista de super", "compras", "shopping list", "grocery list", "shopping", "groceries")
fun sameList(a: String, b: String): Boolean { val x = a.trim().lowercase(); val y = b.trim().lowercase(); return x == y || x in SHOPPING && y in SHOPPING }

fun List<Check>.toBody(): String = joinToString("\n") { "${it.indent}- [${if (it.done) "x" else " "}] ${it.text}" }
