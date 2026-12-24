package com.xaytag.app.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * Gesperrte Einträge in der Sicherung, eine Datei je Eintrag mit Text und allen Anhängen.
 *
 * MAGIC (8) | Durchläufe (4) | Salz zum Passwort (16) | Salz der Datei (32) | Inhalt
 *   Schlüssel: PBKDF2-HMAC-SHA256 aus dem Passwort, daraus per HKDF ein eigener für jede Datei.
 *   Der Inhalt liegt in Stücken zu 64 KiB mit AES-256-GCM. Zähler und Endezeichen stecken in der Nonce:
 *   Vertauschen, Kürzen oder Ändern fällt beim Lesen auf. Gleiches Verfahren wie der Tresor in NFD Files.
 */
private val MAGIC = "NFDNLCK1".toByteArray()
private const val CHUNK = 64 * 1024
private const val HEAD = 60
const val SEALED_EXT = "nfdlock"
const val LOCKED_FOLDER = "Locked"

class WrongPassword : IOException("Wrong password")

/** Aus dem Passwort berechneter Schlüssel. Das Passwort selbst wird nirgends gespeichert. */
class Secret(val iterations: Int, val salt: ByteArray, val key: ByteArray) {
    /** Unterscheidet Passwörter, ohne etwas über sie zu verraten. */
    val id get() = salt.contentHashCode()

    companion object {
        const val ITERATIONS = 600_000

        fun create(password: String, iterations: Int = ITERATIONS) = of(password, iterations, ByteArray(16).also(SecureRandom()::nextBytes))

        fun of(password: String, iterations: Int, salt: ByteArray): Secret {
            // Gleiche Zeichen können auf Tastaturen verschieden zusammengesetzt sein.
            val spec = PBEKeySpec(Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray(), salt, iterations, 256)
            return try {
                Secret(iterations, salt, SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
            } finally {
                spec.clearPassword()
            }
        }
    }
}

private fun fileKey(key: ByteArray, salt: ByteArray): ByteArray {
    fun mac(k: ByteArray, vararg data: ByteArray) = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(k, "HmacSHA256"))
        data.forEach(::update)
        doFinal()
    }
    return mac(mac(salt, key), "nfd-notes locked".toByteArray(), byteArrayOf(1))
}

private fun cipher(mode: Int, key: ByteArray, index: Int, last: Boolean): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
    init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putInt(index).putInt(if (last) 1 else 0).array()))
}

private class SealOutput(private val out: OutputStream, private val key: ByteArray) : OutputStream() {
    private val buffer = ByteArray(CHUNK)
    private var n = 0
    private var index = 0

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var at = off
        while (at < off + len) {
            // Ein volles Stück geht erst raus, wenn noch etwas folgt. Nur so ist klar, welches das letzte ist.
            if (n == CHUNK) flushChunk(false)
            val part = minOf(CHUNK - n, off + len - at)
            System.arraycopy(b, at, buffer, n, part)
            n += part
            at += part
        }
    }

    private fun flushChunk(last: Boolean) {
        out.write(cipher(Cipher.ENCRYPT_MODE, key, index++, last).doFinal(buffer, 0, n))
        n = 0
    }

    fun finish() = flushChunk(true)
}

private class SealInput(private val input: InputStream, private val key: ByteArray) : InputStream() {
    private var plain = ByteArray(0)
    private var at = 0
    private var index = 0
    private var next = chunk()
    private var done = false

    private fun chunk(): ByteArray {
        val b = ByteArray(CHUNK + 16)
        var n = 0
        while (n < b.size) {
            val r = input.read(b, n, b.size - n)
            if (r < 0) break
            n += r
        }
        return b.copyOf(n)
    }

    private fun load(): Boolean {
        while (at >= plain.size) {
            if (done) return false
            val now = next
            next = if (now.size == CHUNK + 16) chunk() else ByteArray(0)
            done = next.isEmpty()
            plain = try {
                cipher(Cipher.DECRYPT_MODE, key, index, done).doFinal(now)
            } catch (e: Exception) {
                // Stimmt schon der Anfang nicht, ist es praktisch immer das Passwort.
                throw if (index == 0 && e is AEADBadTagException) WrongPassword() else IOException("This locked file is damaged", e)
            }
            index++
            at = 0
        }
        return true
    }

