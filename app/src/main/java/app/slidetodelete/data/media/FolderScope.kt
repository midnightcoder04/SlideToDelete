package app.slidetodelete.data.media

/** One folder with photos or videos, as listed for choosing which ones the app works with. */
data class FolderChoice(
    val bucketId: Long,
    val name: String?,
    val relativePath: String?,
    val itemCount: Int,
    val totalBytes: Long,
    /** The most recently added item. */
    val coverUri: String,
)

/**
 * The folders the app is limited to, chosen from the title of Browse (null: all folders). Everything else never enters
 * the index, so no other screen has to know about it. Audio has a screen of its own and is never left out.
 */
object FolderScope {

    fun contains(scope: Set<Long>?, item: MediaItem): Boolean =
        scope == null || item.type == MediaType.AUDIO || item.bucketId in scope

    /** All folders of [items], the fullest first. */
    fun choices(items: List<MediaItem>): List<FolderChoice> = items
        .filter { it.type != MediaType.AUDIO && it.bucketId != null }
        .groupBy { it.bucketId!! }
        .map { (id, inside) ->
            val newest = inside.maxBy { it.dateAddedSeconds }
            FolderChoice(id, newest.bucketName, newest.relativePath, inside.size, inside.sumOf { it.sizeBytes }, newest.uri)
        }
        .sortedByDescending { it.itemCount }

    /** Ticks or unticks a folder. From "all folders" a tap limits to that folder; without any folder left it is all again. */
    fun toggle(scope: Set<Long>?, bucketId: Long): Set<Long>? {
        val current = scope.orEmpty()
        return (if (bucketId in current) current - bucketId else current + bucketId).ifEmpty { null }
    }

    /** Drops folders that no longer exist: they are not listed, so they could not be unticked. */
    fun existing(scope: Set<Long>?, choices: List<FolderChoice>): Set<Long>? =
        scope?.intersect(choices.mapTo(HashSet()) { it.bucketId })?.ifEmpty { null }
}
