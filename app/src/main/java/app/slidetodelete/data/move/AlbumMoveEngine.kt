package app.slidetodelete.data.move

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.os.Bundle
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.room.withTransaction
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.swipe.SwipeDecision
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Applies the moves queued by the "Move to an album" swipe. Moving a media item to another folder of the same storage
 * is a MediaStore update of its RELATIVE_PATH ("You can modify this column during an update call, which will move the
 * underlying file on disk"); for items this app does not own that needs write access, which only
 * `MediaStore.createWriteRequest` grants. Nothing is copied and nothing is deleted: the file keeps its MediaStore id,
 * only its folder changes. Removing files stays exclusively in `data/delete`.
 *
 * Protocol:
 * 1. [prepare] re-reads where each queued item is now: vanished items, items already in their album and items their
 *    album's top folder cannot hold leave the queue at once.
 * 2. The UI launches [requestFor] for each batch (one write request; with MANAGE_MEDIA and ACCESS_MEDIA_LOCATION the
 *    system grants it without a dialog).
 * 3. [apply] then updates RELATIVE_PATH item by item (only when the request was granted; the grant is tied to the
 *    activity, so this runs right after the result) and settles by re-reading MediaStore, trusting neither the result
 *    code nor the update's return value. Every row of the batch leaves the queue; moved ones also leave the undo history.
 */
@Singleton
class AlbumMoveEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val indexScheduler: MediaIndexScheduler,
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val queues = db.swipeQueueDao()

    suspend fun prepare(): AlbumMovePlan {
        queues.orphanMoves().takeIf { it.isNotEmpty() }?.let { forget(it, moved = false) }
        val requests = queues.pendingMoves().map {
            AlbumMoveRequest(it.mediaId, it.uri, it.mediaType, AlbumTarget(it.relativePath, it.albumName))
        }
        if (requests.isEmpty()) return AlbumMovePlan(emptyList(), emptyList(), emptyList(), emptyList())
        val plan = AlbumMoveQueue.plan(requests, readPaths(requests.map { it.mediaId }).mapValues { MediaLocation(it.value) })
        if (plan.alreadyThere.isNotEmpty()) forget(plan.alreadyThere, moved = true)
        if (plan.vanished.isNotEmpty() || plan.refused.isNotEmpty()) forget(plan.vanished + plan.refused, moved = false)
        return plan
    }

    fun requestFor(batch: List<AlbumMoveRequest>): PendingIntent =
        MediaStore.createWriteRequest(resolver, batch.map { it.uri.toUri() })

    /** Call with whether the write request was granted. Returns what really moved. */
    suspend fun apply(batch: List<AlbumMoveRequest>, granted: Boolean): AlbumMoveOutcome {
        if (granted) {
            withContext(Dispatchers.IO) {
                batch.forEach { request ->
                    try {
                        resolver.update(
                            request.uri.toUri(),
                            ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, request.target.relativePath) },
                            null,
                            null,
                        )
                    } catch (_: Exception) {
                        // Refused (a file of the same name in the album, a folder MediaStore does not accept, access
                        // revoked): the item stays where it is; settling below counts it as not moved.
                    }
                }
            }
        }
        val outcome = AlbumMoveQueue.settle(batch, readPaths(batch.map { it.mediaId }))
        if (outcome.moved.isNotEmpty()) forget(outcome.moved, moved = true)
        if (outcome.notMoved.isNotEmpty()) forget(outcome.notMoved, moved = false)
        return outcome
    }

    /** Re-index after an apply run, so moved items show their new album everywhere. */
    fun finish() = indexScheduler.requestSync(afterCurrent = true)

    private suspend fun forget(ids: List<Long>, moved: Boolean) = db.withTransaction {
        ids.chunked(CHUNK).forEach {
            queues.deleteMoves(it)
            if (moved) db.swipeDao().deleteActionsWithDecision(it, SwipeDecision.MOVE)
        }
    }

    /** RELATIVE_PATH of every live item among [ids], keyed by id. */
    private suspend fun readPaths(ids: List<Long>): Map<Long, String?> = withContext(Dispatchers.IO) {
        val out = HashMap<Long, String?>(ids.size)
        ids.distinct().chunked(CHUNK).forEach { chunk ->
            val args = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns._ID} IN (${chunk.joinToString(",") { "?" }})")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, chunk.map { it.toString() }.toTypedArray())
            }
            resolver.query(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH),
                args,
                null,
            )?.use { c -> while (c.moveToNext()) out[c.getLong(0)] = if (c.isNull(1)) null else c.getString(1) }
        }
        out
    }

    private companion object {
        const val CHUNK = 500
    }
}
