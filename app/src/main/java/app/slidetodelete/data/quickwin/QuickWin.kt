package app.slidetodelete.data.quickwin

import app.slidetodelete.data.prefs.CleanupTotals
import app.slidetodelete.data.smart.DuplicateGroup
import app.slidetodelete.data.smart.SmartItem
import app.slidetodelete.data.smart.SmartSnapshot

/**
 * Where the first-run quick win stands. Persisted by name in preferences (absent means [PENDING]); never rename a
 * constant. Once [DISMISSED] or [COMPLETED] the offer never comes back (until "Reset all app data").
 */
enum class QuickWinStatus { PENDING, DISMISSED, COMPLETED }

/**
 * The two lists of the quick win, straight from the smart-cleanup snapshot (no detection of its own): exact
 * duplicates, where every group keeps its default keeper, and the largest videos.
 */
data class QuickWinCandidates(val duplicates: List<DuplicateGroup>, val videos: List<SmartItem>) {
    /** The copies that may go: never a group's keeper, never a kept or protected copy. */
    val duplicateExtras: List<SmartItem> get() = duplicates.flatMap { it.removable() }

    /** Sizes of everything that can be selected, by id. */
    val sizes: Map<Long, Long> by lazy {
        HashMap<Long, Long>().apply {
            duplicateExtras.forEach { put(it.id, it.item.sizeBytes) }
            videos.forEach { put(it.id, it.item.sizeBytes) }
        }
    }

    val duplicateExtraIds: Set<Long> by lazy { duplicateExtras.mapTo(HashSet()) { it.id } }

    val videoIds: Set<Long> by lazy { videos.mapTo(HashSet()) { it.id } }

    /** What selecting everything would free. */
    val potentialBytes: Long get() = sizes.values.sum()

    val potentialCount: Int get() = sizes.size

    val isEmpty: Boolean get() = sizes.isEmpty()

    companion object {
        val Empty = QuickWinCandidates(emptyList(), emptyList())
    }
}

/** What is still running while the quick win is shown. */
data class QuickWinProgress(
    val indexing: Boolean = false,
    val analysing: Boolean = false,
    val photosAnalysed: Int = 0,
    val photoCount: Int = 0,
) {
    /** More results can still arrive (the index or the duplicate check is working right now). */
    val stillLooking: Boolean get() = indexing || analysing

    val analysisComplete: Boolean get() = photosAnalysed >= photoCount
}

/** Home's offer card. */
sealed interface QuickWinOffer {
    data object Hidden : QuickWinOffer

    /** [bytes] and [count]: everything the two lists hold so far. */
    data class Show(val bytes: Long, val count: Int, val stillLooking: Boolean) : QuickWinOffer
}

/** What the quick win freed, measured on the lifetime totals. */
data class FreedResult(val bytes: Long, val items: Long)

object QuickWinRules {
    /** Below this in total the offer is skipped silently: not worth a guided flow. */
    const val MIN_OFFER_BYTES = 100_000_000L

    /** At most this many videos, largest first: the flow should take minutes, not an evening. */
    const val MAX_VIDEOS = 20

    /**
     * The two lists from [snapshot]. A video that belongs to a duplicate group is left to that group, so it can never
     * be selected twice or, worse, selected as the keeper from the video list. Kept and protected videos are never
     * listed (the snapshot already leaves them out; checked again here).
     */
    fun candidates(snapshot: SmartSnapshot): QuickWinCandidates {
        val inGroups = snapshot.duplicates.flatMapTo(HashSet()) { g -> g.items.map { it.id } }
        val videos = snapshot.largeVideos
            .filter { it.id !in inGroups && !it.isSpared }
            .sortedWith(compareByDescending<SmartItem> { it.item.sizeBytes }.thenBy { it.id })
            .take(MAX_VIDEOS)
        return QuickWinCandidates(snapshot.duplicates, videos)
    }

    /**
     * Whether the offer can exist at all: never dismissed or completed, nothing freed yet (any cleanup counts), and
     * media access. Cheap; Home only reads the smart-cleanup snapshot while this holds.
     */
    fun eligible(status: QuickWinStatus, lifetimeFreedBytes: Long, hasMediaAccess: Boolean): Boolean =
        status == QuickWinStatus.PENDING && lifetimeFreedBytes <= 0L && hasMediaAccess

    /**
     * Home's card: shown while [eligible] and the lists hold at least [MIN_OFFER_BYTES]. Before the snapshot exists
     * ([candidates] null) or while there is too little, it stays hidden; it appears by itself once enough is found.
     */
    fun offer(
        status: QuickWinStatus,
        lifetimeFreedBytes: Long,
        hasMediaAccess: Boolean,
        candidates: QuickWinCandidates?,
        progress: QuickWinProgress,
    ): QuickWinOffer {
        if (!eligible(status, lifetimeFreedBytes, hasMediaAccess) || candidates == null) return QuickWinOffer.Hidden
        val bytes = candidates.potentialBytes
        if (bytes < MIN_OFFER_BYTES) return QuickWinOffer.Hidden
        return QuickWinOffer.Show(bytes, candidates.potentialCount, progress.stillLooking)
    }

    /** The selection to start with: every duplicate's extra copies, as the duplicates view does. No video. */
    fun defaultSelection(candidates: QuickWinCandidates): Set<Long> = candidates.duplicateExtraIds

    /**
     * Extra copies of groups not seen before ([seenGroups] are hashes already pre-selected once), so groups found by a
     * running analysis are pre-selected too, while a copy the user un-ticked stays un-ticked.
     */
    fun preselectNew(candidates: QuickWinCandidates, seenGroups: Set<String>): Pair<Set<String>, Set<Long>> {
        val fresh = candidates.duplicates.filter { it.hash !in seenGroups }
        return fresh.mapTo(HashSet()) { it.hash } to fresh.flatMapTo(HashSet()) { g -> g.removable().map { it.id } }
    }

    /** [selection] limited to what can be selected right now (items that vanished or were staged drop out). */
    fun effectiveSelection(candidates: QuickWinCandidates, selection: Set<Long>): Set<Long> =
        selection.filterTo(HashSet()) { it in candidates.sizes }

    fun selectedBytes(candidates: QuickWinCandidates, selection: Set<Long>): Long =
        selection.sumOf { candidates.sizes[it] ?: 0L }

    /**
     * What was freed since the user went to Review from the quick win ([baseline]: the lifetime totals at that
     * moment). Null until something was actually freed.
     */
    fun result(baseline: CleanupTotals?, current: CleanupTotals): FreedResult? {
        if (baseline == null) return null
        val bytes = current.bytesFreed - baseline.bytesFreed
        if (bytes <= 0L) return null
        return FreedResult(bytes, (current.itemsRemoved - baseline.itemsRemoved).coerceAtLeast(0L))
    }
}
