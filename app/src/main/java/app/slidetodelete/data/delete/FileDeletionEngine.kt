package app.slidetodelete.data.delete

import android.content.Context
import android.os.storage.StorageManager
import androidx.room.withTransaction
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.FileTrashEntity
import app.slidetodelete.data.db.StagedFileEntity
import app.slidetodelete.data.db.TrashRecordState
import app.slidetodelete.data.files.APP_TRASH_DIR_NAME
import app.slidetodelete.data.stats.FreedSource
import app.slidetodelete.data.stats.RestoredCredit
import app.slidetodelete.data.stats.StatsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** What committing staged non-media files did. [failed] lists the names left in place, with the reason. */
data class FileCommitOutcome(val doneCount: Int, val doneBytes: Long, val failed: List<Pair<String, TrashFailure>>)

/** Result of a restore/purge over several app-trash records. */
data class FileTrashOutcome(val doneCount: Int, val doneBytes: Long, val failedCount: Int, val renamedCount: Int = 0)

/**
 * The only code that moves or deletes non-media files. Deleting means moving into the app-managed trash
 * ([LocalFileTrash] for all-files access, [DocumentFileTrash] for granted folders) unless the user enabled
 * "Skip trash", in which case the Review screen has already asked for in-app confirmation. Restores, purges
 * after [RETENTION_DAYS] days and empty-folder removal also live here.
 */
