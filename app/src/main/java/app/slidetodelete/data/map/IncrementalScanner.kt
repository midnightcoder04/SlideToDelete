package app.slidetodelete.data.map

import kotlinx.serialization.Serializable

/** A file as cached per folder. [mime] only where the source reports one (document trees). */
@Serializable
data class CachedFile(val name: String, val sizeBytes: Long, val modifiedMillis: Long, val mime: String? = null, val id: String? = null)

/** A sub-folder: its name and, for document trees, its document id. */
@Serializable
data class SubDir(val name: String, val id: String? = null)

/** One folder's direct contents at the time it was listed, keyed in the cache by its path. */
@Serializable
data class CachedDir(val modifiedMillis: Long, val files: List<CachedFile>, val subdirs: List<SubDir>)

/** Read access to a folder tree (java.nio paths, or a granted document tree). */
interface DirSource {
    /** The folder's own modification time, or null when unknown (then it is always listed again). */
    fun modified(path: String, id: String?): Long?

    /** The folder's direct contents, or null when it cannot be read. */
    fun list(path: String, id: String?): CachedDir?
}

data class ScanResult(
    /** Folder path to its contents; feed back as the next scan's cache. */
    val dirs: Map<String, CachedDir>,
    val listed: Int,
    val reused: Int,
)

/**
 * Walks a folder tree, re-listing only folders whose modification time changed since the cached scan. A folder's
 * mtime changes when entries are added, removed or renamed directly in it, so unchanged folders are reused with
 * their cached files and sub-folders without touching the disk beyond one stat. Files changed in place (same name,
 * new size) in an unchanged folder are not noticed until a full rescan (pass an empty cache). Pure.
 */
object IncrementalScanner {

    fun scan(
        rootPath: String,
        rootId: String?,
        source: DirSource,
        cache: Map<String, CachedDir>,
        isCancelled: () -> Boolean = { false },
        onProgress: (dirs: Int) -> Unit = {},
    ): ScanResult {
        val out = HashMap<String, CachedDir>()
        var listed = 0
        var reused = 0
        val stack = ArrayDeque<Pair<String, String?>>().apply { add(rootPath to rootId) }
        while (stack.isNotEmpty()) {
            if (isCancelled()) break
            val (path, id) = stack.removeLast()
            if (path in out) continue
            val modified = source.modified(path, id)
            val cached = cache[path]
            val dir = if (cached != null && modified != null && cached.modifiedMillis == modified) {
                reused++
                cached
            } else {
                listed++
                source.list(path, id) ?: continue
            }
            out[path] = dir
            for (sub in dir.subdirs) stack.add(join(path, sub.name) to sub.id)
            if ((listed + reused) % PROGRESS_EVERY == 0) onProgress(listed + reused)
        }
        onProgress(listed + reused)
        return ScanResult(out, listed, reused)
    }

    /** Every file of a scan as map files. Folder keys are map paths, so the scan root's key places the files. */
    fun files(result: ScanResult, ref: (dirPath: String, file: CachedFile) -> FileRef): List<MapFile> =
        result.dirs.flatMap { (dir, contents) ->
            contents.files.map { f -> MapFile(join(dir, f.name), f.sizeBytes, FileKinds.of(f.name, f.mime), ref(dir, f)) }
        }

    fun join(parent: String, name: String): String = if (parent.isEmpty()) name else "$parent/$name"

    private const val PROGRESS_EVERY = 50
}
