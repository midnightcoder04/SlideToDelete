package app.slidetodelete.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Read-only MediaStore queries for images and videos. Never writes to MediaStore. */
@Singleton
class MediaStoreSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val imagesUri: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val videosUri: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    /** URIs to observe for changes (used as WorkManager content-URI triggers). */
    val observedUris: List<Uri> get() = listOf(imagesUri, videosUri)

    /**
     * Reads every visible image and video. Trashed and pending items are excluded explicitly so items
     * already in the system trash never enter the index. [onProgress] gets (rowsRead, totalRows).
     */
    fun scanAll(onProgress: (Int, Int) -> Unit = { _, _ -> }): List<MediaItem> {
        val resolver = context.contentResolver
        resolver.query(imagesUri, PROJECTION, queryArgs(), null).use { images ->
            resolver.query(videosUri, PROJECTION, queryArgs(), null).use { videos ->
                val total = (images?.count ?: 0) + (videos?.count ?: 0)
                val out = ArrayList<MediaItem>(total)
                var done = 0
                val onRow = {
                    done++
                    if (done % PROGRESS_STEP == 0) onProgress(done, total)
                }
                images?.let { readAll(it, MediaType.IMAGE, imagesUri, out, onRow) }
                videos?.let { readAll(it, MediaType.VIDEO, videosUri, out, onRow) }
                onProgress(total, total)
                return out
            }
        }
    }

    private fun queryArgs() = Bundle().apply {
        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
        putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
        putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns._ID} ASC")
    }

    private fun readAll(
        cursor: Cursor,
        type: MediaType,
        collection: Uri,
        out: MutableList<MediaItem>,
        onRow: () -> Unit,
    ) {
        val id = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val name = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val size = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val taken = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
        val added = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
        val modified = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
        val bucketId = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)
        val bucketName = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val path = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
        val mime = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
        val width = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
        val height = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
        val duration = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)

        while (cursor.moveToNext()) {
            onRow()
            val itemId = cursor.getLong(id)
            out += MediaItem(
                id = itemId,
                type = type,
                uri = ContentUris.withAppendedId(collection, itemId).toString(),
                displayName = cursor.getStringOrNull(name).orEmpty(),
                sizeBytes = cursor.getLongOrNull(size) ?: 0L,
                dateTakenMillis = cursor.getLongOrNull(taken)?.takeIf { it > 0 },
                dateAddedSeconds = cursor.getLongOrNull(added) ?: 0L,
                dateModifiedSeconds = cursor.getLongOrNull(modified) ?: 0L,
                bucketId = cursor.getLongOrNull(bucketId),
                bucketName = cursor.getStringOrNull(bucketName),
                relativePath = cursor.getStringOrNull(path),
                mimeType = cursor.getStringOrNull(mime),
                width = cursor.getIntOrNull(width)?.takeIf { it > 0 },
                height = cursor.getIntOrNull(height)?.takeIf { it > 0 },
                durationMillis = if (type == MediaType.VIDEO) cursor.getLongOrNull(duration) else null,
            )
        }
    }

    private fun Cursor.getLongOrNull(i: Int): Long? = if (isNull(i)) null else getLong(i)
    private fun Cursor.getIntOrNull(i: Int): Int? = if (isNull(i)) null else getInt(i)
    private fun Cursor.getStringOrNull(i: Int): String? = if (isNull(i)) null else getString(i)

    private companion object {
        const val PROGRESS_STEP = 250

        val PROJECTION = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.DURATION,
        )
    }
}
