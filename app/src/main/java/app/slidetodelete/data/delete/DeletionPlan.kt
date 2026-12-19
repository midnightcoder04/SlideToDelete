package app.slidetodelete.data.delete

/** A staged item as MediaStore currently reports it. */
data class DeletionTarget(val mediaId: Long, val uri: String, val sizeBytes: Long)

/** Batches to send through system requests, plus staged ids that no longer exist in MediaStore. */
data class DeletionPlan(val batches: List<List<DeletionTarget>>, val vanishedIds: List<Long>) {
    val itemCount: Int get() = batches.sumOf { it.size }
    val totalBytes: Long get() = batches.sumOf { batch -> batch.sumOf { it.sizeBytes } }
    val isEmpty: Boolean get() = batches.isEmpty()
}

/** What actually happened to one batch, judged by re-reading MediaStore after the system request returned. */
data class BatchOutcome(val removedIds: List<Long>, val removedBytes: Long, val remainingIds: List<Long>) {
    val removedCount: Int get() = removedIds.size
}

object DeletionPlanner {
    /**
     * Max URIs per system request. Keeps the PendingIntent parcel far below the binder transaction limit
     * and the confirmation dialog reasonable, and bounds the work lost if one request fails.
     */
    const val MAX_BATCH = 500

    /**
     * Splits [requestedIds] into batches of at most [maxBatch], using [present] (what MediaStore still has,
     * keyed by id) for URIs and sizes. Requested ids missing from [present] are reported as vanished instead
     * of failing the commit. Order follows [requestedIds]; duplicates are dropped.
     */
    fun plan(requestedIds: List<Long>, present: Map<Long, DeletionTarget>, maxBatch: Int = MAX_BATCH): DeletionPlan {
        require(maxBatch > 0) { "maxBatch must be positive" }
        val unique = requestedIds.distinct()
        val (found, vanished) = unique.partition { it in present }
        return DeletionPlan(
            batches = found.map { present.getValue(it) }.chunked(maxBatch),
            vanishedIds = vanished,
        )
    }

    /** Items of [batch] no longer in [stillPresentIds] count as removed; the rest stay staged. */
    fun settle(batch: List<DeletionTarget>, stillPresentIds: Set<Long>): BatchOutcome {
        val (remaining, removed) = batch.partition { it.mediaId in stillPresentIds }
        return BatchOutcome(
            removedIds = removed.map { it.mediaId },
            removedBytes = removed.sumOf { it.sizeBytes },
            remainingIds = remaining.map { it.mediaId },
        )
    }

    /**
     * What removing moved items' phone copies counts in the stats: the full size of each removed item and one item
     * each (they really left the phone). Items still present count nothing.
     */
    fun movedCredit(batch: List<DeletionTarget>, removedIds: Collection<Long>): Pair<Long, Int> {
        val removed = removedIds.toSet()
        val gone = batch.filter { it.mediaId in removed }.distinctBy { it.mediaId }
        return gone.sumOf { it.sizeBytes.coerceAtLeast(0L) } to gone.size
    }
}
