package app.slidetodelete.data.map

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.util.AtomicFile
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import androidx.room.withTransaction
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.apps.AppStorageMath
import app.slidetodelete.data.apps.AppsRepository
import app.slidetodelete.data.access.FolderGrantRepository
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.FileBackend
import app.slidetodelete.data.db.StagedDeletionEntity
import app.slidetodelete.data.files.APP_TRASH_DIR_NAME
import app.slidetodelete.data.files.DownloadClassifier
import app.slidetodelete.data.files.FileEntry
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.protect.StageOutcome
import app.slidetodelete.data.storage.DeviceStorageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** What the map can see. */
enum class MapCoverage {
    /** Photos and videos from the media index only. */
    MEDIA,

    /** The media index plus folders granted through the system picker. */
    MEDIA_AND_FOLDERS,

    /** The whole shared storage (all-files access, `full` flavor only). */
    ALL_FILES,
}

/** Device totals around what the map shows. Every part is labelled for what it is; nothing is guessed. */
data class StorageTotals(
    val totalBytes: Long,
    val usedBytes: Long,
    val mappedBytes: Long,
    /**
     * Launchable apps' code and data (needs usage access), counted once per UID and never more than
     * [usedBytes] - [mappedBytes] (see AppStorageMath); null when Android would not say.
     */
    val appsBytes: Long?,
) {
    /** Used space the map does not account for: system, apps (when unknown) and files the app cannot see. */
    val otherBytes: Long get() = (usedBytes - mappedBytes - (appsBytes ?: 0L)).coerceAtLeast(0L)
}

data class MapState(
    val scanning: Boolean = false,
    val scannedFolders: Int = 0,
    val root: StorageNode? = null,
    val files: List<MapFile> = emptyList(),
    val coverage: MapCoverage = MapCoverage.MEDIA,
    val totals: StorageTotals? = null,
    val scannedAtMillis: Long? = null,
)

/**
 * The storage map: builds a folder tree from the media index (always), granted folders (Tier 2) and, with all-files
 * access (Tier 3, `full` flavor only), the whole shared storage. Folder scans are incremental (see
 * [IncrementalScanner]) and cached on disk, so reopening shows the last map at once while a refresh runs in the
 * background. Read-only towards files; staging goes through the existing staging tables.
 */
