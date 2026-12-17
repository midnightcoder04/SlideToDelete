package app.slidetodelete.data.media

/** What has to change in the Room index to make it match a fresh MediaStore scan. */
data class IndexDiff(
    val added: List<MediaItem>,
    val changed: List<MediaItem>,
    val removedIds: List<Long>,
) {
    val upserts: List<MediaItem> get() = added + changed
    val isEmpty: Boolean get() = added.isEmpty() && changed.isEmpty() && removedIds.isEmpty()

    companion object {
        /**
         * Compares [indexed] (what Room holds) with [scanned] (what MediaStore returned). Items are matched
         * by MediaStore id; any field difference (rename, move, edit, size change) counts as a change.
         * Duplicate ids in [scanned] keep the last occurrence.
         */
        fun compute(indexed: Collection<MediaItem>, scanned: Collection<MediaItem>): IndexDiff {
            val old = indexed.associateBy { it.id }
            val new = scanned.associateBy { it.id }
            val added = ArrayList<MediaItem>()
            val changed = ArrayList<MediaItem>()
            for ((id, item) in new) {
                val previous = old[id]
                when {
                    previous == null -> added += item
                    previous != item -> changed += item
                }
            }
            val removed = old.keys.filterNot { it in new }
            return IndexDiff(added, changed, removed)
        }
    }
}
