package app.slidetodelete.data.compress

import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType

/** A compression candidate with its up-front estimate. */
data class Candidate(val item: MediaItem, val estimatedBytes: Long) {
    val savingBytes: Long get() = (item.sizeBytes - estimatedBytes).coerceAtLeast(0L)
}

/**
 * Up-front estimates from the index alone (no file is opened): size, dimensions and duration as MediaStore knows
 * them, 30 fps and 128 kbit/s audio assumed for videos. Used to rank candidates and to show "about X smaller"
 * before anything runs; the real decision is made on the actual output.
 */
object CandidateEstimator {

    /** The candidate for [item], or null when it is not worth trying (or cannot be estimated) with [settings]. */
    fun estimate(item: MediaItem, settings: CompressionSettings, hevc: Boolean): Candidate? {
        if (OutputNaming.isCompressedCopy(item.displayName)) return null
        val estimate = when (item.type) {
            MediaType.VIDEO -> {
                val source = VideoSource(
                    sizeBytes = item.sizeBytes,
                    width = item.width ?: 0,
                    height = item.height ?: 0,
                    durationMillis = item.durationMillis ?: 0L,
                )
                (VideoMath.plan(source, settings.videoPreset, EncoderCapabilities(hevc = hevc)) as? Plan.Go)?.plan?.estimatedBytes
            }
            MediaType.IMAGE -> {
                val source = PhotoSource(item.sizeBytes, item.width ?: 0, item.height ?: 0, item.mimeType)
                (PhotoMath.plan(source, settings.photoPreset, settings.photoMaxDimension) as? Plan.Go)?.plan?.estimatedBytes
            }
            // Audio is never compressed (the candidate queries only return photos and videos anyway).
            MediaType.AUDIO -> null
        } ?: return null
        return Candidate(item, estimate)
    }

    /**
     * Candidates worth trying, largest estimated saving first. [exclude] are busy ids; [copied] are
     * [OutputNaming.copyKey]s of compressed copies in the library, whose originals are not offered again (also after
     * their queue records were cleared).
     */
    fun rank(
        items: List<MediaItem>,
        settings: CompressionSettings,
        hevc: Boolean,
        exclude: Set<Long> = emptySet(),
        copied: Set<String> = emptySet(),
    ): List<Candidate> =
        items.asSequence()
            .filter { it.id !in exclude && !hasCopy(it, copied) }
            .mapNotNull { estimate(it, settings, hevc) }
            .sortedWith(compareByDescending<Candidate> { it.savingBytes }.thenBy { it.item.id })
            .toList()

    /** True when a compressed copy of [item] is in the library. */
    fun hasCopy(item: MediaItem, copied: Set<String>): Boolean =
        copied.isNotEmpty() && OutputNaming.originalKey(item.relativePath, item.displayName) in copied
}
