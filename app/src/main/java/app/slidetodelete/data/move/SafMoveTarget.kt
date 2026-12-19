package app.slidetodelete.data.move

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * [MoveTarget] over a persisted document tree on an SD card or USB drive (the platform's external-storage provider).
 * Creates folders and files with `DocumentsContract`; that provider never replaces an existing file on create or
 * rename (it picks a unique name), which the copier relies on as a second safeguard.
 *
 * [volumeDirectory] (the mounted volume, e.g. `/storage/1A2B-3C4D`) gives the free space; [canUsePaths] (all-files
 * access in the `full` flavor) additionally allows setting the last-modified date through the path, which SAF has no
 * call for.
 */
class SafMoveTarget(
    private val resolver: ContentResolver,
    private val tree: Uri,
    private val available: () -> Boolean,
    private val volumeDirectory: () -> File?,
    private val canUsePaths: () -> Boolean,
) : MoveTarget {

    private val folderCache = HashMap<List<String>, String>()

    override fun isAvailable(): Boolean = available() && try {
        resolver.query(rootUri(), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } == true
    } catch (_: Exception) {
        false
    }

    override fun freeBytes(): Long? = try {
        volumeDirectory()?.takeIf { it.exists() }?.let { android.os.StatFs(it.path).availableBytes }
    } catch (_: Exception) {
        null
    }

    override fun folder(segments: List<String>): String {
        folderCache[segments]?.let { if (exists(it)) return it }
        var current = rootUri().toString()
        for (segment in segments) {
            val child = children(current).firstOrNull { it.isFolder && it.name.equals(segment, ignoreCase = true) }
            current = child?.handle ?: try {
                DocumentsContract.createDocument(resolver, current.toUri(), Document.MIME_TYPE_DIR, segment)?.toString()
            } catch (e: FileNotFoundException) {
                throw IOException(e)
            } ?: throw IOException("cannot create folder $segment")
        }
        folderCache[segments] = current
        return current
    }

    override fun children(folder: String): List<TargetEntry> {
        val id = DocumentsContract.getDocumentId(folder.toUri())
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val cursor = try {
            resolver.query(uri, PROJECTION, null, null, null)
        } catch (e: IllegalArgumentException) {
            throw IOException(e)
        } ?: throw IOException("no listing")
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val docId = c.getString(0) ?: continue
                    add(
                        TargetEntry(
                            handle = DocumentsContract.buildDocumentUriUsingTree(tree, docId).toString(),
                            name = c.getString(1).orEmpty(),
                            sizeBytes = if (c.isNull(3)) null else c.getLong(3),
                            isFolder = c.getString(2) == Document.MIME_TYPE_DIR,
                        ),
                    )
                }
            }
        }
    }

    override fun create(folder: String, name: String, mimeType: String): TargetEntry {
        val uri = try {
            DocumentsContract.createDocument(resolver, folder.toUri(), mimeType, name)
        } catch (e: FileNotFoundException) {
            throw IOException(e)
        } catch (e: IllegalStateException) {
            throw IOException(e)
        } ?: throw IOException("cannot create $name")
        return TargetEntry(uri.toString(), displayName(uri) ?: name, 0L)
    }

    override fun openWrite(handle: String): OutputStream {
        val pfd = resolver.openFileDescriptor(handle.toUri(), "w") ?: throw IOException("cannot open for writing")
        return SyncingOutputStream(pfd)
    }

    override fun openRead(handle: String): InputStream =
        resolver.openInputStream(handle.toUri()) ?: throw IOException("cannot open for reading")

    override fun size(handle: String): Long? = try {
        resolver.query(handle.toUri(), arrayOf(Document.COLUMN_SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    } catch (_: Exception) {
        null
    }

    override fun rename(handle: String, name: String): TargetEntry {
        val renamed = try {
            DocumentsContract.renameDocument(resolver, handle.toUri(), name)
        } catch (e: FileNotFoundException) {
            throw IOException(e)
        } catch (e: IllegalStateException) {
            throw IOException(e)
        } ?: handle.toUri() // Same document id: the provider kept the URI.
        return TargetEntry(renamed.toString(), displayName(renamed) ?: name, size(renamed.toString()))
    }

    override fun delete(handle: String): Boolean = try {
        DocumentsContract.deleteDocument(resolver, handle.toUri())
    } catch (_: FileNotFoundException) {
        true // Already gone.
    }

    /** SAF cannot set dates; with all-files access the file is reachable by path on the mounted volume. */
    override fun setModified(handle: String, millis: Long): Boolean {
        if (!canUsePaths()) return false
        val dir = volumeDirectory() ?: return false
        val docId = DocumentsContract.getDocumentId(handle.toUri())
        val relative = docId.substringAfter(':', "").trim('/')
        if (relative.isEmpty() || relative.split('/').any { it == ".." }) return false
        return File(dir, relative).setLastModified(millis)
    }

    private fun rootUri(): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private fun exists(handle: String): Boolean = try {
        resolver.query(handle.toUri(), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } == true
    } catch (_: Exception) {
        false
    }

    private fun displayName(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    /** Flushes to the device before closing, so the re-read verification reads what is really on the card. */
    private class SyncingOutputStream(private val pfd: ParcelFileDescriptor) : OutputStream() {
        private val out = FileOutputStream(pfd.fileDescriptor)
        private var closed = false

        override fun write(b: Int) = out.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun flush() = out.flush()

        override fun close() {
            if (closed) return
            closed = true
            try {
                out.flush()
                out.fd.sync()
            } finally {
                try {
                    out.close()
                } finally {
                    pfd.close()
                }
            }
        }
    }

    private companion object {
        val PROJECTION = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
    }
}
