package app.slidetodelete.data.move

import app.slidetodelete.data.media.MediaType
import java.util.Locale

/**
 * The album the "Move to an album" swipe files items into: a MediaStore RELATIVE_PATH such as `Pictures/Holidays/`
 * plus the name shown on the card.
 */
data class AlbumTarget(val relativePath: String, val name: String) {
    /** Whether MediaStore lets an item of [type] live under this album's top-level folder. */
    fun accepts(type: MediaType): Boolean = AlbumPaths.accepts(relativePath, type)
}

/**
 * RELATIVE_PATH rules for moving within the phone's storage. MediaStore only accepts an item under a top-level folder
 * that suits its type ("attempting to place an audio/mpeg file under Pictures will be rejected"), so the rules here
 * are deliberately conservative: photos into DCIM/ or Pictures/, videos into DCIM/, Pictures/ or Movies/.
 */
object AlbumPaths {
    private val IMAGE_ROOTS = setOf("dcim", "pictures")
    private val VIDEO_ROOTS = setOf("dcim", "pictures", "movies")

    /** Where a new album named by the user goes. */
    const val NEW_ALBUM_ROOT = "Pictures"

    private val INVALID = Regex("""[\\/:*?"<>|\u0000-\u001f]""")

    /** `DCIM/Camera` or `/DCIM/Camera/` -> `DCIM/Camera/`; null for an empty path. */
    fun normalize(path: String?): String? {
        val segments = path.orEmpty().split('/').map { it.trim() }.filter { it.isNotEmpty() }
        return if (segments.isEmpty()) null else segments.joinToString("/", postfix = "/")
    }

    fun samePath(a: String?, b: String?): Boolean {
        val x = normalize(a) ?: return false
        val y = normalize(b) ?: return false
        return x.lowercase(Locale.ROOT) == y.lowercase(Locale.ROOT)
    }

    fun accepts(path: String?, type: MediaType): Boolean {
        val root = normalize(path)?.substringBefore('/')?.lowercase(Locale.ROOT) ?: return false
        return when (type) {
            MediaType.IMAGE -> root in IMAGE_ROOTS
            MediaType.VIDEO -> root in VIDEO_ROOTS
            MediaType.AUDIO -> false
        }
    }

    /** Whether an existing album can be offered as a target at all (it takes photos or videos). */
    fun isAlbumRoot(path: String?): Boolean = accepts(path, MediaType.IMAGE) || accepts(path, MediaType.VIDEO)

    /**
     * A new album from a typed [name]: `Pictures/<name>/`. Characters that are not allowed in folder names become `_`;
     * `.` and `..` and names that end up empty are refused (null).
     */
    fun newAlbum(name: String): AlbumTarget? {
        val clean = name.replace(INVALID, "_").trim().trimEnd('.').trim()
        if (clean.isEmpty() || clean.all { it == '_' } || clean == "." || clean == "..") return null
        return AlbumTarget("$NEW_ALBUM_ROOT/$clean/", clean)
    }
}

/** A queued album move joined with what the index knows about the item. */
data class AlbumMoveRequest(val mediaId: Long, val uri: String, val type: MediaType, val target: AlbumTarget)

/** Where an item is right now, as MediaStore reports it. */
data class MediaLocation(val relativePath: String?)

/**
 * How one apply run goes: [batches] go to one write request each; [alreadyThere] need nothing; [vanished] are no
 * longer in MediaStore; [refused] cannot go to their album (wrong top-level folder for their type).
 */
data class AlbumMovePlan(
    val batches: List<List<AlbumMoveRequest>>,
    val alreadyThere: List<Long>,
    val vanished: List<Long>,
    val refused: List<Long>,
) {
    val itemCount: Int get() = batches.sumOf { it.size }
}

/** What a write request plus the RELATIVE_PATH updates did, judged by re-reading MediaStore. */
data class AlbumMoveOutcome(val moved: List<Long>, val notMoved: List<Long>)

/** Pure planning and settling of the album-move queue, so the rules are unit-tested. */
object AlbumMoveQueue {
    /** Max URIs per write request, as for deletions. */
    const val MAX_BATCH = 500

    fun plan(requests: List<AlbumMoveRequest>, current: Map<Long, MediaLocation>, maxBatch: Int = MAX_BATCH): AlbumMovePlan {
        require(maxBatch > 0)
        val unique = requests.distinctBy { it.mediaId }
        val vanished = unique.filter { it.mediaId !in current }.map { it.mediaId }
        val present = unique.filter { it.mediaId in current }
        val already = present.filter { AlbumPaths.samePath(current.getValue(it.mediaId).relativePath, it.target.relativePath) }
        val refused = (present - already.toSet()).filter { !it.target.accepts(it.type) }
        val todo = present - already.toSet() - refused.toSet()
        return AlbumMovePlan(todo.chunked(maxBatch), already.map { it.mediaId }, vanished, refused.map { it.mediaId })
    }

    /**
     * Items of [batch] whose path is now their target were moved; all others were not (declined, refused by MediaStore,
     * a name clash in the album, or gone). The result code of the request is not trusted either way.
     */
    fun settle(batch: List<AlbumMoveRequest>, pathsNow: Map<Long, String?>): AlbumMoveOutcome {
        val (moved, notMoved) = batch.partition { it.mediaId in pathsNow && AlbumPaths.samePath(pathsNow[it.mediaId], it.target.relativePath) }
        return AlbumMoveOutcome(moved.map { it.mediaId }, notMoved.map { it.mediaId })
    }
}
