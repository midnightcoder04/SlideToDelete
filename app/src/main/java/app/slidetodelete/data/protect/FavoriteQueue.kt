package app.slidetodelete.data.protect

/** A queued favourite with its MediaStore URI (from the index). */
data class FavoriteTarget(val mediaId: Long, val uri: String)

/**
 * One apply run: [batches] go to one favourite request each; [alreadyFavorite] are favourites in MediaStore already
 * (nothing to ask); [vanished] are no longer in MediaStore.
 */
data class FavoritePlan(val batches: List<List<FavoriteTarget>>, val alreadyFavorite: List<Long>, val vanished: List<Long>) {
    val itemCount: Int get() = batches.sumOf { it.size }
}

/** What a favourite request did: [applied] are favourites now, [declined] are not (the user said no, or it failed). */
data class FavoriteOutcome(val applied: List<Long>, val declined: List<Long>)

/** Pure planning and settling of the favourite queue, so the rules are unit-tested. */
object FavoriteQueue {
    const val MAX_BATCH = 500

    /** [favoriteNow]: MediaStore's IS_FAVORITE for every item it still has. */
    fun plan(queued: List<FavoriteTarget>, favoriteNow: Map<Long, Boolean>, maxBatch: Int = MAX_BATCH): FavoritePlan {
        require(maxBatch > 0)
        val unique = queued.distinctBy { it.mediaId }
        val vanished = unique.filter { it.mediaId !in favoriteNow }.map { it.mediaId }
        val (already, todo) = unique.filter { it.mediaId in favoriteNow }.partition { favoriteNow.getValue(it.mediaId) }
        return FavoritePlan(todo.chunked(maxBatch), already.map { it.mediaId }, vanished)
    }

    /** Judged by re-reading IS_FAVORITE after the request returned, not by its result code. */
    fun settle(batch: List<FavoriteTarget>, favoriteNow: Map<Long, Boolean>): FavoriteOutcome {
        val (applied, declined) = batch.partition { favoriteNow[it.mediaId] == true }
        return FavoriteOutcome(applied.map { it.mediaId }, declined.map { it.mediaId })
    }
}
