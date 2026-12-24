package com.xaytag.app.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** Merkt sich Zeichensatz und Zeilenenden, damit Speichern nur den geänderten Text betrifft. */
data class TextContent(
    val text: String,
    val charset: Charset,
    val bom: ByteArray,
    val crlf: Boolean,
    val truncated: Boolean,
) {
    fun encode(newText: String): ByteArray {
        val body = if (crlf) newText.replace("\n", "\r\n") else newText
        val encoder = charset.newEncoder()
        val real = if (encoder.canEncode(body)) charset else Charsets.UTF_8
        return bom + body.toByteArray(real)
    }
}

const val MAX_TEXT = 1_000_000

/** null: keine Textdatei. */
fun readText(input: InputStream): TextContent? {
    val raw = ByteArray(MAX_TEXT + 1)
    var length = 0
    while (length < raw.size) {
        val n = input.read(raw, length, raw.size - length)
        if (n < 0) break
        length += n
    }
    val truncated = length > MAX_TEXT
    val bytes = raw.copyOf(minOf(length, MAX_TEXT))
    fun has(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
    val (charset, skip) = when {
        has(0xEF, 0xBB, 0xBF) -> Charsets.UTF_8 to 3
        has(0xFF, 0xFE) -> Charsets.UTF_16LE to 2
        has(0xFE, 0xFF) -> Charsets.UTF_16BE to 2
        bytes.any { it == 0.toByte() } -> return null
        isUtf8(bytes, truncated) -> Charsets.UTF_8 to 0
        else -> Charset.forName("windows-1252") to 0
    }
    var text = String(bytes, skip, bytes.size - skip, charset)
    if (truncated) text = text.trimEnd('\uFFFD')
    // Gemischte Zeilenenden nicht vereinheitlichen, sonst ändert Speichern die ganze Datei.
    val lines = text.count { it == '\n' }
    val crlf = lines > 0 && Regex("\r\n").findAll(text).count() == lines
    if (crlf) text = text.replace("\r\n", "\n")
    return TextContent(text, charset, bytes.copyOf(skip), crlf, truncated)
}

private fun isUtf8(bytes: ByteArray, truncated: Boolean): Boolean {
    // Beim Abschneiden kann das letzte Zeichen unvollständig sein.
    for (cut in 0..(if (truncated) 3 else 0)) {
        try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, bytes.size - cut))
            return true
        } catch (_: CharacterCodingException) {
        }
    }
    return false
}
