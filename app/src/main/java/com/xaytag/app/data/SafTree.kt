package com.xaytag.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.xaytag.app.core.FileTree
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Der vom Nutzer gewählte Ordner. Android gibt nur genau diesen frei. */
class SafTree(context: Context, private val tree: Uri) : FileTree {
    private data class Doc(val id: String, val name: String, val dir: Boolean, val modified: Long)

    private val resolver = context.contentResolver
    private val cache = HashMap<String, MutableList<Doc>>()
    private val root = DocumentsContract.getTreeDocumentId(tree)

    private fun children(id: String): MutableList<Doc> = cache.getOrPut(id) {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED)
        val cursor = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)
            ?: throw IOException("The backup folder can't be read")
        cursor.use { c ->
            generateSequence { if (c.moveToNext()) c else null }
                .map { Doc(it.getString(0), it.getString(1).orEmpty(), it.getString(2) == Document.MIME_TYPE_DIR, it.getLong(3)) }.toMutableList()
        }
    }

    private fun find(path: List<String>): Doc? {
        var at = Doc(root, "", true, 0)
        for (name in path) {
            if (!at.dir) return null
            val list = children(at.id)
            at = list.firstOrNull { it.name == name } ?: list.firstOrNull { it.name.equals(name, true) } ?: return null
        }
        return at
    }

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun create(parent: String, mime: String, name: String): Doc {
        val made = DocumentsContract.createDocument(resolver, uri(parent), mime, name) ?: throw IOException("Could not create $name")
        val doc = Doc(DocumentsContract.getDocumentId(made), name, mime == Document.MIME_TYPE_DIR, 0)
        children(parent).let { l -> if (l.none { it.id == doc.id }) l += doc }
        return doc
    }

    override fun list(dir: List<String>): List<FileTree.Entry> {
        val doc = find(dir)?.takeIf { it.dir } ?: return emptyList()
        return children(doc.id).map { FileTree.Entry(it.name, it.dir, it.modified) }
    }

    override fun read(path: List<String>): ByteArray {
        val doc = find(path) ?: throw IOException("${path.last()} is missing")
        return resolver.openInputStream(uri(doc.id))?.use { it.readBytes() } ?: throw IOException("${path.last()} can't be read")
    }

    override fun write(path: List<String>, data: ByteArray) = store(path) { it.write(data) }

    override fun put(path: List<String>, source: File) = store(path) { out -> source.inputStream().use { it.copyTo(out, 1 shl 16) } }

    override fun get(path: List<String>, target: File) {
        val doc = find(path) ?: throw IOException("${path.last()} is missing")
        (resolver.openInputStream(uri(doc.id)) ?: throw IOException("${path.last()} can't be read")).use { input -> target.outputStream().use { input.copyTo(it, 1 shl 16) } }
    }

    private fun store(path: List<String>, write: (OutputStream) -> Unit) {
        var parent = root
        path.dropLast(1).forEachIndexed { i, name ->
            val dir = find(path.subList(0, i + 1))
            if (dir != null && !dir.dir) throw IOException("$name is a file, not a folder")
            parent = dir?.id ?: create(parent, Document.MIME_TYPE_DIR, name).id
        }
        // Dieser Typ sorgt dafür, dass Android den Namen genau so übernimmt.
        val doc = find(path) ?: create(parent, "application/octet-stream", path.last())
        (resolver.openOutputStream(uri(doc.id), "wt") ?: throw IOException("Could not write ${path.last()}")).use(write)
    }

    override fun delete(path: List<String>) {
        val doc = find(path) ?: return
        if (!DocumentsContract.deleteDocument(resolver, uri(doc.id))) throw IOException("Could not delete ${path.last()}")
        find(path.dropLast(1))?.let { children(it.id).removeAll { d -> d.id == doc.id } }
    }
}