@Singleton
class StorageMapRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val access: AccessRepository,
    private val grants: FolderGrantRepository,
    private val storage: DeviceStorageRepository,
    private val filesRepository: FilesRepository,
    private val apps: AppsRepository,
    private val clock: Clock,
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var scanJob: Job? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val cacheFile: AtomicFile by lazy { AtomicFile(File(context.filesDir, CACHE_FILE)) }

    @Serializable
    private data class DiskCache(val version: Int = CACHE_VERSION, val scans: Map<String, Map<String, CachedDir>> = emptyMap(), val scannedAtMillis: Long = 0)

    private var cache: DiskCache? = null

    private val _state = MutableStateFlow(MapState())
    val state: StateFlow<MapState> = _state.asStateFlow()

    fun coverage(): MapCoverage = when {
        access.hasAllFilesAccess() -> MapCoverage.ALL_FILES
        access.hasFolderGrants() -> MapCoverage.MEDIA_AND_FOLDERS
        else -> MapCoverage.MEDIA
    }

    /**
     * Shows the cached map at once (first call), then refreshes in the background. [full] ignores the folder cache
     * and lists everything again (catches files changed in place).
     */
    fun refresh(full: Boolean = false) {
        if (scanJob?.isActive == true) return
        scanJob = scope.launch { mutex.withLock { scan(full) } }
    }

    fun cancel() {
        scanJob?.cancel()
    }

    private suspend fun scan(full: Boolean) {
        val coverage = coverage()
        val previous = cache ?: readCache().also { cache = it }
        val media = mediaFiles()
        if (_state.value.root == null) {
            // Instant first paint from the cached folder scans plus the current index.
            publish(coverage, mergeScans(coverage, media, previous.scans), previous.scannedAtMillis.takeIf { it > 0 }, scanning = true)
        } else {
            _state.update { it.copy(scanning = true, scannedFolders = 0) }
        }
        try {
            val scans = HashMap<String, Map<String, CachedDir>>()
            var progressBase = 0
            for ((key, root) in scanRoots(coverage)) {
                currentCoroutineContext().ensureActive()
                val result = IncrementalScanner.scan(
                    rootPath = root.mapPath,
                    rootId = root.rootId,
                    source = root.source,
                    cache = if (full) emptyMap() else previous.scans[key].orEmpty(),
                    isCancelled = { scanJob?.isActive == false },
                    onProgress = { n -> _state.update { it.copy(scannedFolders = progressBase + n) } },
                )
                progressBase += result.dirs.size
                scans[key] = result.dirs
            }
            val now = clock.millis()
            val updated = DiskCache(scans = scans, scannedAtMillis = now)
            cache = updated
            writeCache(updated)
            publish(coverage, mergeScans(coverage, media, scans), now, scanning = false)
        } finally {
            _state.update { it.copy(scanning = false) }
        }
    }

    private suspend fun publish(coverage: MapCoverage, files: List<MapFile>, scannedAt: Long?, scanning: Boolean) {
        val root = StorageTree.build(files)
        val totals = totals(root.bytes)
        _state.update { it.copy(root = root, files = files, coverage = coverage, totals = totals, scannedAtMillis = scannedAt, scanning = scanning) }
    }

    // --- Sources ---------------------------------------------------------------------------------------

    private class ScanRoot(val mapPath: String, val rootId: String?, val source: DirSource)

    /** Scan key (stable across runs) to root. */
    private fun scanRoots(coverage: MapCoverage): Map<String, ScanRoot> = when (coverage) {
        MapCoverage.ALL_FILES -> primaryRoot()?.let { mapOf(KEY_LOCAL to ScanRoot("", null, LocalDirSource(it))) }.orEmpty()
        MapCoverage.MEDIA_AND_FOLDERS -> grants.grants.value.mapNotNull { grant ->
            val tree = grant.treeUri.toUri()
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return@mapNotNull null
            grant.treeUri to ScanRoot(grant.label, rootId, DocumentDirSource(resolver, tree))
        }.toMap()
        MapCoverage.MEDIA -> emptyMap()
    }

    private fun mergeScans(coverage: MapCoverage, media: List<MediaFileRow>, scans: Map<String, Map<String, CachedDir>>): List<MapFile> {
        val roots = scanRoots(coverage)
        val scanned = ArrayList<MapFile>()
        val mediaByPath = if (coverage == MapCoverage.ALL_FILES) media.associateBy { it.file.path.lowercase() } else emptyMap()
        for ((key, root) in roots) {
            val dirs = scans[key] ?: continue
            val result = ScanResult(dirs, 0, 0)
            val dirIds = HashMap<String, String?>().apply {
                put(root.mapPath, root.rootId)
                dirs.forEach { (path, dir) -> dir.subdirs.forEach { put(IncrementalScanner.join(path, it.name), it.id) } }
            }
            scanned += IncrementalScanner.files(result) { dir, f ->
                when (val source = root.source) {
                    is LocalDirSource -> {
                        val rel = IncrementalScanner.join(dir, f.name)
                        mediaByPath[rel.lowercase()]?.let { FileRef.Media(it.id) }
                            ?: FileRef.Local(File(source.root, rel).absolutePath, f.modifiedMillis)
                    }
                    is DocumentDirSource -> FileRef.Document(
                        uri = DocumentsContract.buildDocumentUriUsingTree(source.tree, f.id.orEmpty()).toString(),
                        treeUri = source.tree.toString(),
                        parentUri = DocumentsContract.buildDocumentUriUsingTree(source.tree, dirIds[dir] ?: root.rootId.orEmpty()).toString(),
                        modifiedMillis = f.modifiedMillis,
                        mime = f.mime,
                    )
                    else -> FileRef.Local(rel(dir, f), f.modifiedMillis)
                }
            }
        }
        return StorageTree.merge(media.map { it.file }, scanned, roots.values.map { it.mapPath })
    }

    private fun rel(dir: String, f: CachedFile) = IncrementalScanner.join(dir, f.name)

    private data class MediaFileRow(val id: Long, val file: MapFile)

    private suspend fun mediaFiles(): List<MediaFileRow> = db.mediaDao().getAll().map { m ->
        val folder = m.relativePath?.trim('/').orEmpty()
        val path = IncrementalScanner.join(folder, m.displayName)
        val kind = when (m.mediaType) {
            MediaType.IMAGE -> FileKind.IMAGE
            MediaType.VIDEO -> FileKind.VIDEO
            MediaType.AUDIO -> FileKind.AUDIO
        }
        MediaFileRow(m.id, MapFile(path, m.sizeBytes, kind, FileRef.Media(m.id)))
    }

    private suspend fun totals(mappedBytes: Long): StorageTotals {
        val device = storage.read()
        // Per-UID app stats, not queryStatsForUser: the user-level dataBytes includes all of shared storage, which the
        // map already shows as files (that double count reported more "apps" than the whole disk).
        val raw = apps.appStorageByUid()?.let(AppStorageMath::appsBytes)
        return StorageTotals(device.totalBytes, device.usedBytes, mappedBytes, AppStorageMath.clampedApps(raw, device.usedBytes, mappedBytes))
    }

    private fun primaryRoot(): File? = context.getSystemService(StorageManager::class.java)?.primaryStorageVolume?.directory

    // --- Actions -----------------------------------------------------------------------------------------

    /** Stores the media under [path] as an id-set and returns its key for a Browse `smartSet` filter. */
    suspend fun browseSet(path: String): String {
        val ids = StorageTree.filesUnder(_state.value.files, path).mapNotNull { (it.ref as? FileRef.Media)?.id }
        db.analysisDao().replaceSet(SELECTION_SET, ids)
        return SELECTION_SET
    }

    /** True when [file] can be staged: media through the index, other files through the app trash. */
    fun stageable(file: MapFile): Boolean = when (val ref = file.ref) {
        is FileRef.Media -> true
        // Photos and videos found by path but missing from the index are left alone: media goes through MediaStore.
        is FileRef.Local -> !DownloadClassifier.isPhotoOrVideo(file.name, null) && !inTrash(file.path)
        is FileRef.Document -> !DownloadClassifier.isPhotoOrVideo(file.name, ref.mime) && !inTrash(file.path)
    }

    /**
     * Stages [files] for deletion through the existing staging tables. Protected media (favourites, protected albums)
     * is skipped and counted.
     */
    suspend fun stage(files: List<MapFile>): StageOutcome {
        val ok = files.filter(::stageable)
        val mediaIds = ok.mapNotNull { (it.ref as? FileRef.Media)?.id }.distinct()
        var protectedCount = 0
        var mediaStaged = 0
        if (mediaIds.isNotEmpty()) {
            val now = clock.millis()
            val browseDao = db.browseDao()
            db.withTransaction {
                mediaIds.chunked(CHUNK).forEach { chunk ->
                    val present = browseDao.indexedIds(chunk)
                    val protectedIds = browseDao.protectedIds(present).toSet()
                    val allowed = present.filter { it !in protectedIds }
                    protectedCount += protectedIds.size
                    mediaStaged += allowed.size
                    browseDao.deleteKeeps(allowed)
                    browseDao.insertStagedIfAbsent(allowed.map { StagedDeletionEntity(it, now, SOURCE_KEY) })
                }
            }
        }
        val entries = ok.mapNotNull { f ->
            when (val ref = f.ref) {
                is FileRef.Local -> FileEntry(
                    location = ref.absolutePath,
                    backend = FileBackend.LOCAL,
                    treeUri = null,
                    parentLocation = File(ref.absolutePath).parent.orEmpty(),
                    name = f.name,
                    sizeBytes = f.sizeBytes,
                    modifiedMillis = ref.modifiedMillis,
                    mimeType = null,
                    folder = f.folder,
                )
                is FileRef.Document -> FileEntry(
                    location = ref.uri,
                    backend = FileBackend.DOCUMENT,
                    treeUri = ref.treeUri,
                    parentLocation = ref.parentUri,
                    name = f.name,
                    sizeBytes = f.sizeBytes,
                    modifiedMillis = ref.modifiedMillis,
                    mimeType = ref.mime,
                    folder = f.folder,
                )
                is FileRef.Media -> null
            }
        }
        if (entries.isNotEmpty()) filesRepository.stage(entries, SOURCE_KEY)
        return StageOutcome(mediaStaged + entries.size, protectedCount)
    }

    private fun inTrash(path: String) = path.split('/').any { it.equals(APP_TRASH_DIR_NAME, ignoreCase = true) }

    /**
     * "Reset all app data": drops the in-memory map and overwrites the folder-size cache (app-private) with an empty
     * one. Never touches user files.
     */
    suspend fun forget() {
        scanJob?.cancel()
        mutex.withLock {
            cache = null
            _state.value = MapState()
            writeCache(DiskCache())
        }
    }

    // --- Disk cache --------------------------------------------------------------------------------------

    private suspend fun readCache(): DiskCache = withContext(Dispatchers.IO) {
        try {
            if (!cacheFile.baseFile.exists()) return@withContext DiskCache()
            val text = cacheFile.readFully().toString(Charsets.UTF_8)
            json.decodeFromString(DiskCache.serializer(), text).takeIf { it.version == CACHE_VERSION } ?: DiskCache()
        } catch (_: IOException) {
            DiskCache()
        } catch (_: IllegalArgumentException) {
            DiskCache() // Corrupt or from another version: rescan.
        }
    }

    /** Written through AtomicFile, so a crash mid-write leaves the previous cache intact. */
    private suspend fun writeCache(value: DiskCache) = withContext(Dispatchers.IO) {
        val stream = try {
            cacheFile.startWrite()
        } catch (_: IOException) {
            return@withContext // Next open rescans.
        }
        try {
            stream.write(json.encodeToString(DiskCache.serializer(), value).toByteArray(Charsets.UTF_8))
            cacheFile.finishWrite(stream)
        } catch (_: IOException) {
            // The previous cache stays in place; the half-written new file is overwritten by the next write.
            runCatching { stream.close() }
        }
    }

    companion object {
        /** Prefix of map id-sets in smart_set_member. */
        const val SET_PREFIX = "map:"
        const val SELECTION_SET = "map:selection"
        const val SOURCE_KEY = "map"
        private const val KEY_LOCAL = "local"
        private const val CACHE_FILE = "storage_map_cache.json"
        private const val CACHE_VERSION = 1
        private const val CHUNK = 400
    }
}