    override fun read(): Int = if (load()) plain[at++].toInt() and 0xFF else -1

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!load()) return -1
        val n = minOf(len, plain.size - at)
        System.arraycopy(plain, at, b, off, n)
        at += n
        return n
    }
}

object Sealed {
    fun write(note: Note, secret: Secret, local: (String) -> File, target: OutputStream) {
        val salt = ByteArray(32).also(SecureRandom()::nextBytes)
        target.write(MAGIC + ByteBuffer.allocate(4).putInt(secret.iterations).array() + secret.salt + salt)
        val seal = SealOutput(target, fileKey(secret.key, salt))
        val out = DataOutputStream(seal)
        val text = toMarkdown(note.copy(files = emptyList()), full = true).toByteArray()
        val files = note.files.filter { local(it.file).isFile }
        out.writeByte(1)
        out.writeInt(text.size)
        out.write(text)
        out.writeInt(files.size)
        for (a in files) {
            val f = local(a.file)
            val size = f.length()
            out.writeUTF(a.file)
            out.writeUTF(a.name)
            out.writeLong(size)
            val copied = f.inputStream().use { it.copyTo(out, CHUNK) }
            if (copied != size) throw IOException("${a.name} changed during the backup")
        }
        out.flush()
        seal.finish()
        target.flush()
    }

    /** Durchläufe und Salz, um aus einem Passwort den passenden Schlüssel zu berechnen. */
    fun head(input: InputStream): Pair<Int, ByteArray> = readHead(input).let { it.first to it.second }

    private fun readHead(input: InputStream): Triple<Int, ByteArray, ByteArray> {
        val b = ByteArray(HEAD)
        try {
            DataInputStream(input).readFully(b)
        } catch (_: EOFException) {
            throw IOException("Not a locked file")
        }
        val rounds = ByteBuffer.wrap(b, 8, 4).int
        if (!b.copyOf(8).contentEquals(MAGIC) || rounds !in 1..20_000_000) throw IOException("Not a locked file")
        return Triple(rounds, b.copyOfRange(12, 28), b.copyOfRange(28, 60))
    }

    /** Legt die Anhänge über [local] ab und liefert die Notiz. Schon vorhandene bleiben, denn ihr Inhalt ändert sich nie. */
    fun read(input: InputStream, secret: Secret, local: (String) -> File): Note {
        val (_, _, salt) = readHead(input)
        val data = DataInputStream(SealInput(input, fileKey(secret.key, salt)))
        if (data.readByte().toInt() != 1) throw IOException("This file comes from a newer version of NFD Notes")
        val size = data.readInt()
        if (size !in 0..50_000_000) throw IOException("This locked file is damaged")
        val text = ByteArray(size).also(data::readFully)
        val parsed = fromMarkdown(String(text, Charsets.UTF_8), "", "", 0)
        if (parsed.id == null) throw IOException("This locked file is damaged")
        val files = (0 until data.readInt()).map {
            val a = Attachment(data.readUTF(), data.readUTF())
            if (a.file.isBlank() || a.file.startsWith(".") || '/' in a.file || '\\' in a.file) throw IOException("This locked file is damaged")
            val target = local(a.file)
            val part = local(a.file + ".part")
            try {
                var left = data.readLong()
                part.outputStream().use { out ->
                    val b = ByteArray(CHUNK)
                    while (left > 0) {
                        val n = data.read(b, 0, minOf(left, b.size.toLong()).toInt())
                        if (n < 0) throw IOException("This locked file is damaged")
                        out.write(b, 0, n)
                        left -= n
                    }
                }
                if (!target.isFile && !part.renameTo(target)) throw IOException("Could not save ${a.name}")
            } finally {
                part.delete()
            }
            a
        }
        if (data.read() >= 0) throw IOException("This locked file is damaged")
        return parsed.note.copy(files = files, locked = true)
    }
}
