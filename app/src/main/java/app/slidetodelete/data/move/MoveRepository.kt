package app.slidetodelete.data.move

import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.room.withTransaction
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.db.MoveKind
import app.slidetodelete.data.db.MoveResult
import app.slidetodelete.data.db.MoveState
import app.slidetodelete.data.db.StagedFileEntity
import app.slidetodelete.data.delete.BatchOutcome
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.files.FileEntry
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.swipe.SwipeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** A non-media file handed to the move queue. */
data class MoveFileInput(
    val location: String,
    val backend: FileBackend,
    val treeUri: String?,
    val parentLocation: String,
    val name: String,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    val mimeType: String?,
    /** Readable folder, used as the destination folder when the volume layout is unknown. */
    val folder: String,
)

fun FileEntry.toMoveInput() = MoveFileInput(location, backend, treeUri, parentLocation, name, sizeBytes, modifiedMillis, mimeType, folder)

fun StagedFileEntity.toMoveInput() =
    MoveFileInput(location, backend, treeUri, parentLocation, displayName, sizeBytes, modifiedMillis, null, "")

/** What drafting a selection did. [protectedSkipped] media were left out, like a delete would. */
data class DraftOutcome(val drafted: Int, val protectedSkipped: Int = 0, val alreadyQueued: Int = 0)

/**
 * The move queue: drafts from the screens that offer "Move", confirmation, queue control, and the bookkeeping after
 * phone copies were removed. Nothing here copies or removes files: copying is [MoveWorker] with [MoveCopier], and every
 * removal goes through `data/delete` (DeletionEngine for media, FileDeletionEngine for files).
 */