/**
 * A java.nio folder tree (all-files access). Never follows symbolic links; skips Android/data and Android/obb, which
 * apps cannot read on Android 11+.
 */
class LocalDirSource(val root: File) : DirSource {
    private fun file(path: String) = if (path.isEmpty()) root else File(root, path)

    override fun modified(path: String, id: String?): Long? = try {
        Files.getLastModifiedTime(file(path).toPath(), LinkOption.NOFOLLOW_LINKS).toMillis()
    } catch (_: IOException) {
        null
    }

    override fun list(path: String, id: String?): CachedDir? {
        val dir = file(path).toPath()
        val files = ArrayList<CachedFile>()
        val subdirs = ArrayList<SubDir>()
        return try {
            val modified = Files.getLastModifiedTime(dir, LinkOption.NOFOLLOW_LINKS).toMillis()
            Files.newDirectoryStream(dir).use { stream ->
                for (entry in stream) {
                    val attrs = try {
                        Files.readAttributes(entry, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    } catch (_: IOException) {
                        continue
                    }
                    val name = entry.fileName?.toString() ?: continue
                    when {
                        attrs.isSymbolicLink -> Unit
                        attrs.isDirectory -> if (!skip(path, name)) subdirs += SubDir(name)
                        attrs.isRegularFile -> files += CachedFile(name, attrs.size(), attrs.lastModifiedTime().toMillis())
                    }
                }
            }
            CachedDir(modified, files, subdirs)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun skip(parent: String, name: String): Boolean =
        parent.equals("Android", ignoreCase = true) && (name.equals("data", ignoreCase = true) || name.equals("obb", ignoreCase = true))
}

/** A granted document tree (Tier 2), listed with plain DocumentsContract queries. */
class DocumentDirSource(private val resolver: ContentResolver, val tree: Uri) : DirSource {

    override fun modified(path: String, id: String?): Long? {
        id ?: return null
        return try {
            resolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, id), arrayOf(Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0 } else null
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun list(path: String, id: String?): CachedDir? {
        id ?: return null
        val files = ArrayList<CachedFile>()
        val subdirs = ArrayList<SubDir>()
        return try {
            resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), PROJECTION, null, null, null)?.use { c ->
                val idCol = c.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
                val nameCol = c.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
                val mimeCol = c.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
                val sizeCol = c.getColumnIndexOrThrow(Document.COLUMN_SIZE)
                val modCol = c.getColumnIndexOrThrow(Document.COLUMN_LAST_MODIFIED)
                while (c.moveToNext()) {
                    val docId = c.getString(idCol) ?: continue
                    val name = c.getString(nameCol).orEmpty()
                    val mime = c.getString(mimeCol)
                    if (mime == Document.MIME_TYPE_DIR) {
                        subdirs += SubDir(name, docId)
                    } else {
                        files += CachedFile(
                            name = name,
                            sizeBytes = if (c.isNull(sizeCol)) 0L else c.getLong(sizeCol),
                            modifiedMillis = if (c.isNull(modCol)) 0L else c.getLong(modCol),
                            mime = mime,
                            id = docId,
                        )
                    }
                }
            }
            CachedDir(modified(path, id) ?: 0L, files, subdirs)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        val PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
    }
}
