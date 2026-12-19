package app.slidetodelete.data.dupfiles

import android.content.ContentResolver
import android.content.Context
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import androidx.core.net.toUri
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.analysis.ByteSource
import app.slidetodelete.data.analysis.ContentHasher
import app.slidetodelete.data.analysis.HashRead
import app.slidetodelete.data.analysis.MediaContentReader
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.FileHashEntity
import app.slidetodelete.data.files.FileAccessMode
import app.slidetodelete.data.files.FileEntry
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.move.MovePaths
import app.slidetodelete.data.move.VolumeRules
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

enum class DupPhase { LISTING, HASHING }

data class DuplicateFilesResult(
    val mode: FileAccessMode,
    val groups: List<DuplicateFileGroup>,
    val scannedFiles: Int,
    val truncated: Boolean,
    /** Library media of a matching size that could not be read as originals (no ACCESS_MEDIA_LOCATION). */
    val mediaUnchecked: Int,
    val scannedAtMillis: Long,
)

data class DuplicateFilesState(
    val running: Boolean = false,
    val phase: DupPhase = DupPhase.LISTING,
    val done: Int = 0,
    val total: Int = 0,
    val result: DuplicateFilesResult? = null,
)

/**
 * "Duplicate files": lists every file the current access reaches, drops small, hidden and indexed-media files (see
 * [DuplicateFileRules]), then groups by size, partial hash and full hash. Hashes are cached in `file_hash` per file
 * identity, size and date, so an unchanged file is never read twice. Read-only: selected copies are staged and removed
 * from Review through `data/delete`.
 */
