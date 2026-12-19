package app.slidetodelete.data.files

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import androidx.room.withTransaction
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.FolderGrantRepository
import app.slidetodelete.data.access.FolderLabels
import app.slidetodelete.data.analysis.ContentHasher
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.StagedFileEntity
import app.slidetodelete.data.db.StagedFileTotal
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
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
import java.nio.file.Path
import java.time.Clock
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Which access a non-media scan used. */
enum class FileAccessMode { NONE, FOLDERS, ALL_FILES }

/** A downloads/documents scan. [copies] are confirmed by full content hash (copy to its original). */
data class DownloadsResult(
    val mode: FileAccessMode,
    val files: List<FileEntry>,
    val copies: List<Pair<FileEntry, FileEntry>>,
    val truncated: Boolean,
    val scannedAtMillis: Long,
)

/** Files of a downloads scan per category, largest first. Old downloads use [oldCutoffMillis]. */
fun DownloadsResult.byCategory(oldCutoffMillis: Long): Map<DownloadCategory, List<FileEntry>> {
    val bySize = compareByDescending<FileEntry> { it.sizeBytes }.thenBy { it.location }
    return mapOf(
        DownloadCategory.APK to files.filter { DownloadClassifier.isApk(it.name) }.sortedWith(bySize),
        DownloadCategory.COPY to copies.map { it.first }.sortedWith(bySize),
        DownloadCategory.LARGE to files.filter { DownloadClassifier.isLarge(it) }.sortedWith(bySize),
        DownloadCategory.OLD to files.filter { DownloadClassifier.isOld(it, oldCutoffMillis) }.sortedWith(bySize),
    )
}

data class EmptyFoldersResult(val folders: List<File>, val scannedAtMillis: Long)

data class FilesScanState(
    val scanningDownloads: Boolean = false,
    val scannedCount: Int = 0,
    val downloads: DownloadsResult? = null,
    val scanningEmptyFolders: Boolean = false,
    val emptyFolders: EmptyFoldersResult? = null,
)

/**
 * Scans non-media files (Tier 2 granted folders, or Download and Documents with Tier 3), finds empty folders
 * (Tier 3), and stages files for deletion. Results are kept in memory for the session; nothing here modifies
 * files (see `data/delete/FileDeletionEngine`).
 */