@Singleton
class MoveRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val destinations: MoveDestinations,
    private val store: MoveStore,
    private val scheduler: MoveScheduler,
    private val swipe: SwipeRepository,
    private val files: FilesRepository,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
) {
    private val dao = db.moveDao()
    private val resolver: ContentResolver get() = context.contentResolver

    val status get() = store.status
    val progress get() = scheduler.progress

    fun observeItems(): Flow<List<MoveItemEntity>> = dao.observeAll()

    // --- Drafts ------------------------------------------------------------------------------------

    /**
     * Replaces the drafts with media [ids] (photos, videos, audio). Protected items are left out, like a delete
     * would; items already queued are not added twice.
     */
    suspend fun draftMedia(ids: Collection<Long>, sourceKey: String): DraftOutcome = withContext(Dispatchers.IO) {
        val (drafts, outcome) = mediaDrafts(ids, sourceKey)
        replaceDrafts(drafts)
        outcome
    }

    private suspend fun mediaDrafts(ids: Collection<Long>, sourceKey: String): Pair<List<MoveItemEntity>, DraftOutcome> {
        val unique = ids.distinct()
        val (allowed, protectedCount) = MoveQueue.draftable(unique, unique.chunked(CHUNK).flatMap { protectedIds(it) }.toSet())
        val busy = dao.busyLocations().toSet()
        val rows = allowed.chunked(CHUNK).flatMap { mediaRows(it) }
        val volumes = mediaVolumes(rows.map { it.id })
        val now = clock.millis()
        val fresh = rows.filter { it.uri !in busy }
        val drafts = fresh.map { m ->
            MoveItemEntity(
                kind = MoveKind.MEDIA,
                mediaId = m.id,
                mediaType = m.mediaType,
                sourceLocation = m.uri,
                displayName = m.displayName,
                relativePath = m.relativePath.orEmpty(),
                sourceVolume = volumes[m.id],
                mimeType = m.mimeType,
                sizeBytes = m.sizeBytes,
                modifiedMillis = m.dateModifiedSeconds * 1000,
                sourceKey = sourceKey,
                state = MoveState.DRAFT,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
        }
        return drafts to DraftOutcome(drafts.size, protectedSkipped = protectedCount, alreadyQueued = rows.size - fresh.size)
    }

    /** Replaces the drafts with non-media [inputs]. */
    suspend fun draftFiles(inputs: Collection<MoveFileInput>, sourceKey: String): DraftOutcome = withContext(Dispatchers.IO) {
        val (drafts, outcome) = fileDrafts(inputs, sourceKey)
        replaceDrafts(drafts)
        outcome
    }

    private suspend fun fileDrafts(inputs: Collection<MoveFileInput>, sourceKey: String): Pair<List<MoveItemEntity>, DraftOutcome> {
        val busy = dao.busyLocations().toSet()
        val now = clock.millis()
        val unique = inputs.distinctBy { it.location }
        val fresh = unique.filter { it.location !in busy }
        val drafts = fresh.map { f ->
            val (volume, relative) = layoutOf(f)
            MoveItemEntity(
                kind = MoveKind.FILE,
                backend = f.backend,
                sourceLocation = f.location,
                treeUri = f.treeUri,
                parentLocation = f.parentLocation,
                displayName = f.name,
                relativePath = relative,
                sourceVolume = volume,
                mimeType = f.mimeType,
                sizeBytes = f.sizeBytes,
                modifiedMillis = f.modifiedMillis,
                sourceKey = sourceKey,
                state = MoveState.DRAFT,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
        }
        return drafts to DraftOutcome(drafts.size, alreadyQueued = unique.size - fresh.size)
    }

    /** Media and files staged in Review, as one draft ("Move these instead"). Confirming un-stages them. */
    suspend fun draftStaged(mediaIds: Collection<Long>, stagedFiles: Collection<StagedFileEntity>): DraftOutcome = withContext(Dispatchers.IO) {
        val (media, m) = mediaDrafts(mediaIds, REVIEW_KEY)
        val (fileRows, f) = fileDrafts(stagedFiles.map { it.toMoveInput() }, REVIEW_KEY)
        replaceDrafts(media + fileRows)
        DraftOutcome(m.drafted + f.drafted, m.protectedSkipped, m.alreadyQueued + f.alreadyQueued)
    }

    suspend fun discardDrafts() = dao.deleteDrafts()

    /**
     * Confirms the drafts: each is queued with the phone-copy handling the user just saw ([removal]), or refused at
     * once when it is on the destination's own volume. Drafts from Review leave Review. Starts the worker.
     */
    suspend fun confirmDrafts(removal: RemovalMode): Int = withContext(Dispatchers.IO) {
        val drafts = dao.withState(MoveState.DRAFT)
        if (drafts.isEmpty()) return@withContext 0
        val destVolume = destinations.destinationVolume()
        val now = clock.millis()
        val confirmed = drafts.map { d ->
            if (VolumeRules.sameVolume(d.sourceVolume, destVolume)) {
                MoveQueue.sameVolume(d, now).copy(removal = removal)
            } else {
                d.copy(state = MoveState.QUEUED, removal = removal, updatedAtMillis = now)
            }
        }
        db.withTransaction { dao.updateAll(confirmed) }
        val fromReview = confirmed.filter { it.sourceKey == REVIEW_KEY && it.state == MoveState.QUEUED }
        fromReview.mapNotNull { it.mediaId }.takeIf { it.isNotEmpty() }?.let { swipe.unstage(it) }
        fromReview.filter { it.kind == MoveKind.FILE }.map { it.sourceLocation }.takeIf { it.isNotEmpty() }?.let { files.unstage(it) }
        val queued = confirmed.count { it.state == MoveState.QUEUED }
        if (queued > 0) start()
        queued
    }

    /** What the confirmation says will happen to phone copies: the user's "Skip trash" setting. */
    suspend fun removalMode(): RemovalMode =
        if (preferences.deletionSettings.first().skipTrash) RemovalMode.DELETE_PERMANENTLY else RemovalMode.TRASH

    // --- Queue control -----------------------------------------------------------------------------

    suspend fun start() {
        store.setStatus(MoveQueueStatus(MoveQueueMode.ACTIVE))
        scheduler.start()
    }

    fun pause() {
        store.setStatus(MoveQueueStatus(MoveQueueMode.PAUSED, MovePauseReason.USER))
        scheduler.stop()
    }

    /** Cancels everything queued and the item being copied (its temp file is removed; the phone copy is untouched). */
    suspend fun cancel() {
        store.setStatus(MoveQueueStatus(MoveQueueMode.CANCELLING))
        val now = clock.millis()
        dao.updateAll(dao.withState(MoveState.QUEUED).map { MoveQueue.cancelQueued(it, now) })
        scheduler.stop()
        if (dao.withState(MoveState.COPYING).isEmpty()) store.setStatus(MoveQueueStatus(MoveQueueMode.PAUSED))
    }

    suspend fun retryFailed() {
        val now = clock.millis()
        val retried = (dao.withState(MoveState.FAILED) + dao.withState(MoveState.CANCELLED))
            .filter { it.result != MoveResult.SAME_VOLUME }
            .map { MoveQueue.retry(it, now) }
        if (retried.isNotEmpty()) {
            dao.updateAll(retried)
            start()
        }
    }

    suspend fun clearFinished() = dao.clearFinished()

    suspend fun activeCount(): Int = dao.activeCount()

    // --- Phone copies of media ---------------------------------------------------------------------

    /**
     * Media items whose phone copy may be removed now: each verified copy is re-checked on the destination (same size)
     * and protection is re-checked. Protected ones and those whose copy vanished keep their phone copy. Null when the
     * destination is not reachable (nothing can be confirmed, so nothing is removed).
     */
    suspend fun mediaReadyForRemoval(): List<MoveItemEntity>? = withContext(Dispatchers.IO) {
        val awaiting = MoveQueue.awaitingMedia(dao.withState(MoveState.AWAITING_REMOVAL))
        if (awaiting.isEmpty()) return@withContext emptyList()
        val target = destinations.target()?.takeIf { it.isAvailable() } ?: return@withContext null
        val now = clock.millis()
        val protected = awaiting.mapNotNull { it.mediaId }.chunked(CHUNK).flatMap { protectedIds(it) }.toSet()
        awaiting.mapNotNull { item ->
            when {
                item.mediaId in protected -> {
                    dao.update(MoveQueue.phoneCopyKept(item, MoveResult.PROTECTED, now))
                    null
                }
                item.destinationUri == null || target.size(item.destinationUri) != item.sizeBytes -> {
                    dao.update(MoveQueue.phoneCopyKept(item, MoveResult.COPY_MISSING, now))
                    null
                }
                else -> item
            }
        }
    }

    /** Records which phone copies DeletionEngine confirmed gone (or found already gone). */
    suspend fun onPhoneCopiesSettled(items: List<MoveItemEntity>, outcome: BatchOutcome) {
        val removed = outcome.removedIds.toSet()
        val now = clock.millis()
        dao.updateAll(items.filter { it.mediaId in removed }.map { MoveQueue.phoneCopyRemoved(it, now) })
    }

    /** Leaves the phone copies of [items] where they are, as copies (the user chose to keep them). */
    suspend fun keepPhoneCopies(items: List<MoveItemEntity>) {
        val now = clock.millis()
        dao.updateAll(items.map { it.copy(state = MoveState.COPIED_KEPT, updatedAtMillis = now) })
    }

    // --- Internals ---------------------------------------------------------------------------------

    private suspend fun replaceDrafts(drafts: List<MoveItemEntity>) = db.withTransaction {
        dao.deleteDrafts()
        if (drafts.isNotEmpty()) drafts.chunked(CHUNK).forEach { dao.insert(it) }
    }

    private suspend fun protectedIds(ids: List<Long>): List<Long> = db.protectionDao().protectedIds(ids)

    private suspend fun mediaRows(ids: List<Long>) = dao.media(ids)

    /** MediaStore volume names ("external_primary", "1a2b-3c4d") of [ids], normalised; missing ones are unknown. */
    private fun mediaVolumes(ids: List<Long>): Map<Long, String> {
        val out = HashMap<Long, String>()
        ids.chunked(CHUNK).forEach { chunk ->
            val args = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns._ID} IN (${chunk.joinToString(",") { "?" }})")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, chunk.map { it.toString() }.toTypedArray())
            }
            try {
                resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.VOLUME_NAME), args, null)
                    ?.use { c -> while (c.moveToNext()) VolumeRules.normalize(c.getString(1))?.let { out[c.getLong(0)] = it } }
            } catch (_: Exception) {
                // Unknown volume: allowed (the destination is never the phone's own storage).
            }
        }
        return out
    }

    /** (volume, relative folder) of a file, so its folder is recreated under the destination. */
    private fun layoutOf(f: MoveFileInput): Pair<String?, String> = when (f.backend) {
        FileBackend.LOCAL -> destinations.volumeOfPath(f.location)
            ?.let { (volume, root) -> volume to MovePaths.relativeFolderOfPath(f.location, root) }
            ?: (null to folderOf(f))
        FileBackend.DOCUMENT -> {
            val uri = f.location.toUri()
            val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            if (uri.authority == VolumeRules.EXTERNAL_STORAGE_AUTHORITY && docId != null) {
                VolumeRules.volumeOfDocId(docId) to MovePaths.relativeFolderOfDocId(docId)
            } else {
                null to folderOf(f)
            }
        }
    }

    private fun folderOf(f: MoveFileInput) = f.folder.trim('/').let { if (it.isEmpty()) "" else "$it/" }

    companion object {
        /** source_key of items moved from Review instead of deleted. */
        const val REVIEW_KEY = "review"
        private const val CHUNK = 500
    }
}
