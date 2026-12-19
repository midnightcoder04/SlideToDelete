package app.slidetodelete.data.protect

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.room.withTransaction
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.swipe.SwipeDecision
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Applies the favourites queued by the "Add to favourites" swipe, in one `MediaStore.createFavoriteRequest` per batch
 * (normally one for the whole queue). The request always shows a system dialog: MANAGE_MEDIA only removes the dialog
 * of write, trash and delete requests, not of favourite requests.
 *
 * Protocol (safe against cancel and process death, like DeletionEngine's):
 * 1. [prepare] re-reads IS_FAVORITE: items already favourites are settled at once, vanished ones dropped.
 * 2. The UI launches [requestFor] for each batch.
 * 3. Whatever the result code, [settle] re-reads IS_FAVORITE: favourites now are mirrored into the index and leave the
 *    queue (and the undo history); the rest are marked declined and stay protected by the app.
 * Writes only MediaStore's favourite flag (through the system request) and this app's tables; never a file.
 */
@Singleton
class FavoriteRequester @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AppDatabase,
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val queues = db.swipeQueueDao()

    suspend fun prepare(): FavoritePlan {
        queues.orphanFavorites().takeIf { it.isNotEmpty() }?.let { queues.deleteFavorites(it) }
        val queued = queues.pendingFavorites().map { FavoriteTarget(it.mediaId, it.uri) }
        if (queued.isEmpty()) return FavoritePlan(emptyList(), emptyList(), emptyList())
        val plan = FavoriteQueue.plan(queued, readFavorites(queued.map { it.mediaId }))
        if (plan.alreadyFavorite.isNotEmpty()) applied(plan.alreadyFavorite)
        if (plan.vanished.isNotEmpty()) queues.deleteFavorites(plan.vanished)
        return plan
    }

    /** The system request for one batch; launch it with an IntentSenderRequest. */
    fun requestFor(batch: List<FavoriteTarget>): PendingIntent =
        MediaStore.createFavoriteRequest(resolver, batch.map { it.uri.toUri() }, true)

    suspend fun settle(batch: List<FavoriteTarget>): FavoriteOutcome {
        val outcome = FavoriteQueue.settle(batch, readFavorites(batch.map { it.mediaId }))
        if (outcome.applied.isNotEmpty()) applied(outcome.applied)
        if (outcome.declined.isNotEmpty()) db.withTransaction { outcome.declined.chunked(CHUNK).forEach { queues.markFavoritesDeclined(it) } }
        return outcome
    }

    /** Favourites in MediaStore now: mirrored in the index first, so protection never lapses, then forgotten. */
    private suspend fun applied(ids: List<Long>) = db.withTransaction {
        ids.chunked(CHUNK).forEach {
            queues.markIndexedFavorite(it)
            queues.deleteFavorites(it)
            db.swipeDao().deleteActionsWithDecision(it, SwipeDecision.FAVORITE)
        }
    }

    /** IS_FAVORITE of every live item among [ids], keyed by id. Missing ids are gone (or trashed). */
    private suspend fun readFavorites(ids: List<Long>): Map<Long, Boolean> = withContext(Dispatchers.IO) {
        val out = HashMap<Long, Boolean>(ids.size)
        ids.distinct().chunked(CHUNK).forEach { chunk ->
            val args = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_FAVORITE, MediaStore.MATCH_INCLUDE)
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns._ID} IN (${chunk.joinToString(",") { "?" }})")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, chunk.map { it.toString() }.toTypedArray())
            }
            resolver.query(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.IS_FAVORITE),
                args,
                null,
            )?.use { c -> while (c.moveToNext()) out[c.getLong(0)] = !c.isNull(1) && c.getInt(1) == 1 }
        }
        out
    }

    private companion object {
        const val CHUNK = 500
    }
}
