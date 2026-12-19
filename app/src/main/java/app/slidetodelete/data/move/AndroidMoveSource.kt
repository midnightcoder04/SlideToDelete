package app.slidetodelete.data.move

import android.content.ContentResolver
import android.os.Bundle
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import androidx.core.net.toUri
import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.db.MoveKind
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Reads phone copies for the move: media through MediaStore (original, unredacted bytes via
 * `MediaStore.setRequireOriginal` when [originalAccess] says ACCESS_MEDIA_LOCATION is held, so photos keep their
 * location data), local files by path (all-files access) and granted documents through their URI. Read-only.
 */
class AndroidMoveSource(
    private val resolver: ContentResolver,
    private val originalAccess: () -> Boolean,
) : MoveSource {

    override fun stat(item: MoveItemEntity): SourceStat? = when (item.kind) {
        MoveKind.MEDIA -> {
            val args = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
            }
            resolver.query(item.sourceLocation.toUri(), arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED), args, null)
                ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) SourceStat(c.getLong(0), if (c.isNull(1)) 0L else c.getLong(1) * 1000) else null }
        }
        MoveKind.FILE -> when (item.backend) {
            FileBackend.LOCAL -> File(item.sourceLocation).takeIf { it.isFile }?.let { SourceStat(it.length(), it.lastModified()) }
            FileBackend.DOCUMENT -> try {
                resolver.query(item.sourceLocation.toUri(), arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)
                    ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) SourceStat(c.getLong(0), if (c.isNull(1)) 0L else c.getLong(1)) else null }
            } catch (_: IllegalArgumentException) {
                null
            }
            null -> null
        }
    }

    override fun open(item: MoveItemEntity): InputStream = when (item.kind) {
        MoveKind.MEDIA -> {
            val uri = item.sourceLocation.toUri()
            val target = if (originalAccess()) MediaStore.setRequireOriginal(uri) else uri
            try {
                resolver.openInputStream(target)
            } catch (e: UnsupportedOperationException) {
                throw SecurityException(e) // requireOriginal refused: treated as unreadable, never as redacted bytes.
            } ?: throw IOException("cannot open")
        }
        MoveKind.FILE -> when (item.backend) {
            FileBackend.LOCAL -> FileInputStream(item.sourceLocation)
            FileBackend.DOCUMENT -> resolver.openInputStream(item.sourceLocation.toUri()) ?: throw IOException("cannot open")
            null -> throw IOException("no backend")
        }
    }
}
