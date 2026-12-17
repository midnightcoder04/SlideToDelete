package app.slidetodelete.data.map

import kotlinx.serialization.Serializable

/** File type used for colouring and the by-type view. Stored by name in the scan cache; never rename. */
enum class FileKind { IMAGE, VIDEO, AUDIO, DOCUMENT, ARCHIVE, APK, OTHER }

object FileKinds {
    private val AUDIO = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "amr", "wma", "mid", "midi")
    private val DOCUMENT = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "txt", "rtf", "csv", "epub", "md", "json", "xml", "html", "htm")
    private val ARCHIVE = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst")
    private val IMAGE = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "dng", "raw", "avif", "svg")
    private val VIDEO = setOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v", "ts", "mts")

    fun of(name: String, mime: String?): FileKind {
        val m = mime?.lowercase()
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext == "apk" || ext == "apks" || ext == "xapk" || m == "application/vnd.android.package-archive" -> FileKind.APK
            m?.startsWith("image/") == true || ext in IMAGE -> FileKind.IMAGE
            m?.startsWith("video/") == true || ext in VIDEO -> FileKind.VIDEO
            m?.startsWith("audio/") == true || ext in AUDIO -> FileKind.AUDIO
            ext in ARCHIVE -> FileKind.ARCHIVE
            m?.startsWith("text/") == true || ext in DOCUMENT -> FileKind.DOCUMENT
            else -> FileKind.OTHER
        }
    }
}

/** How a mapped file can be acted on. */
@Serializable
sealed interface FileRef {
    /** In the media index: staged and browsed as media. */
    @Serializable
    data class Media(val id: Long) : FileRef

    /** Reached by path (all-files access). */
    @Serializable
    data class Local(val absolutePath: String, val modifiedMillis: Long) : FileRef

    /** Inside a folder granted through the system picker. */
    @Serializable
    data class Document(val uri: String, val treeUri: String, val parentUri: String, val modifiedMillis: Long, val mime: String?) : FileRef
}

/** One file in the map. [path] is relative to the storage root, e.g. "DCIM/Camera/IMG_1.jpg". */
data class MapFile(val path: String, val sizeBytes: Long, val kind: FileKind, val ref: FileRef) {
    val name: String get() = path.substringAfterLast('/')
    val folder: String get() = path.substringBeforeLast('/', "")
}

/**
 * A folder with everything below it aggregated. [children] are sub-folders, largest first; [ownBytes] are the
 * files directly in it; [largestFiles] are the biggest files anywhere below, largest first.
 */
data class StorageNode(
    val name: String,
    val path: String,
    val bytes: Long,
    val fileCount: Int,
    val ownBytes: Long,
    val byKind: Map<FileKind, Long>,
    val children: List<StorageNode>,
    val largestFiles: List<MapFile>,
) {
    val dominantKind: FileKind get() = byKind.maxByOrNull { it.value }?.key ?: FileKind.OTHER

    companion object {
        val Empty = StorageNode("", "", 0, 0, 0, emptyMap(), emptyList(), emptyList())
    }
}

/** Pure aggregation of a flat file list into a folder tree. */
object StorageTree {
    const val TOP_FILES = 25

    private class Builder(val name: String, val path: String) {
        var bytes = 0L
        var count = 0
        var ownBytes = 0L
        val byKind = HashMap<FileKind, Long>()
        val children = HashMap<String, Builder>()
        val top = ArrayList<MapFile>()
    }

    /** Builds the tree. Files with non-positive size count towards [StorageNode.fileCount] only. */
    fun build(files: Collection<MapFile>, topFiles: Int = TOP_FILES): StorageNode {
        val root = Builder("", "")
        for (file in files) {
            val size = file.sizeBytes.coerceAtLeast(0L)
            val segments = file.folder.split('/').filter { it.isNotEmpty() }
            var node = root
            add(node, file, size, topFiles)
            var path = ""
            for (segment in segments) {
                path = if (path.isEmpty()) segment else "$path/$segment"
                val current = path
                node = node.children.getOrPut(segment) { Builder(segment, current) }
                add(node, file, size, topFiles)
            }
            node.ownBytes += size
        }
        return freeze(root, topFiles)
    }

    private fun add(node: Builder, file: MapFile, size: Long, topFiles: Int) {
        node.bytes += size
        node.count++
        node.byKind.merge(file.kind, size, Long::plus)
        if (size > 0) {
            // Bounded insertion keeps the top list small without sorting everything at every level.
            if (node.top.size < topFiles || size > node.top.last().sizeBytes) {
                val at = node.top.binarySearch { other -> compareValues(size, other.sizeBytes) }.let { if (it < 0) -it - 1 else it }
                node.top.add(at, file)
                if (node.top.size > topFiles) node.top.removeAt(node.top.lastIndex)
            }
        }
    }

    private fun freeze(b: Builder, topFiles: Int): StorageNode = StorageNode(
        name = b.name,
        path = b.path,
        bytes = b.bytes,
        fileCount = b.count,
        ownBytes = b.ownBytes,
        byKind = b.byKind.toMap(),
        children = b.children.values.map { freeze(it, topFiles) }
            .sortedWith(compareByDescending<StorageNode> { it.bytes }.thenBy { it.name.lowercase() }),
        largestFiles = b.top.take(topFiles),
    )

    /** The node at [path] ("" for the root), or null. */
    fun find(root: StorageNode, path: String): StorageNode? {
        if (path.isEmpty()) return root
        var node = root
        for (segment in path.split('/')) node = node.children.firstOrNull { it.name == segment } ?: return null
        return node
    }

    /** Every file under [path] in [files] (prefix match on whole segments). */
    fun filesUnder(files: Collection<MapFile>, path: String): List<MapFile> =
        if (path.isEmpty()) files.toList() else files.filter { it.path.startsWith("$path/") }

    /**
     * Merges the media index with folder scans so nothing is counted twice: a media file is dropped when a scan found
     * the same path, or when it lies under a scanned folder (that scan is the complete picture of the folder). Media
     * a whole-storage scan did not find (e.g. on an SD card) is kept.
     */
    fun merge(mediaIndex: List<MapFile>, scanned: List<MapFile>, scannedRoots: List<String>): List<MapFile> {
        val roots = scannedRoots.map { it.trim('/') }.filter { it.isNotEmpty() }
        val scannedPaths = scanned.mapTo(HashSet()) { it.path.lowercase() }
        val kept = mediaIndex.filter { file ->
            file.path.lowercase() !in scannedPaths && roots.none { root -> file.path.startsWith("$root/", ignoreCase = true) }
        }
        return kept + scanned
    }
}
