package app.slidetodelete.data.compress

import kotlin.math.abs
import kotlin.math.max

/** What probing a finished output found. Null fields mean "could not be read". */
data class OutputProbe(
    val sizeBytes: Long,
    /** A frame (video) or the image itself could be decoded. */
    val decodable: Boolean,
    /** Displayed size: stored size with the rotation applied. */
    val displayWidth: Int?,
    val displayHeight: Int?,
    val durationMillis: Long? = null,
    val hasVideo: Boolean = true,
    val hasAudio: Boolean = false,
    /** The video's colour transfer is HDR (PQ or HLG). */
    val isHdr: Boolean = false,
    /** Image format as the decoder reports it ("image/jpeg"...); null when unknown. */
    val mimeType: String? = null,
)

/** What the output must look like. */
data class OutputExpectation(
    val isVideo: Boolean,
    val displayWidth: Int,
    val displayHeight: Int,
    val durationMillis: Long? = null,
    val hasAudio: Boolean = false,
    /** For HDR sources: KEEP requires HDR output; tone-mapping requires SDR. */
    val hdr: HdrHandling = HdrHandling.NONE,
    /** Photos: the format the output must decode as; null to not check. */
    val mimeType: String? = null,
)

enum class VerifyFailure {
    EMPTY,
    NOT_DECODABLE,
    NO_VIDEO_TRACK,
    MISSING_AUDIO,
    DIMENSIONS,
    DURATION,
    /** HDR was to be kept but the output is SDR: it would look washed out. */
    HDR_LOST,
    /** Tone-mapping was requested but the output is still flagged HDR. */
    HDR_NOT_TONE_MAPPED,

    /** A photo decoded as a different format than the one it was encoded to. */
    FORMAT,
}

/**
 * Rules an output must pass before it is published and before anything may happen to the original. Pure.
 *
 * Dimensions are compared on the displayed frame (rotation applied), so an encoder may either keep a rotation flag
 * or rotate the pixels, but a portrait video never comes out landscape. A few pixels of alignment slack are allowed.
 */
object OutputVerifier {
    const val DIMENSION_TOLERANCE_PX = 8
    const val DURATION_TOLERANCE_MILLIS = 500L
    const val DURATION_TOLERANCE_FRACTION = 0.02

    fun verify(expected: OutputExpectation, actual: OutputProbe): List<VerifyFailure> = buildList {
        if (actual.sizeBytes <= 0) add(VerifyFailure.EMPTY)
        if (!actual.decodable) add(VerifyFailure.NOT_DECODABLE)
        if (!dimensionsMatch(expected.displayWidth, expected.displayHeight, actual.displayWidth, actual.displayHeight)) {
            add(VerifyFailure.DIMENSIONS)
        }
        if (!expected.isVideo && expected.mimeType != null && !expected.mimeType.equals(actual.mimeType, ignoreCase = true)) add(VerifyFailure.FORMAT)
        if (expected.isVideo) {
            if (!actual.hasVideo) add(VerifyFailure.NO_VIDEO_TRACK)
            if (expected.hasAudio && !actual.hasAudio) add(VerifyFailure.MISSING_AUDIO)
            val want = expected.durationMillis
            val got = actual.durationMillis
            if (want != null && (got == null || !durationMatches(want, got))) add(VerifyFailure.DURATION)
            when (expected.hdr) {
                HdrHandling.KEEP -> if (!actual.isHdr) add(VerifyFailure.HDR_LOST)
                HdrHandling.TONE_MAP_OPEN_GL, HdrHandling.TONE_MAP_MEDIACODEC -> if (actual.isHdr) add(VerifyFailure.HDR_NOT_TONE_MAPPED)
                HdrHandling.NONE -> Unit
            }
        }
    }

    fun durationMatches(expectedMillis: Long, actualMillis: Long): Boolean =
        abs(expectedMillis - actualMillis) <= max(DURATION_TOLERANCE_MILLIS, (expectedMillis * DURATION_TOLERANCE_FRACTION).toLong())

    fun dimensionsMatch(expectedW: Int, expectedH: Int, actualW: Int?, actualH: Int?): Boolean {
        if (actualW == null || actualH == null || actualW <= 0 || actualH <= 0) return false
        return abs(expectedW - actualW) <= DIMENSION_TOLERANCE_PX && abs(expectedH - actualH) <= DIMENSION_TOLERANCE_PX
    }

    /** Displayed size of a stored frame with [rotationDegrees] applied. */
    fun displayed(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> =
        if (((rotationDegrees % 360) + 360) % 180 == 90) height to width else width to height
}