@Singleton
class FileDeletionEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val access: AccessRepository,
    private val stats: StatsRepository,
    private val clock: Clock,
) {
    private val dao = db.fileDao()

    /**
     * Serialises every operation on files and trash records, so reconcile can never act on a move that is still
     * in progress (it would see a PENDING record mid-copy).
     */
    private val mutex = Mutex()

    /** PENDING records newer than this belong to the running process and are never reconciled. */
    private val processStartMillis = clock.millis()

    private val store = object : TrashRecordStore {
        override suspend fun insert(record: FileTrashEntity): Long = dao.insertTrash(record)
        override suspend fun update(record: FileTrashEntity) = dao.updateTrash(record)
        override suspend fun delete(id: Long) = dao.deleteTrash(id)
        override suspend fun get(id: Long): FileTrashEntity? = dao.trash(id)
        override suspend fun all(): List<FileTrashEntity> = dao.allTrash()
    }

    private val local = LocalFileTrash(
        store = store,
        allowedRoots = { if (access.hasAllFilesAccess()) volumeRoots() else emptyList() },
        protectedRoots = ::protectedRoots,
        trashDirFor = { file -> volumeRootOf(file)?.let { File(it, APP_TRASH_DIR_NAME) } },
        clock = clock::millis,
    )

    private val documents = DocumentFileTrash(context.contentResolver, store, clock::millis)

    private val emptyFolders = EmptyFolderRemover(
        allowedRoots = { if (access.hasAllFilesAccess()) volumeRoots() else emptyList() },
        protectedRoots = ::protectedRoots,
    )

    /** Files currently in the app trash, newest first. */
    fun observeTrashed(): Flow<List<FileTrashEntity>> = dao.observeTrashed()

    /** When a record will be purged, epoch millis. */
    fun expiresAtMillis(record: FileTrashEntity): Long = record.trashedAtMillis + RETENTION_DAYS * DAY_MILLIS

    /**
     * Commits staged files one by one: into the app trash, or permanently when [permanently] (already confirmed
     * in-app). Files that changed since they were staged, or whose move cannot be completed safely, are left in
     * place and stay staged; done ones are un-staged.
     */
    suspend fun commit(files: List<StagedFileEntity>, permanently: Boolean, onProgress: (Int) -> Unit = {}): FileCommitOutcome =
        mutex.withLock { withContext(Dispatchers.IO) {
            var count = 0
            var bytes = 0L
            val failed = ArrayList<Pair<String, TrashFailure>>()
            val done = ArrayList<String>()
            files.forEachIndexed { index, f ->
                val failure: TrashFailure? = try {
                    when (f.backend) {
                        FileBackend.LOCAL -> if (permanently) {
                            local.deletePermanently(File(f.location), f.sizeBytes, f.modifiedMillis)
                        } else {
                            (local.moveToTrash(File(f.location), f.sizeBytes, f.modifiedMillis) as? TrashOutcome.Failed)?.reason
                        }
                        FileBackend.DOCUMENT -> {
                            val tree = f.treeUri
                            if (tree == null) {
                                TrashFailure.NOT_ALLOWED
                            } else if (permanently) {
                                documents.deletePermanently(tree, f.location, f.sizeBytes, f.modifiedMillis)
                            } else {
                                (documents.moveToTrash(tree, f.location, f.parentLocation, f.sizeBytes, f.modifiedMillis) as? TrashOutcome.Failed)?.reason
                            }
                        }
                    }
                } catch (_: SecurityException) {
                    TrashFailure.NOT_ALLOWED
                } catch (_: Exception) {
                    // Any surprise leaves the record (if any) PENDING for reconcile; the original is not deleted
                    // by any path that can throw after the copy was verified.
                    TrashFailure.MOVE_FAILED
                }
                if (failure == null) {
                    count++
                    bytes += f.sizeBytes
                    done += f.location
                } else {
                    failed += f.displayName to failure
                }
                onProgress(index + 1)
            }
            db.withTransaction {
                done.chunked(CHUNK).forEach {
                    dao.deleteStagedFiles(it)
                    db.fileHashDao().delete(it)
                }
            }
            stats.recordFreed(FreedSource.FILES, bytes, count)
            FileCommitOutcome(count, bytes, failed)
        } }

    /**
     * Removes the phone copy of a file whose verified copy is now on an SD card or USB drive (the move engine calls
     * this only after verification): into the app trash, or permanently when [permanently] (the user confirmed that on
     * the Moves screen). Same checks as [commit]: a file that changed since it was selected is left alone. Counts as
     * [FreedSource.MOVED]. Returns null when the phone copy is gone, else why it is still there.
     */
    suspend fun removeMoved(
        backend: FileBackend,
        location: String,
        treeUri: String?,
        parentLocation: String?,
        sizeBytes: Long,
        modifiedMillis: Long,
        permanently: Boolean,
    ): TrashFailure? = mutex.withLock {
        withContext(Dispatchers.IO) {
            val failure: TrashFailure? = try {
                when (backend) {
                    FileBackend.LOCAL -> if (permanently) {
                        local.deletePermanently(File(location), sizeBytes, modifiedMillis.takeIf { it > 0 })
                    } else {
                        (local.moveToTrash(File(location), sizeBytes, modifiedMillis.takeIf { it > 0 }, FreedSource.MOVED) as? TrashOutcome.Failed)?.reason
                    }
                    FileBackend.DOCUMENT -> when {
                        treeUri == null || parentLocation == null -> TrashFailure.NOT_ALLOWED
                        permanently -> documents.deletePermanently(treeUri, location, sizeBytes, modifiedMillis)
                        else -> (documents.moveToTrash(treeUri, location, parentLocation, sizeBytes, modifiedMillis, FreedSource.MOVED) as? TrashOutcome.Failed)?.reason
                    }
                }
            } catch (_: SecurityException) {
                TrashFailure.NOT_ALLOWED
            } catch (_: Exception) {
                TrashFailure.MOVE_FAILED
            }
            if (failure == null) {
                db.withTransaction {
                    dao.deleteStagedFiles(listOf(location))
                    db.fileHashDao().delete(listOf(location))
                }
                stats.recordFreed(FreedSource.MOVED, sizeBytes, 1)
            }
            failure
        }
    }

    suspend fun restore(records: List<FileTrashEntity>): FileTrashOutcome = mutex.withLock { withContext(Dispatchers.IO) {
        var done = 0
        var bytes = 0L
        var renamed = 0
        var failed = 0
        val credits = ArrayList<RestoredCredit>()
        for (record in records) {
            val outcome = try {
                when (record.backend) {
                    FileBackend.LOCAL -> local.restore(record)
                    FileBackend.DOCUMENT -> documents.restore(record)
                }
            } catch (_: Exception) {
                RestoreOutcome.Failed(TrashFailure.MOVE_FAILED)
            }
            if (outcome is RestoreOutcome.Restored) {
                done++
                bytes += record.sizeBytes
                // Committing it counted its size as freed files, or as moved (see commit, removeMoved); restoring takes it back.
                credits += RestoredCredit(record.source, record.sizeBytes, 1, record.trashedAtMillis)
                if (outcome.renamed) renamed++
            } else {
                failed++
            }
        }
        stats.recordRestored(credits)
        FileTrashOutcome(done, bytes, failed, renamed)
    } }

    /** Permanently deletes trashed files. Callers must have confirmed in-app. */
    suspend fun purge(records: List<FileTrashEntity>): FileTrashOutcome = mutex.withLock { purgeLocked(records) }

    private suspend fun purgeLocked(records: List<FileTrashEntity>): FileTrashOutcome = withContext(Dispatchers.IO) {
        var done = 0
        var bytes = 0L
        var failed = 0
        for (record in records) {
            val ok = try {
                when (record.backend) {
                    FileBackend.LOCAL -> local.purge(record)
                    FileBackend.DOCUMENT -> documents.purge(record)
                }
            } catch (_: Exception) {
                false
            }
            if (ok) {
                done++
                bytes += record.sizeBytes
            } else {
                failed++
            }
        }
        FileTrashOutcome(done, bytes, failed)
    }

    /** Purges everything trashed more than [RETENTION_DAYS] days ago. Run daily by [FileTrashPurgeWorker]. */
    suspend fun purgeExpired(): FileTrashOutcome = mutex.withLock {
        reconcileLocked()
        val cutoff = clock.millis() - RETENTION_DAYS * DAY_MILLIS
        purgeLocked(dao.allTrash().filter { it.state == TrashRecordState.TRASHED && it.trashedAtMillis < cutoff })
    }

    /** Settles moves interrupted by a crash in an earlier process (see [LocalFileTrash.reconcile]). */
    suspend fun reconcile() = mutex.withLock { reconcileLocked() }

    private suspend fun reconcileLocked() = withContext(Dispatchers.IO) {
        try {
            if (access.hasAllFilesAccess()) local.reconcile(startedBefore = processStartMillis)
        } catch (_: Exception) {
            // Retried next time.
        }
        documents.reconcile(startedBefore = processStartMillis)
    }

    /** Removes empty folders the user selected and confirmed. Returns how many were removed. */
    suspend fun removeEmptyFolders(folders: List<File>): Int = mutex.withLock {
        withContext(Dispatchers.IO) { folders.count { dir -> runCatching { emptyFolders.remove(dir) }.getOrDefault(false) } }
    }

    /** Mounted shared-storage volumes, e.g. /storage/emulated/0 and SD cards. */
    fun volumeRoots(): List<File> =
        context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty().mapNotNull { it.directory }

    private fun volumeRootOf(file: File): File? {
        val path = file.absoluteFile.toPath().normalize()
        return volumeRoots().filter { path.startsWith(it.toPath()) }.maxByOrNull { it.path.length }
    }

    /** Never touched: this app's private data and every app's Android/data and Android/obb. */
    private fun protectedRoots(): List<File> =
        listOf(context.dataDir) + volumeRoots().flatMap { listOf(File(it, "Android/data"), File(it, "Android/obb")) }

    companion object {
        const val RETENTION_DAYS = 30L
        private const val DAY_MILLIS = 86_400_000L
        private const val CHUNK = 400
    }
}
