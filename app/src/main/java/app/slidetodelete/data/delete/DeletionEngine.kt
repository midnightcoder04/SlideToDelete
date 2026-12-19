package app.slidetodelete.data.delete

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.core.net.toUri
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.stats.FreedAmount
import app.slidetodelete.data.stats.FreedAttribution
import app.slidetodelete.data.stats.FreedSource
import app.slidetodelete.data.stats.StatsRepository
import app.slidetodelete.data.swipe.SwipeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** How committed items leave the library. */
enum class RemovalMode {
    /** MediaStore.createTrashRequest: recoverable from the system trash until it expires (default). */
    TRASH,

    /** MediaStore.createDeleteRequest: permanent. Only with the "Skip trash" setting, after in-app confirmation. */
    DELETE_PERMANENTLY,
}

/** An item in the system trash. */
data class TrashedItem(
    val id: Long,
    val type: MediaType,
    val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    /** MediaStore DATE_EXPIRES, epoch seconds. */
    val expiresSeconds: Long?,
)

/**
 * The only code that modifies user media. Every change goes through a MediaStore write request
 * (createTrashRequest / createDeleteRequest) whose PendingIntent the UI launches, so the system either shows
 * its confirmation dialog or, when the user granted MANAGE_MEDIA, completes it directly. Nothing here calls
 * File.delete or ContentResolver.delete.
 *
 * Commit protocol, safe against cancel and process death at any step:
 * 1. [prepare] re-reads MediaStore for the staged ids, drops staged rows whose item vanished, and chunks the
 *    rest into batches.
 * 2. For each batch the UI launches [requestFor]'s PendingIntent.
 * 3. Whatever the result code, [settle] re-reads MediaStore and only un-stages items that are really gone.
 *    A cancel or crash therefore leaves the files untouched and the staged list intact.
 * 4. [finish] queues a re-index.
 */
