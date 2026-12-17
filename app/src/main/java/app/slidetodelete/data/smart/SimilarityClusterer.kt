package app.slidetodelete.data.smart

import app.slidetodelete.data.analysis.ImageSignals

/** A photo as the similarity clustering sees it. */
data class PhotoSignature(val id: Long, val dhash: Long, val timeMillis: Long)

/**
 * Groups near-identical photos taken close together: bursts and repeated shots of the same scene. Tuned to
 * avoid false positives rather than to find every match:
 *
 * - two photos link only when they were taken within [similarWindowMillis] of each other, with a dHash Hamming
 *   distance of at most [burstMaxDistance] inside [burstWindowMillis] (bursts) or [similarMaxDistance] otherwise;
 * - a photo joins a group only if it is also within [groupMaxDistance] of every photo already in it, so
 *   gradual drift (A~B, B~C, but A far from C) cannot chain unrelated shots together;
 * - photos without a hash (flat images) never cluster, and identical files are the duplicates card's job.
 */
class SimilarityClusterer(
    private val burstWindowMillis: Long = 10_000L,
    private val burstMaxDistance: Int = 10,
    private val similarWindowMillis: Long = 5 * 60_000L,
    private val similarMaxDistance: Int = 6,
    private val groupMaxDistance: Int = 12,
) {
    /** Groups of two or more ids, members in time order, groups in time order of their first member. */
    fun cluster(photos: Collection<PhotoSignature>): List<List<Long>> {
        val sorted = photos.sortedWith(compareBy<PhotoSignature> { it.timeMillis }.thenBy { it.id })
        val open = ArrayList<MutableList<PhotoSignature>>()
        val closed = ArrayList<List<PhotoSignature>>()
        for (photo in sorted) {
            // Groups whose newest member is out of reach can never grow again.
            val iterator = open.iterator()
            while (iterator.hasNext()) {
                val group = iterator.next()
                if (photo.timeMillis - group.last().timeMillis > similarWindowMillis) {
                    closed += group
                    iterator.remove()
                }
            }
            var best: MutableList<PhotoSignature>? = null
            var bestDistance = Int.MAX_VALUE
            for (group in open) {
                val link = group.minOfOrNull { member -> linkDistance(member, photo) } ?: continue
                if (link == Int.MAX_VALUE) continue
                if (group.any { ImageSignals.hamming(it.dhash, photo.dhash) > groupMaxDistance }) continue
                if (link < bestDistance) {
                    best = group
                    bestDistance = link
                }
            }
            if (best != null) best += photo else open += mutableListOf(photo)
        }
        closed += open
        return closed.filter { it.size > 1 }
            .sortedWith(compareBy<List<PhotoSignature>> { it.first().timeMillis }.thenBy { it.first().id })
            .map { group -> group.map { it.id } }
    }

    /** Hamming distance if [a] and [b] may link, else Int.MAX_VALUE. */
    internal fun linkDistance(a: PhotoSignature, b: PhotoSignature): Int {
        val dt = kotlin.math.abs(a.timeMillis - b.timeMillis)
        if (dt > similarWindowMillis) return Int.MAX_VALUE
        val d = ImageSignals.hamming(a.dhash, b.dhash)
        val limit = if (dt <= burstWindowMillis) burstMaxDistance else similarMaxDistance
        return if (d <= limit) d else Int.MAX_VALUE
    }
}
