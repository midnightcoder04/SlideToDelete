package app.slidetodelete.data.media

import kotlinx.coroutines.flow.first
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.db.MediaDao
import app.slidetodelete.data.db.toEntity
import app.slidetodelete.data.db.toModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Progress reported while indexing. [total] is 0 until the MediaStore row count is known. */
data class IndexProgress(val phase: Phase, val processed: Int, val total: Int) {
    enum class Phase { SCANNING, WRITING }
}

sealed interface IndexResult {
    data class Synced(val added: Int, val changed: Int, val removed: Int, val total: Int) : IndexResult

    /** No Tier 1 access: the index is left untouched rather than wiped. */
    data object NoAccess : IndexResult
}

/**
 * Syncs MediaStore into the `media_item` table incrementally: inserts new items, updates changed ones
 * and drops ones that disappeared (deleted, trashed, no longer visible under partial access, or outside the folders
 * the user limited the app to, see [FolderScope]).
 * Read-only towards user files. Runs inside [MediaIndexWorker]; call [sync] directly only from tests/tools.
 */
@Singleton
class MediaIndexer @Inject constructor(
    private val source: MediaStoreSource,
    private val dao: MediaDao,
    private val access: AccessRepository,
    private val preferences: UserPreferencesRepository,
) {
    /** [onProgress] is called on the IO thread and must not block. */
    suspend fun sync(onProgress: (IndexProgress) -> Unit = {}): IndexResult = withContext(Dispatchers.IO) {
        if (!access.hasMediaAccess()) return@withContext IndexResult.NoAccess

        onProgress(IndexProgress(IndexProgress.Phase.SCANNING, 0, 0))
        // Audio joins the index only once its own permission is granted; revoking it drops audio rows on the next sync.
        val scanned = source.scanAll(includeAudio = access.hasAudioAccess()) { done, total ->
            onProgress(IndexProgress(IndexProgress.Phase.SCANNING, done, total))
        }
        ensureActive()

        // With selected photos only, Android already limits what is visible.
        val scope = if (access.hasPartialMediaAccess()) null else preferences.folderScope.first()
        val (inside, outside) = scanned.partition { FolderScope.contains(scope, it) }
        val diff = IndexDiff.compute(dao.getAll().map { it.toModel() }, inside)
        val outsideIds = outside.mapTo(HashSet()) { it.id }
        onProgress(IndexProgress(IndexProgress.Phase.WRITING, 0, diff.upserts.size + diff.removedIds.size))
        if (!diff.isEmpty) {
            ensureActive()
            dao.apply(diff.upserts.map { it.toEntity() }, diff.removedIds, diff.removedIds.filter { it in outsideIds })
        }
        IndexResult.Synced(diff.added.size, diff.changed.size, diff.removedIds.size, inside.size)
    }
}