@Singleton
class DeletionEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val swipeRepository: SwipeRepository,
    private val stats: StatsRepository,
    private val indexScheduler: MediaIndexScheduler,
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val imagesUri: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val videosUri: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val audioUri: Uri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    /**
     * Collections a staged or trashed item can live in. Each item's URI is built from the collection MediaStore
     * returned it from, so createTrashRequest/createDeleteRequest always get `.../audio/media/<id>` for audio.
     * Without audio access the audio query only returns this app's own files (none), which is harmless.
     */
    private val collections: List<Pair<Uri, MediaType>> =
        listOf(imagesUri to MediaType.IMAGE, videosUri to MediaType.VIDEO, audioUri to MediaType.AUDIO)

    // --- Committing staged items ------------------------------------------------------------------

    suspend fun prepare(stagedIds: List<Long>): DeletionPlan {
        val present = queryPresent(stagedIds)
        val plan = DeletionPlanner.plan(stagedIds, present)
        if (plan.vanishedIds.isNotEmpty()) swipeRepository.forgetRemoved(plan.vanishedIds)
        return plan
    }

    /** The system request for one batch. Launch it with an IntentSenderRequest. */
    fun requestFor(batch: List<DeletionTarget>, mode: RemovalMode): PendingIntent {
        val uris = batch.map { it.uri.toUri() }
        return when (mode) {
            RemovalMode.TRASH -> MediaStore.createTrashRequest(resolver, uris, true)
            RemovalMode.DELETE_PERMANENTLY -> MediaStore.createDeleteRequest(resolver, uris)
        }
    }

    /**
     * Records what the request for [batch] actually did. Call after the request returns, whether the user
     * confirmed or cancelled; only items MediaStore no longer lists as live are un-staged and counted. With
     * [RemovalMode.TRASH] what was counted per item is remembered, so a restore from the Trash screen can undo it.
     */
    suspend fun settle(batch: List<DeletionTarget>, mode: RemovalMode): BatchOutcome {
        val stillPresent = queryPresent(batch.map { it.mediaId }).keys
        val outcome = DeletionPlanner.settle(batch, stillPresent)
        if (outcome.removedIds.isNotEmpty()) {
            // Attribution comes from the staged rows, so read them before forgetRemoved drops them.
            val keys = stats.stagedKeys(outcome.removedIds)
            val sizes = batch.associate { it.mediaId to it.sizeBytes }
            swipeRepository.forgetRemoved(outcome.removedIds)
            stats.recordFreed(FreedAttribution.bySource(outcome.removedIds.map { (sizes[it] ?: 0L) to keys[it] }))
            if (mode == RemovalMode.TRASH) {
                stats.rememberTrashed(
                    outcome.removedIds.associateWith { FreedSource.fromDeckKey(keys[it]) to FreedAmount((sizes[it] ?: 0L).coerceAtLeast(0L), 1) },
                )
            }
        }
        return outcome
    }

    // --- Originals replaced by compressed copies ---------------------------------------------------

    /**
     * Live originals among [ids] (compressed copies already verified and published), batched for trash requests.
     * Launch [requestFor] with [RemovalMode.TRASH] for each batch, then call [settleReplaced].
     */
    suspend fun prepareReplaced(ids: List<Long>): DeletionPlan = DeletionPlanner.plan(ids, queryPresent(ids))

    /**
     * Like [settle] for originals replaced by compressed copies, stills or trimmed copies: the lifetime total grows by
     * what the copies saved ([savedBytes] per original id), not by the originals' full size, and no item count is added
     * (the photo or video is still in the library, just smaller). [sources] attributes items (auto-shrink); the rest
     * count as compression.
     */
    suspend fun settleReplaced(
        batch: List<DeletionTarget>,
        savedBytes: Map<Long, Long>,
        sources: Map<Long, FreedSource> = emptyMap(),
    ): BatchOutcome {
        val stillPresent = queryPresent(batch.map { it.mediaId }).keys
        val outcome = DeletionPlanner.settle(batch, stillPresent)
        if (outcome.removedIds.isNotEmpty()) {
            swipeRepository.forgetRemoved(outcome.removedIds)
            fun source(id: Long) = sources[id] ?: FreedSource.COMPRESSION
            outcome.removedIds.groupBy(::source).forEach { (source, ids) ->
                stats.recordFreed(source, ids.sumOf { (savedBytes[it] ?: 0L).coerceAtLeast(0L) }, 0)
            }
            // Restoring an original undoes only what its copy saved.
            stats.rememberTrashed(
                outcome.removedIds.associateWith { source(it) to FreedAmount((savedBytes[it] ?: 0L).coerceAtLeast(0L), 0) },
            )
        }
        return outcome
    }

    // --- Phone copies of moved items ------------------------------------------------------------------

    /**
     * Live phone copies among [ids] whose verified copy is already on the SD card or USB drive, batched for the system
     * request ([requestFor] with the mode the user confirmed). Then call [settleMoved].
     */
    suspend fun prepareMoved(ids: List<Long>): DeletionPlan = DeletionPlanner.plan(ids, queryPresent(ids))

    /**
     * Records what the request for [batch] did to moved items' phone copies. Only items MediaStore no longer lists as live
     * count, as [FreedSource.MOVED] with their full size (they really left the phone). With [RemovalMode.TRASH] the
     * credit is remembered so a restore from the Trash screen takes it back.
     */
    suspend fun settleMoved(batch: List<DeletionTarget>, mode: RemovalMode): BatchOutcome {
        val stillPresent = queryPresent(batch.map { it.mediaId }).keys
        val outcome = DeletionPlanner.settle(batch, stillPresent)
        if (outcome.removedIds.isNotEmpty()) {
            val sizes = batch.associate { it.mediaId to it.sizeBytes.coerceAtLeast(0L) }
            swipeRepository.forgetRemoved(outcome.removedIds)
            val (bytes, items) = DeletionPlanner.movedCredit(batch, outcome.removedIds)
            stats.recordFreed(FreedSource.MOVED, bytes, items)
            if (mode == RemovalMode.TRASH) {
                stats.rememberTrashed(outcome.removedIds.associateWith { FreedSource.MOVED to FreedAmount(sizes[it] ?: 0L, 1) })
            }
        }
        return outcome
    }

    /** Re-index once a commit (or trash operation) is over, so removed items leave every screen. */
    fun finish() = indexScheduler.requestSync(afterCurrent = true)

    // --- System trash -----------------------------------------------------------------------------

    /** Every image, video and audio file currently in the system trash, largest first. */
    suspend fun loadTrash(): List<TrashedItem> = withContext(Dispatchers.IO) {
        val args = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns.SIZE} DESC")
        }
        buildList {
            collections.forEach { (uri, type) -> readTrash(uri, type, args) }
        }.sortedByDescending { it.sizeBytes }
    }

    /** Moves trashed items back to the library (createTrashRequest with value = false). */
    fun restoreRequest(items: List<TrashedItem>): PendingIntent =
        MediaStore.createTrashRequest(resolver, items.map { it.uri.toUri() }, false)

    /** Permanently deletes trashed items. The UI must have confirmed in-app first. */
    fun deleteFromTrashRequest(items: List<TrashedItem>): PendingIntent =
        MediaStore.createDeleteRequest(resolver, items.map { it.uri.toUri() })

    /**
     * Settles a Trash-screen operation on [left], the items that are no longer in the trash afterwards. Those that
     * are live again were restored: what this app counted for them comes back out of the stats. The rest were
     * deleted for good, which changes nothing in the stats.
     */
    suspend fun settleLeftTrash(left: List<TrashedItem>) {
        if (left.isEmpty()) return
        val ids = left.map { it.id }
        val restored = try {
            queryPresent(ids).keys
        } catch (_: SecurityException) {
            return // Media access was revoked meanwhile: leave the bookkeeping for the next visit.
        }
        stats.recordMediaRestored(restored)
        stats.forgetTrashCredits(ids.filter { it !in restored })
    }

    /** Forgets restore bookkeeping for items no longer in the trash ([trashed] is the current trash). */
    suspend fun pruneTrashCredits(trashed: List<TrashedItem>) = stats.pruneTrashCredits(trashed.mapTo(HashSet()) { it.id })

    // --- MediaStore reads -------------------------------------------------------------------------

    /** Live (not trashed, not pending) images, videos and audio files among [ids], keyed by id. */
    private suspend fun queryPresent(ids: List<Long>): Map<Long, DeletionTarget> = withContext(Dispatchers.IO) {
        val out = HashMap<Long, DeletionTarget>(ids.size)
        ids.distinct().chunked(QUERY_CHUNK).forEach { chunk ->
            val args = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
                putString(
                    ContentResolver.QUERY_ARG_SQL_SELECTION,
                    "${MediaStore.MediaColumns._ID} IN (${chunk.joinToString(",") { "?" }})",
                )
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, chunk.map { it.toString() }.toTypedArray())
            }
            for ((collection, _) in collections) {
                resolver.query(collection, PRESENT_PROJECTION, args, null)?.use { c ->
                    val id = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val size = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    while (c.moveToNext()) {
                        val itemId = c.getLong(id)
                        out[itemId] = DeletionTarget(
                            mediaId = itemId,
                            uri = ContentUris.withAppendedId(collection, itemId).toString(),
                            sizeBytes = if (c.isNull(size)) 0L else c.getLong(size),
                        )
                    }
                }
            }
        }
        out
    }

    private fun MutableList<TrashedItem>.readTrash(collection: Uri, type: MediaType, args: Bundle) {
        resolver.query(collection, TRASH_PROJECTION, args, null)?.use { c -> readTrashRows(c, collection, type) }
    }

    private fun MutableList<TrashedItem>.readTrashRows(c: Cursor, collection: Uri, type: MediaType) {
        val id = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val name = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val size = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val expires = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_EXPIRES)
        while (c.moveToNext()) {
            val itemId = c.getLong(id)
            add(
                TrashedItem(
                    id = itemId,
                    type = type,
                    uri = ContentUris.withAppendedId(collection, itemId).toString(),
                    displayName = if (c.isNull(name)) "" else c.getString(name),
                    sizeBytes = if (c.isNull(size)) 0L else c.getLong(size),
                    expiresSeconds = if (c.isNull(expires)) null else c.getLong(expires),
                ),
            )
        }
    }

    private companion object {
        // Bound variables per MediaStore query; SQLite's historical limit is 999.
        const val QUERY_CHUNK = 500

        val PRESENT_PROJECTION = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE)
        val TRASH_PROJECTION = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_EXPIRES,
        )
    }
}