@Singleton
class FilesRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val access: AccessRepository,
    private val grants: FolderGrantRepository,
    private val clock: Clock,
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val dao = db.fileDao()
    private val mutex = Mutex()

    private val _state = MutableStateFlow(FilesScanState())
    val state: StateFlow<FilesScanState> = _state.asStateFlow()

    fun accessMode(): FileAccessMode = when {
        access.hasAllFilesAccess() -> FileAccessMode.ALL_FILES
        access.hasFolderGrants() -> FileAccessMode.FOLDERS
        else -> FileAccessMode.NONE
    }

    // --- Scans -------------------------------------------------------------------------------------

    suspend fun scanDownloads() = mutex.withLock {
        withContext(Dispatchers.IO) {
            val mode = accessMode()
            _state.update { it.copy(scanningDownloads = true, scannedCount = 0) }
            try {
                val files = ArrayList<FileEntry>()
                val onFile: (FileEntry) -> Unit = { entry ->
                    if (!DownloadClassifier.isPhotoOrVideo(entry.name, entry.mimeType)) files += entry
                    if (files.size % PROGRESS_STEP == 0) _state.update { it.copy(scannedCount = files.size) }
                }
                var truncated = false
                when (mode) {
                    FileAccessMode.ALL_FILES -> localRoots().forEach { root ->
                        currentCoroutineContext().ensureActive()
                        LocalFileWalker.walk(root, ::skipLocalDir, MAX_FILES - files.size) { path, attrs ->
                            onFile(localEntry(path, attrs.size(), attrs.lastModifiedTime().toMillis(), root))
                        }
                    }
                    FileAccessMode.FOLDERS -> grants.grants.value.forEach { grant ->
                        currentCoroutineContext().ensureActive()
                        truncated = truncated or walkTree(grant.treeUri.toUri(), MAX_FILES - files.size, onFile)
                    }
                    FileAccessMode.NONE -> Unit
                }
                if (files.size >= MAX_FILES) truncated = true
                val copies = confirmCopies(RedownloadMatcher.candidates(files))
                _state.update {
                    it.copy(downloads = DownloadsResult(mode, files, copies, truncated, clock.millis()), scannedCount = files.size)
                }
            } finally {
                _state.update { it.copy(scanningDownloads = false) }
            }
        }
    }

    /** Tier 3 only: top-most empty folders on the primary volume, standard folders excluded. */
    suspend fun scanEmptyFolders() = mutex.withLock {
        if (!access.hasAllFilesAccess()) return@withLock
        withContext(Dispatchers.IO) {
            _state.update { it.copy(scanningEmptyFolders = true) }
            try {
                val root = primaryRoot() ?: return@withContext
                val rootPath = root.toPath()
                val folders = LocalFileWalker.emptyFolders(
                    root,
                    skipDir = ::skipLocalDir,
                    isProtected = { dir -> dir.parent == rootPath && dir.fileName.toString().lowercase(Locale.ROOT) in STANDARD_DIRS },
                )
                _state.update { it.copy(emptyFolders = EmptyFoldersResult(folders, clock.millis())) }
            } finally {
                _state.update { it.copy(scanningEmptyFolders = false) }
            }
        }
    }

    /**
     * Every file the current access reaches, for the duplicate-file scan: all granted folders, or with all-files access
     * every mounted volume. Hidden folders (including the app trash) and Android/data and Android/obb are never
     * entered. Stops after [maxFiles]; returns true when it did.
     */
    suspend fun walkAll(maxFiles: Int, onFile: (FileEntry) -> Unit): Boolean = withContext(Dispatchers.IO) {
        var count = 0
        val counting: (FileEntry) -> Unit = { count++; onFile(it) }
        when (accessMode()) {
            FileAccessMode.ALL_FILES -> {
                val roots = context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty()
                    .filter { it.state == android.os.Environment.MEDIA_MOUNTED }
                    .mapNotNull { it.directory }
                for (root in roots) {
                    currentCoroutineContext().ensureActive()
                    if (count >= maxFiles) return@withContext true
                    LocalFileWalker.walk(root, ::skipLocalDir, maxFiles - count) { path, attrs ->
                        counting(localEntry(path, attrs.size(), attrs.lastModifiedTime().toMillis(), root, base = root.toPath()))
                    }
                }
                count >= maxFiles
            }
            FileAccessMode.FOLDERS -> {
                var truncated = false
                for (grant in grants.grants.value) {
                    currentCoroutineContext().ensureActive()
                    if (count >= maxFiles) return@withContext true
                    truncated = truncated or walkTree(grant.treeUri.toUri(), maxFiles - count, counting)
                }
                truncated
            }
            FileAccessMode.NONE -> false
        }
    }

    /** Forgets scan results that no longer match the files (after a commit, restore or removal). */
    fun invalidate(downloads: Boolean = true, emptyFolders: Boolean = true) = _state.update {
        it.copy(downloads = if (downloads) null else it.downloads, emptyFolders = if (emptyFolders) null else it.emptyFolders)
    }

    // --- Staging -----------------------------------------------------------------------------------

    fun observeStagedFiles(): Flow<List<StagedFileEntity>> = dao.observeStagedFiles()

    fun observeStagedTotal(): Flow<StagedFileTotal> = dao.observeStagedFileTotal()

    suspend fun stage(entries: Collection<FileEntry>, sourceKey: String): Int = db.withTransaction {
        val now = clock.millis()
        entries.chunked(CHUNK).forEach { chunk -> dao.upsertStagedFiles(chunk.map { it.toStaged(now, sourceKey) }) }
        entries.size
    }

    suspend fun unstage(locations: Collection<String>) = db.withTransaction {
        locations.chunked(CHUNK).forEach { dao.deleteStagedFiles(it) }
    }

    suspend fun restage(rows: Collection<StagedFileEntity>) = db.withTransaction {
        rows.chunked(CHUNK).forEach { dao.upsertStagedFiles(it) }
    }

    // --- Internals ---------------------------------------------------------------------------------

    private fun primaryRoot(): File? = context.getSystemService(StorageManager::class.java)?.primaryStorageVolume?.directory

    private fun localRoots(): List<File> = primaryRoot()?.let { root ->
        listOf(File(root, "Download"), File(root, "Documents")).filter { it.isDirectory }
    }.orEmpty()

    /** Never descend into app-private areas, the app trash or other hidden folders. */
    private fun skipLocalDir(dir: Path): Boolean {
        val name = dir.fileName?.toString() ?: return false
        if (name.startsWith('.')) return true
        val parent = dir.parent?.fileName?.toString()
        return parent.equals("Android", ignoreCase = true) && (name.equals("data", ignoreCase = true) || name.equals("obb", ignoreCase = true))
    }

    private fun localEntry(path: Path, size: Long, modified: Long, root: File, base: Path = root.parentFile?.toPath() ?: root.toPath()): FileEntry {
        val file = path.toFile()
        val name = file.name
        val parent = file.parentFile?.absolutePath.orEmpty()
        return FileEntry(
            location = file.absolutePath,
            backend = FileBackend.LOCAL,
            treeUri = null,
            parentLocation = parent,
            name = name,
            sizeBytes = size,
            modifiedMillis = modified,
            mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(DownloadClassifier.extension(name)),
            folder = runCatching { base.relativize(path.parent).toString() }.getOrDefault(parent),
        )
    }

    /**
     * Breadth-first walk of a granted tree with plain DocumentsContract child queries (much faster than
     * DocumentFile recursion). Skips the app trash and hidden folders. Returns true if [limit] was reached.
     */
    private suspend fun walkTree(tree: Uri, limit: Int, onFile: (FileEntry) -> Unit): Boolean {
        val rootId = try {
            DocumentsContract.getTreeDocumentId(tree)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val rootLabel = FolderLabels.label(rootId)
        val queue = ArrayDeque<Pair<String, String>>().apply { add(rootId to rootLabel) }
        var count = 0
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (parentId, label) = queue.removeFirst()
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
            try {
                resolver.query(children, PROJECTION, null, null, null)?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
                    val nameCol = c.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = c.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
                    val sizeCol = c.getColumnIndexOrThrow(Document.COLUMN_SIZE)
                    val modCol = c.getColumnIndexOrThrow(Document.COLUMN_LAST_MODIFIED)
                    while (c.moveToNext()) {
                        val id = c.getString(idCol) ?: continue
                        val name = c.getString(nameCol).orEmpty()
                        val mime = c.getString(mimeCol)
                        if (mime == Document.MIME_TYPE_DIR) {
                            if (!name.startsWith('.')) queue.add(id to "$label/$name")
                            continue
                        }
                        onFile(
                            FileEntry(
                                location = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                                backend = FileBackend.DOCUMENT,
                                treeUri = tree.toString(),
                                parentLocation = parentUri.toString(),
                                name = name,
                                sizeBytes = if (c.isNull(sizeCol)) 0L else c.getLong(sizeCol),
                                modifiedMillis = if (c.isNull(modCol)) 0L else c.getLong(modCol),
                                mimeType = mime,
                                folder = label,
                            ),
                        )
                        if (++count >= limit) return true
                    }
                }
            } catch (_: SecurityException) {
                return false
            } catch (_: IllegalArgumentException) {
                continue
            }
        }
        return false
    }

    /** Keeps only pairs whose full content hashes match. Unreadable files are dropped, never assumed equal. */
    private suspend fun confirmCopies(candidates: List<Pair<FileEntry, FileEntry>>): List<Pair<FileEntry, FileEntry>> {
        val cache = HashMap<String, String?>()
        val context = currentCoroutineContext()
        fun hashOf(entry: FileEntry): String? = cache.getOrPut(entry.location) {
            try {
                when (entry.backend) {
                    FileBackend.LOCAL -> FileInputStream(entry.location).use { ContentHasher.fullHash(it) { context.ensureActive() } }
                    FileBackend.DOCUMENT -> resolver.openInputStream(entry.location.toUri())?.use { ContentHasher.fullHash(it) { context.ensureActive() } }
                }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
        return candidates.filter { (copy, original) ->
            val a = hashOf(copy)
            a != null && a == hashOf(original)
        }
    }

    private companion object {
        const val MAX_FILES = 50_000
        const val PROGRESS_STEP = 200
        const val CHUNK = 400

        /** Top-level folders Android or apps expect to exist; never offered for removal. */
        val STANDARD_DIRS = setOf(
            "alarms", "android", "audiobooks", "dcim", "documents", "download", "movies", "music", "notifications",
            "pictures", "podcasts", "recordings", "ringtones",
        )

        val PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
    }
}
