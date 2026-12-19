package app.slidetodelete.data.move

import java.util.Locale

/** Queue mode of the move worker, persisted in [MoveStore]. */
enum class MoveQueueMode { ACTIVE, PAUSED, CANCELLING }

/** Why the queue stopped by itself (shown on the Moves screen). Persisted by name. */
enum class MovePauseReason {
    /** The user pressed pause. */
    USER,

    /** No destination chosen (or it was cleared). */
    NO_DESTINATION,

    /** The card or drive was removed, or the folder permission was revoked. */
    DESTINATION_UNAVAILABLE,

    /** Not enough free space at the destination for the next file. */
    NO_SPACE,
}

/**
 * Where moved files go: `<destination>/SlideToDelete/<original relative folder>/<name>`. Folder names are made safe for
 * the FAT/exFAT file systems SD cards and USB drives use; `.` and `..` can never climb out of the top folder.
 */
object MovePaths {
    const val TOP_FOLDER = "SlideToDelete"

    private val INVALID = Regex("""[\\:*?"<>|\u0000-\u001f]""")

    /** Folder segments under the destination for a file whose folder is [relativePath] (e.g. `DCIM/Camera/`). */
    fun segments(relativePath: String?): List<String> =
        listOf(TOP_FOLDER) + relativePath.orEmpty().split('/')
            .map { it.replace(INVALID, "_").trim().trimEnd('.') }
            .filter { it.isNotEmpty() && it != "." && it != ".." }

    /** A file name safe for FAT/exFAT; never empty. */
    fun safeName(name: String): String = name.replace(INVALID, "_").replace('/', '_').trim().ifEmpty { "file" }

    /** The folder relative to its volume for a document id such as `1A2B-3C4D:Download/a/b.pdf` -> `Download/a/`. */
    fun relativeFolderOfDocId(documentId: String): String {
        val path = documentId.substringAfter(':', "").trim('/')
        val folder = path.substringBeforeLast('/', "")
        return if (folder.isEmpty()) "" else "$folder/"
    }

    /** The folder of [path] relative to [volumeRoot], e.g. `/storage/emulated/0/Download/a.pdf` -> `Download/`. */
    fun relativeFolderOfPath(path: String, volumeRoot: String): String {
        val root = volumeRoot.trimEnd('/')
        if (!path.startsWith("$root/")) return ""
        val rest = path.removePrefix("$root/")
        val folder = rest.substringBeforeLast('/', "")
        return if (folder.isEmpty()) "" else "$folder/"
    }
}

/** Names used at the destination. */
object MoveNaming {
    /** The temporary name of item [id] while it is copied. Deterministic, so a crash can always find and remove it. */
    fun tempName(id: Long): String = ".slidetodelete-move-$id.tmp"

    /** "a.pdf", then "a (1).pdf", "a (2).pdf", ... */
    fun candidate(name: String, n: Int): String {
        if (n == 0) return name
        val dot = name.lastIndexOf('.')
        val (stem, ext) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        return "$stem ($n)$ext"
    }
}

/** Whether a picked folder may be the move destination. */
enum class DestinationVerdict {
    OK,

    /** Not the system's storage provider: a cloud drive or another app's provider, which is not offline storage. */
    NOT_LOCAL_STORAGE,

    /** The phone's own storage: moving there frees nothing. */
    PHONE_STORAGE,

    /** An SD card or drive that is not mounted right now. */
    NOT_MOUNTED,
}

/**
 * Volume rules. Only folders served by the platform's external-storage provider are accepted (internal storage, SD
 * cards and USB drives all appear there; cloud drives never do), and never on the phone's own ("primary") storage.
 * Volume ids compare case-insensitively: document ids use `1A2B-3C4D`, MediaStore volume names `1a2b-3c4d`.
 */
object VolumeRules {
    const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    const val PRIMARY = "primary"

    /** "primary" for the phone's own storage (MediaStore `external_primary`, document id `primary`), else the UUID. */
    fun normalize(volume: String?): String? {
        val v = volume?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        return if (v == PRIMARY || v == "external_primary" || v == "external") PRIMARY else v
    }

    /** The volume of an external-storage document id (`primary:DCIM` -> `primary`). */
    fun volumeOfDocId(documentId: String): String? = normalize(documentId.substringBefore(':', ""))

    fun checkDestination(authority: String?, treeDocumentId: String?, mountedVolumes: Set<String>): DestinationVerdict {
        if (authority != EXTERNAL_STORAGE_AUTHORITY || treeDocumentId == null) return DestinationVerdict.NOT_LOCAL_STORAGE
        val volume = volumeOfDocId(treeDocumentId) ?: return DestinationVerdict.NOT_LOCAL_STORAGE
        if (volume == PRIMARY) return DestinationVerdict.PHONE_STORAGE
        return if (volume in mountedVolumes.mapNotNullTo(HashSet(), ::normalize)) DestinationVerdict.OK else DestinationVerdict.NOT_MOUNTED
    }

    /** True when a file on [sourceVolume] would stay on the same storage. Unknown sources are assumed not to. */
    fun sameVolume(sourceVolume: String?, destinationVolume: String?): Boolean {
        val s = normalize(sourceVolume) ?: return false
        val d = normalize(destinationVolume) ?: return false
        return s == d
    }
}
