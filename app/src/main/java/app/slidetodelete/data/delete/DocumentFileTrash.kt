package app.slidetodelete.data.delete

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import app.slidetodelete.data.analysis.ContentHasher
import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.FileTrashEntity
import app.slidetodelete.data.db.TrashRecordState
import app.slidetodelete.data.files.APP_TRASH_DIR_NAME
import app.slidetodelete.data.files.RestoreNaming
import app.slidetodelete.data.stats.FreedSource
import java.io.FileNotFoundException
import java.io.IOException

/**
 * App-managed trash for documents in folders granted through the system picker (Tier 2). Each trashed file goes
 * into its own sub-folder (named after its record id) of a hidden trash folder at the root of the same granted
 * tree, so it never leaves the tree and the record can always find it.
 *
 * Moving uses `DocumentsContract.moveDocument` when the provider supports it; otherwise the file is copied,
 * the copy is re-read and verified (size and SHA-256), and only then is the original deleted. If anything fails
 * the original stays and the partial copy is removed. Same invariant as [LocalFileTrash]: the original or a
 * complete trashed copy always exists.
 *
 * Restricted to documents inside the tree they were found in; documents providers expose no symlinks.
 */
class DocumentFileTrash(
    private val resolver: ContentResolver,
    private val store: TrashRecordStore,
    private val clock: () -> Long,
) {
    /**
     * Moves the document [documentUri] (child of [parentUri], inside [treeUri]) into the tree's trash if it still
     * has [expectedSize] and [expectedModifiedMillis].
     */
    suspend fun moveToTrash(
        treeUri: String,
        documentUri: String,
        parentUri: String,
        expectedSize: Long,
        expectedModifiedMillis: Long,
        countedAs: FreedSource = FreedSource.FILES,
    ): TrashOutcome {
        val tree = treeUri.toUri()
        val doc = documentUri.toUri()
        val parent = parentUri.toUri()
        if (!belongsToTree(tree, doc) || !belongsToTree(tree, parent)) return TrashOutcome.Failed(TrashFailure.NOT_ALLOWED)
        val info = stat(doc) ?: return TrashOutcome.Failed(TrashFailure.CHANGED)
        if (info.mime == Document.MIME_TYPE_DIR) return TrashOutcome.Failed(TrashFailure.NOT_ALLOWED)
        if (info.size != expectedSize || (expectedModifiedMillis > 0 && info.modified != expectedModifiedMillis)) {
            return TrashOutcome.Failed(TrashFailure.CHANGED)
        }
        if (isInTrash(tree, doc)) return TrashOutcome.Failed(TrashFailure.NOT_ALLOWED)

        val pending = FileTrashEntity(
            backend = FileBackend.DOCUMENT,
            state = TrashRecordState.PENDING,
            treeUri = treeUri,
            originalParent = parentUri,
            originalName = info.name,
            trashedLocation = "",
            sizeBytes = info.size,
            trashedAtMillis = clock(),
            source = countedAs,
        )
        val id = store.insert(pending)
        val holder = try {
            val trashRoot = trashFolder(tree, create = true) ?: throw IOException("no trash folder")
            DocumentsContract.createDocument(resolver, trashRoot, Document.MIME_TYPE_DIR, id.toString())
                ?: throw IOException("cannot create holder")
        } catch (_: Exception) {
            store.delete(id)
            return TrashOutcome.Failed(TrashFailure.MOVE_FAILED)
        }
        val withHolder = pending.copy(id = id, trashedLocation = holder.toString())
        store.update(withHolder)

        val moved = transfer(doc, parent, holder, info, targetName = info.name)
        return if (moved != null) {
            val record = withHolder.copy(state = TrashRecordState.TRASHED)
            store.update(record)
            TrashOutcome.Done(record)
        } else if (stat(doc) != null) {
            // The original is still in place, so whatever is in the holder is an extra (partial) copy.
            deleteQuietly(holder)
            store.delete(id)
            TrashOutcome.Failed(TrashFailure.MOVE_FAILED)
        } else {
            // The original is gone and its copy could not be confirmed: keep the holder and the PENDING record
            // so reconcile can recover the file; never delete it here.
            TrashOutcome.Failed(TrashFailure.MOVE_FAILED)
        }
    }

    /** Moves the trashed document back to its folder, under a new name if the original name is taken. */
    suspend fun restore(record: FileTrashEntity): RestoreOutcome {
        if (record.backend != FileBackend.DOCUMENT || record.state != TrashRecordState.TRASHED) {
            return RestoreOutcome.Failed(TrashFailure.NOT_ALLOWED)
        }
        val tree = record.treeUri?.toUri() ?: return RestoreOutcome.Failed(TrashFailure.NOT_ALLOWED)
        val holder = record.trashedLocation.toUri()
        val parent = record.originalParent.toUri()
        if (!belongsToTree(tree, holder) || !belongsToTree(tree, parent)) return RestoreOutcome.Failed(TrashFailure.NOT_ALLOWED)
        val trashed = try {
            children(tree, holder).firstOrNull { it.mime != Document.MIME_TYPE_DIR }
        } catch (_: Exception) {
            null
        } ?: return RestoreOutcome.Failed(TrashFailure.MISSING)
        if (stat(parent)?.mime != Document.MIME_TYPE_DIR) return RestoreOutcome.Failed(TrashFailure.MOVE_FAILED)
        val taken = try {
            children(tree, parent).mapTo(HashSet()) { it.name.lowercase() }
        } catch (_: Exception) {
            return RestoreOutcome.Failed(TrashFailure.MOVE_FAILED)
        }
        val name = RestoreNaming.available(record.originalName) { it.lowercase() in taken }
        var source = trashed.uri
        if (name != trashed.name) {
            // Rename inside the trash first so the move cannot collide with (or be auto-renamed against) the
            // existing file at the original location.
            source = try {
                DocumentsContract.renameDocument(resolver, source, name)
            } catch (_: Exception) {
                null
            } ?: return RestoreOutcome.Failed(TrashFailure.MOVE_FAILED)
        }
        val info = stat(source) ?: return RestoreOutcome.Failed(TrashFailure.MISSING)
        val restored = transfer(source, holder, parent, info, targetName = name) ?: return RestoreOutcome.Failed(TrashFailure.MOVE_FAILED)
        deleteQuietly(holder)
        store.delete(record.id)
        return RestoreOutcome.Restored(restored.toString(), renamed = name != record.originalName)
    }

    /** Deletes the trashed document (its holder folder) for good, then the record. */
    suspend fun purge(record: FileTrashEntity): Boolean {
        if (record.backend != FileBackend.DOCUMENT) return false
        val tree = record.treeUri?.toUri() ?: return false
        if (record.trashedLocation.isEmpty()) {
            store.delete(record.id)
            return true
        }
        val holder = record.trashedLocation.toUri()
        if (!belongsToTree(tree, holder) || !isInTrash(tree, holder)) return false
        return try {
            if (stat(holder) != null) DocumentsContract.deleteDocument(resolver, holder)
            store.delete(record.id)
            true
        } catch (_: FileNotFoundException) {
            store.delete(record.id)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Deletes the document without the trash ("Skip trash"), if it is unchanged. */
    fun deletePermanently(treeUri: String, documentUri: String, expectedSize: Long, expectedModifiedMillis: Long): TrashFailure? {
        val tree = treeUri.toUri()
        val doc = documentUri.toUri()
        if (!belongsToTree(tree, doc) || isInTrash(tree, doc)) return TrashFailure.NOT_ALLOWED
        val info = stat(doc) ?: return TrashFailure.CHANGED
        if (info.mime == Document.MIME_TYPE_DIR) return TrashFailure.NOT_ALLOWED
        if (info.size != expectedSize || (expectedModifiedMillis > 0 && info.modified != expectedModifiedMillis)) return TrashFailure.CHANGED
        return try {
            if (DocumentsContract.deleteDocument(resolver, doc)) null else TrashFailure.MOVE_FAILED
        } catch (_: Exception) {
            TrashFailure.MOVE_FAILED
        }
    }

    /**
     * Settles records a crash left PENDING. If the original is still in its folder it wins and the holder is
     * removed; otherwise a complete copy in the holder is kept.
     */
    suspend fun reconcile(startedBefore: Long = Long.MAX_VALUE) {
        for (record in store.all()) {
            if (record.backend != FileBackend.DOCUMENT || record.state != TrashRecordState.PENDING) continue
            if (record.trashedAtMillis >= startedBefore) continue
            val tree = record.treeUri?.toUri() ?: continue
            try {
                val parent = record.originalParent.toUri()
                // Same name alone is not enough: the user may have saved a new file under that name since.
                val originalIntact = children(tree, parent).any { it.name == record.originalName && it.size == record.sizeBytes }
                val holder = record.trashedLocation.takeIf { it.isNotEmpty() }?.toUri()
                val copy = holder?.let { h -> children(tree, h).firstOrNull { it.mime != Document.MIME_TYPE_DIR } }
                when {
                    // A complete copy is always kept; at worst it duplicates the original.
                    copy != null && copy.size == record.sizeBytes -> store.update(record.copy(state = TrashRecordState.TRASHED))
                    originalIntact -> {
                        holder?.let { deleteQuietly(it) }
                        store.delete(record.id)
                    }
                    copy != null -> Unit // Incomplete copy and no intact original: keep everything, delete nothing.
                    else -> {
                        holder?.let { deleteQuietly(it) }
                        store.delete(record.id)
                    }
                }
            } catch (_: Exception) {
                // Grant revoked or provider unavailable: try again on the next start.
            }
        }
    }

    // --- Internals ---------------------------------------------------------------------------------

    /**
     * Moves [source] (in [sourceParent]) into [targetParent] as [targetName]. Returns the new URI, or null with
     * [source] intact and no copy left behind.
     */
    private fun transfer(source: Uri, sourceParent: Uri, targetParent: Uri, info: DocInfo, targetName: String): Uri? {
        if (info.flags and Document.FLAG_SUPPORTS_MOVE != 0) {
            val moved = try {
                DocumentsContract.moveDocument(resolver, source, sourceParent, targetParent)
            } catch (_: Exception) {
                null
            }
            if (moved != null) return moved
            // moveDocument returns null (or throws) on failure, but the provider may have moved the file before
            // failing. If the source is gone, find it at the target; if it cannot be found, fail without letting
            // callers delete anything (the caller checks the source before cleaning up).
            if (stat(source) == null) {
                val tree = DocumentsContract.buildTreeDocumentUri(targetParent.authority, DocumentsContract.getTreeDocumentId(targetParent))
                return try {
                    children(tree, targetParent).firstOrNull { it.name == targetName && it.size == info.size }?.uri
                } catch (_: Exception) {
                    null
                }
            }
        }
        if (info.flags and Document.FLAG_SUPPORTS_DELETE == 0) return null
        val copy = try {
            DocumentsContract.createDocument(resolver, targetParent, info.mime ?: "application/octet-stream", targetName)
        } catch (_: Exception) {
            null
        } ?: return null
        val verified = try {
            resolver.openInputStream(source).use { input ->
                resolver.openOutputStream(copy, "w").use { output ->
                    if (input == null || output == null) throw IOException("cannot open streams")
                    input.copyTo(output, BUFFER)
                }
            }
            val sourceHash = resolver.openInputStream(source)?.use { ContentHasher.fullHash(it) }
            val copyHash = resolver.openInputStream(copy)?.use { ContentHasher.fullHash(it) }
            sourceHash != null && sourceHash == copyHash && stat(copy)?.size == info.size
        } catch (_: Exception) {
            false
        }
        if (!verified) {
            deleteQuietly(copy)
            return null
        }
        val deleted = try {
            DocumentsContract.deleteDocument(resolver, source)
        } catch (_: Exception) {
            false
        }
        // A provider may report failure after deleting; only drop the copy while the source really still exists.
        if (!deleted && stat(source) != null) {
            deleteQuietly(copy)
            return null
        }
        return copy
    }

    private fun trashFolder(tree: Uri, create: Boolean): Uri? {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        children(tree, root).firstOrNull { it.name == APP_TRASH_DIR_NAME && it.mime == Document.MIME_TYPE_DIR }?.let { return it.uri }
        if (!create) return null
        return DocumentsContract.createDocument(resolver, root, Document.MIME_TYPE_DIR, APP_TRASH_DIR_NAME)
    }

    private fun isInTrash(tree: Uri, doc: Uri): Boolean {
        val trash = try {
            trashFolder(tree, create = false)
        } catch (_: Exception) {
            null
        } ?: return false
        val trashId = DocumentsContract.getDocumentId(trash)
        val docId = DocumentsContract.getDocumentId(doc)
        return try {
            DocumentsContract.isChildDocument(resolver, trash, doc) || docId == trashId
        } catch (_: Exception) {
            // Providers without isChildDocument: external storage ids are paths, so compare prefixes.
            docId == trashId || docId.startsWith("$trashId/")
        }
    }

    private fun belongsToTree(tree: Uri, doc: Uri): Boolean = try {
        doc.authority == tree.authority && DocumentsContract.isTreeUri(doc) &&
            DocumentsContract.getTreeDocumentId(doc) == DocumentsContract.getTreeDocumentId(tree)
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun deleteQuietly(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Exception) {
            // Best effort: a leftover holder or partial copy is harmless and is cleaned up by purge.
        }
    }

    private data class DocInfo(val uri: Uri, val name: String, val mime: String?, val size: Long, val modified: Long, val flags: Int)

    private fun stat(uri: Uri): DocInfo? = try {
        resolver.query(uri, PROJECTION, null, null, null)?.use { c -> if (c.moveToFirst()) c.toInfo(uri) else null }
    } catch (_: Exception) {
        null
    }

    private fun children(tree: Uri, parent: Uri): List<DocInfo> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        return resolver.query(childrenUri, PROJECTION, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getString(c.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID))
                    add(c.toInfo(DocumentsContract.buildDocumentUriUsingTree(tree, id)))
                }
            }
        } ?: emptyList()
    }

    private fun Cursor.toInfo(uri: Uri): DocInfo {
        val size = getColumnIndexOrThrow(Document.COLUMN_SIZE)
        val modified = getColumnIndexOrThrow(Document.COLUMN_LAST_MODIFIED)
        return DocInfo(
            uri = uri,
            name = getString(getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)).orEmpty(),
            mime = getString(getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)),
            size = if (isNull(size)) 0L else getLong(size),
            modified = if (isNull(modified)) 0L else getLong(modified),
            flags = getInt(getColumnIndexOrThrow(Document.COLUMN_FLAGS)),
        )
    }

    private companion object {
        const val BUFFER = 128 * 1024
        val PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
        )
    }
}