@Singleton
class DuplicateFilesRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val files: FilesRepository,
    private val reader: MediaContentReader,
    private val access: AccessRepository,
    private val clock: Clock,
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val dao = db.fileHashDao()
    private val mutex = Mutex()

    private val _state = MutableStateFlow(DuplicateFilesState())
    val state: StateFlow<DuplicateFilesState> = _state.asStateFlow()

    fun accessMode(): FileAccessMode = files.accessMode()

    /** Forgets the result (after files were staged and removed, or access changed). */
    fun invalidate() = _state.update { it.copy(result = null) }

    /** Drops the given members from the shown result (they were staged). */
    fun forget(keys: Set<String>) = _state.update { s ->
        val r = s.result ?: return@update s
        val groups = r.groups.mapNotNull { g ->
            val left = g.members.filter { it.key !in keys }
            if (left.size < 2 || left.none { !it.inLibrary }) null else g.copy(members = left, defaultKeeper = DuplicateFileRules.keeper(left))
        }
        s.copy(result = r.copy(groups = groups))
    }

    suspend fun scan() = mutex.withLock {
        withContext(Dispatchers.IO) {
            _state.update { it.copy(running = true, phase = DupPhase.LISTING, done = 0, total = 0) }
            try {
                val result = runScan()
                _state.update { it.copy(result = result) }
            } finally {
                _state.update { it.copy(running = false) }
            }
        }
    }

    private suspend fun runScan(): DuplicateFilesResult {
        val mode = files.accessMode()
        val library = dao.libraryMedia(DuplicateFileRules.MIN_BYTES).map {
            LibraryMedia(it.id, it.uri, it.displayName, it.relativePath, it.sizeBytes, it.dateModifiedSeconds * 1000)
        }
        val libraryKeys = library.mapTo(HashSet()) { DuplicateFileRules.libraryKey(it.relativePath, it.name) }
        val libraryBySize = library.groupBy { it.sizeBytes }

        // 1. List.
        val candidates = ArrayList<DupMember>()
        var listed = 0
        val truncated = files.walkAll(DuplicateFileRules.MAX_FILES) { entry ->
            listed++
            if (listed % PROGRESS_STEP == 0) _state.update { it.copy(done = listed) }
            if (!DuplicateFileRules.eligibleSize(entry.sizeBytes)) return@walkAll
            val relative = relativeFolder(entry)
            if (DuplicateFileRules.isExcluded(relative ?: entry.folder)) return@walkAll
            if (relative != null && DuplicateFileRules.libraryKey(relative, entry.name) in libraryKeys) return@walkAll
            candidates += DupMember(entry.location, entry.name, entry.folder, entry.sizeBytes, entry.modifiedMillis, file = entry)
        }

        // 2. Library media of a size some candidate has (cross-kind copies), only when originals are readable.
        val sizes = candidates.groupingBy { it.sizeBytes }.eachCount()
        val originals = access.hasOriginalMediaAccess()
        var mediaUnchecked = 0
        val mediaMembers = sizes.keys.flatMap { size -> libraryBySize[size].orEmpty() }.mapNotNull { m ->
            if (!originals) {
                mediaUnchecked++
                null
            } else {
                DupMember(DuplicateFileRules.mediaKey(m.id), m.name, m.relativePath.orEmpty().trimEnd('/'), m.sizeBytes, m.modifiedMillis, mediaId = m.id, mediaUri = m.uri)
            }
        }
        val members = candidates + mediaMembers

        // 3. Hash in two rounds, reusing the cache.
        val cache = dao.all().associateByTo(HashMap()) { it.location }
        val fresh = HashMap<String, FileHashEntity>()
        fun row(m: DupMember): FileHashEntity? =
            fresh[m.key] ?: cache[m.key]?.takeIf { DuplicateFileRules.cacheValid(it, m.sizeBytes, m.modifiedMillis) }
        fun entries() = DuplicateFileRules.entries(members, { row(it)?.partialHash }, { row(it)?.fullHash }, { row(it)?.hashFailed == true })

        val needPartial = DuplicateFileRules.needingPartial(entries()).map { members[it.toInt()] }
        val ctx = currentCoroutineContext()
        val needFullEstimate = needPartial.size
        _state.update { it.copy(phase = DupPhase.HASHING, done = 0, total = needFullEstimate) }
        needPartial.forEachIndexed { i, m ->
            ctx.ensureActive()
            val read = hash(m, full = false) { ctx.ensureActive() }
            store(fresh, m, read, row(m), full = false)
            _state.update { it.copy(done = i + 1) }
        }
        val needFull = DuplicateFileRules.needingFull(entries()).map { members[it.toInt()] }
        _state.update { it.copy(done = 0, total = needFull.size) }
        needFull.forEachIndexed { i, m ->
            ctx.ensureActive()
            val read = hash(m, full = true) { ctx.ensureActive() }
            store(fresh, m, read, row(m), full = true)
            _state.update { it.copy(done = i + 1) }
            if (fresh.size >= FLUSH) flush(fresh, cache)
        }
        flush(fresh, cache)

        // 4. Prune cache rows of files that are gone (only after a complete listing).
        if (!truncated) {
            val seen = members.mapTo(HashSet()) { it.key }
            val libraryIds = library.mapTo(HashSet()) { it.id }
            val stale = cache.keys.filter { key ->
                if (key.startsWith("media:")) key.removePrefix("media:").toLongOrNull()?.let { it !in libraryIds } ?: true else key !in seen
            }
            stale.chunked(CHUNK).forEach { dao.delete(it) }
        }

        val finalEntries = entries()
        val groups = DuplicateFileRules.groups(members, finalEntries) { row(it)?.fullHash.orEmpty() }
        return DuplicateFilesResult(mode, groups, listed, truncated, mediaUnchecked, clock.millis())
    }

    private suspend fun flush(fresh: HashMap<String, FileHashEntity>, cache: HashMap<String, FileHashEntity>) {
        if (fresh.isEmpty()) return
        fresh.values.chunked(CHUNK).forEach { dao.upsert(it) }
        cache.putAll(fresh)
        fresh.clear()
    }

    private fun store(fresh: HashMap<String, FileHashEntity>, m: DupMember, read: HashRead, previous: FileHashEntity?, full: Boolean) {
        val base = previous ?: FileHashEntity(m.key, m.sizeBytes, m.modifiedMillis, updatedAtMillis = clock.millis())
        when (read) {
            is HashRead.Hashed -> fresh[m.key] = if (full) base.copy(fullHash = read.hash, updatedAtMillis = clock.millis())
            else base.copy(partialHash = read.hash, updatedAtMillis = clock.millis())
            HashRead.Failed -> fresh[m.key] = base.copy(hashFailed = true, updatedAtMillis = clock.millis())
            // Withheld original: not cached, retried when access exists.
            HashRead.OriginalUnavailable -> Unit
        }
    }

    private fun hash(m: DupMember, full: Boolean, checkCancelled: () -> Unit): HashRead {
        m.mediaUri?.let { uri -> return if (full) reader.fullHash(uri, checkCancelled) else reader.partialHash(uri) }
        val file = m.file ?: return HashRead.Failed
        return try {
            when (file.backend) {
                FileBackend.LOCAL -> FileInputStream(file.location).use { hashStream(it, full, checkCancelled) }
                FileBackend.DOCUMENT -> resolver.openFileDescriptor(file.location.toUri(), "r")?.use { pfd ->
                    FileInputStream(pfd.fileDescriptor).use { hashStream(it, full, checkCancelled) }
                } ?: HashRead.Failed
            }
        } catch (_: IOException) {
            HashRead.Failed
        } catch (_: SecurityException) {
            HashRead.Failed
        } catch (_: IllegalArgumentException) {
            HashRead.Failed
        }
    }

    private fun hashStream(stream: FileInputStream, full: Boolean, checkCancelled: () -> Unit): HashRead {
        val channel = stream.channel
        val source = object : ByteSource {
            override val size: Long = channel.size()
            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int =
                channel.read(ByteBuffer.wrap(buffer, offset, length), position)
        }
        return HashRead.Hashed(if (full) ContentHasher.fullHash(source, checkCancelled) else ContentHasher.partialHash(source))
    }

    /** The folder of [entry] relative to its volume (matches `media_item.relative_path`), or null when unknown. */
    private fun relativeFolder(entry: FileEntry): String? = when (entry.backend) {
        FileBackend.LOCAL -> {
            val volume = context.getSystemService(StorageManager::class.java)?.getStorageVolume(File(entry.location))
            volume?.directory?.path?.let { MovePaths.relativeFolderOfPath(entry.location, it) }
        }
        FileBackend.DOCUMENT -> {
            val uri = entry.location.toUri()
            if (uri.authority == VolumeRules.EXTERNAL_STORAGE_AUTHORITY) {
                runCatching { MovePaths.relativeFolderOfDocId(DocumentsContract.getDocumentId(uri)) }.getOrNull()
            } else {
                null
            }
        }
    }

    private companion object {
        const val PROGRESS_STEP = 250
        const val CHUNK = 400
        const val FLUSH = 200
    }
}
