package app.slidetodelete.data.compress

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** What is known about a source video before encoding (from a probe, or from the index for estimates). */
data class VideoSource(
    val sizeBytes: Long,
    /** Stored (pre-rotation) frame size. */
    val width: Int,
    val height: Int,
    val durationMillis: Long,
    /** Null when unknown; 30 is assumed. */
    val frameRate: Float? = null,
    /** Video track bitrate in bits/s when the container states it. */
    val videoBitrate: Int? = null,
    val hasAudio: Boolean = true,
    /** Audio bitrate in bits/s when known. */
    val audioBitrate: Int? = null,
    val isHdr: Boolean = false,
)

/** Device capabilities that change the plan. */
data class EncoderCapabilities(
    val hevc: Boolean,
    /** An HEVC encoder that can keep this source's HDR format. */
    val hevcHdr: Boolean = false,
    /** OpenGL HDR-to-SDR tone mapping is available. */
    val toneMapOpenGl: Boolean = false,
    /** MediaCodec HDR-to-SDR tone mapping is available (Android 12+, device-dependent). */
    val toneMapMediaCodec: Boolean = false,
)

data class Dimensions(val width: Int, val height: Int) {
    val shortSide: Int get() = min(width, height)
    val longSide: Int get() = max(width, height)
    val pixels: Long get() = width.toLong() * height
}

/** A planned video re-encode. */
data class VideoPlan(
    val codec: VideoCodec,
    /** Output frame size (same orientation as the source's stored frames). */
    val target: Dimensions,
    /** Null when the resolution is kept. */
    val shortSideCap: Int?,
    val videoBitrate: Int,
    val audioBitrate: Int,
    val hdr: HdrHandling,
    val estimatedBytes: Long,
)

/**
 * A planned photo re-encode to JPEG. [quality] is the quality of this attempt; [ladder] lists every quality that may
 * be tried, in order (just [quality] for the unchecked presets). With [checkedAgainstOriginal] each attempt must pass
 * the [Similarity] gate.
 */
data class PhotoPlan(
    val target: Dimensions,
    val quality: Int,
    val estimatedBytes: Long,
    val ladder: List<Int> = listOf(quality),
    val checkedAgainstOriginal: Boolean = false,
)

sealed interface Plan<out T> {
    data class Go<T>(val plan: T) : Plan<T>
    data class Skip(val reason: SkipReason) : Plan<Nothing>
}

/**
 * Pure compression maths: target resolution and bitrate per preset, size estimates, and the "worth it" and
 * "keep the result" decisions. Estimates are deliberately simple models (bits per pixel per frame for video,
 * bytes per pixel for JPEG) and are only used to rank candidates and to skip hopeless files; the real output
 * size decides whether a result is kept.
 */
object VideoMath {
    /** H.264 needs roughly this much more bitrate than HEVC for similar quality. */
    const val H264_FACTOR = 1.4
    const val DEFAULT_FRAME_RATE = 30f
    const val DEFAULT_AUDIO_BITRATE = 128_000
    const val MIN_VIDEO_BITRATE = 400_000

    /** MP4 container overhead on top of the elementary streams. */
    const val CONTAINER_OVERHEAD = 1.02

    /**
     * Hardware encoders run the requested bitrate as a variable-rate average and commonly overshoot it: a 1080p 12 s
     * clip asked for ~4.7 Mbit/s of HEVC came out at ~5.9 Mbit/s (9.2 MB against a 7.3 MB estimate). Estimates
     * assume the overshoot so results do not come in larger than promised; the requested bitrate is unchanged.
     */
    const val ENCODER_OVERSHOOT = 1.25

    /** Output size for [preset]: the short side capped (never upscaled), aspect kept, both sides even. */
    fun targetDimensions(width: Int, height: Int, preset: VideoPreset): Dimensions {
        val cap = preset.maxShortSide
        val short = min(width, height)
        if (cap == null || short <= cap) return Dimensions(even(width), even(height))
        val scale = cap.toDouble() / short
        return if (width <= height) {
            Dimensions(even(cap), even((height * scale).roundToInt()))
        } else {
            Dimensions(even((width * scale).roundToInt()), even(cap))
        }
    }

    /** Target video bitrate in bits/s. */
    fun targetVideoBitrate(source: VideoSource, target: Dimensions, preset: VideoPreset, codec: VideoCodec): Int {
        val fps = (source.frameRate ?: DEFAULT_FRAME_RATE).coerceIn(24f, 60f)
        val codecFactor = if (codec == VideoCodec.HEVC) 1.0 else H264_FACTOR
        val model = target.pixels * fps * preset.bitsPerPixel * codecFactor
        val sourceVideo = sourceVideoBitrate(source)
        val capped = if (sourceVideo != null) min(model, sourceVideo * preset.maxSourceFraction) else model
        return max(MIN_VIDEO_BITRATE.toDouble(), capped).roundToInt()
    }

    /** The source's video bitrate: as stated, or derived from size and duration minus the audio. */
    fun sourceVideoBitrate(source: VideoSource): Double? {
        source.videoBitrate?.takeIf { it > 0 }?.let { return it.toDouble() }
        if (source.durationMillis <= 0) return null
        val total = source.sizeBytes * 8.0 / (source.durationMillis / 1000.0)
        val audio = if (source.hasAudio) (source.audioBitrate ?: DEFAULT_AUDIO_BITRATE).toDouble() else 0.0
        return (total - audio).takeIf { it > 0 }
    }

    /**
     * Estimated output bytes when the encoder is asked for [videoBitrate] (it is assumed to deliver
     * [ENCODER_OVERSHOOT] times that) and the audio runs at [audioBitrate], over [durationMillis].
     */
    fun estimateBytes(videoBitrate: Int, audioBitrate: Int, durationMillis: Long): Long =
        ((videoBitrate * ENCODER_OVERSHOOT + audioBitrate) * (durationMillis / 1000.0) / 8.0 * CONTAINER_OVERHEAD).roundToLong()

    /** HDR handling for [source] on a device with [caps]; null when HDR can be neither kept nor tone-mapped. */
    fun hdrHandling(source: VideoSource, codec: VideoCodec, caps: EncoderCapabilities): HdrHandling? = when {
        !source.isHdr -> HdrHandling.NONE
        codec == VideoCodec.HEVC && caps.hevcHdr -> HdrHandling.KEEP
        caps.toneMapOpenGl -> HdrHandling.TONE_MAP_OPEN_GL
        caps.toneMapMediaCodec -> HdrHandling.TONE_MAP_MEDIACODEC
        else -> null
    }

    fun plan(source: VideoSource, preset: VideoPreset, caps: EncoderCapabilities): Plan<VideoPlan> {
        if (source.width <= 0 || source.height <= 0 || source.durationMillis <= 0 || source.sizeBytes <= 0) {
            return Plan.Skip(SkipReason.UNREADABLE)
        }
        val codec = if (caps.hevc) VideoCodec.HEVC else VideoCodec.H264
        val hdr = hdrHandling(source, codec, caps) ?: return Plan.Skip(SkipReason.HDR_UNSUPPORTED)
        val target = targetDimensions(source.width, source.height, preset)
        val videoBitrate = targetVideoBitrate(source, target, preset, codec)
        val audioBitrate = if (source.hasAudio) source.audioBitrate ?: DEFAULT_AUDIO_BITRATE else 0
        val estimate = estimateBytes(videoBitrate, audioBitrate, source.durationMillis)
        if (!CompressionPolicy.worthTrying(source.sizeBytes, estimate, CompressionPolicy.MIN_VIDEO_SAVING_BYTES)) {
            return Plan.Skip(SkipReason.NOT_WORTH_IT)
        }
        return Plan.Go(
            VideoPlan(
                codec = codec,
                target = target,
                shortSideCap = preset.maxShortSide?.takeIf { min(source.width, source.height) > it },
                videoBitrate = videoBitrate,
                audioBitrate = audioBitrate,
                hdr = hdr,
                estimatedBytes = estimate,
            ),
        )
    }

    private fun even(v: Int): Int = max(2, v - v % 2)
}

/**
 * What is known about a source photo. [jpegQuality] is the libjpeg-equivalent quality read from a JPEG's
 * quantisation table ([JpegQuality]); null when unknown (estimates from the index alone) or not a JPEG.
 */
data class PhotoSource(val sizeBytes: Long, val width: Int, val height: Int, val mimeType: String?, val jpegQuality: Int? = null)

object PhotoMath {
    /** Photos smaller than this are left alone. */
    const val MIN_PHOTO_BYTES = 1_000_000L

    /** Only these are re-encoded; RAW/DNG, HEIC/HEIF, AVIF, GIF and WebP are never touched. */
    val SUPPORTED_MIME = setOf("image/jpeg", "image/png")

    /**
     * JPEG qualities for "Looks identical": start at 92 and step up to 95, then 97, each only when the previous result
     * failed the similarity gate. 92 is above the 90 commonly treated as visually lossless for photos, and the steps
     * end where a re-encode can no longer be meaningfully smaller than a typical camera JPEG (about 95). Android's
     * Bitmap.compress always writes 4:2:0 chroma, at every quality, so the ladder cannot buy back chroma resolution;
     * the gate's full-resolution chroma check decides whether that matters for a photo.
     */
    val IDENTICAL_QUALITY_LADDER: List<Int> = listOf(92, 95, 97)

    /** "Looks identical" is planned when the estimate promises at least this fraction (results still need 10%). */
    const val IDENTICAL_PLAN_MIN_SAVING_FRACTION = 0.15

    /** Source quality assumed for a JPEG known only from the index: phone cameras save at about 95. */
    const val ASSUMED_CAMERA_QUALITY = 95

    /**
     * From the index alone, a JPEG below this many bytes per pixel is taken as already efficient (saved below about
     * quality 95, or plain content) and not offered for "Looks identical". Phone photos at quality 95 are usually
     * 0.35-0.6 bytes per pixel.
     */
    const val IDENTICAL_MIN_SOURCE_BYTES_PER_PIXEL = 0.30

    /**
     * Size of a typical photo's JPEG at a quality relative to quality 100 (libjpeg-style tables, 4:2:0), from the
     * usual quality/size curves. Re-encoding a quality-Q JPEG at quality q gives about relative(q) / relative(Q). The
     * curve is kept flat near the top so savings are not over-promised; calibrate on device.
     */
    private val RELATIVE_SIZE = listOf(
        1 to 0.05, 50 to 0.13, 60 to 0.15, 70 to 0.18, 75 to 0.20, 80 to 0.23, 85 to 0.28, 90 to 0.36,
        92 to 0.41, 93 to 0.435, 94 to 0.465, 95 to 0.50, 96 to 0.56, 97 to 0.64, 98 to 0.75, 100 to 1.0,
    )

    fun relativeJpegSize(quality: Int): Double {
        val q = quality.coerceIn(1, 100)
        val upper = RELATIVE_SIZE.indexOfFirst { it.first >= q }
        if (RELATIVE_SIZE[upper].first == q || upper == 0) return RELATIVE_SIZE[upper].second
        val (q0, r0) = RELATIVE_SIZE[upper - 1]
        val (q1, r1) = RELATIVE_SIZE[upper]
        return r0 + (r1 - r0) * (q - q0) / (q1 - q0)
    }

    /** Typical JPEG bytes per pixel at a quality, for photographs. */
    fun bytesPerPixel(quality: Int): Double = when {
        quality >= 90 -> 0.32
        quality >= 85 -> 0.22
        quality >= 75 -> 0.15
        quality >= 60 -> 0.11
        else -> 0.08
    }

    /** The long edge capped at [maxDimension] (never upscaled), aspect kept. */
    fun targetDimensions(width: Int, height: Int, maxDimension: PhotoMaxDimension): Dimensions {
        val cap = maxDimension.pixels
        val long = max(width, height)
        if (cap == null || long <= cap) return Dimensions(width, height)
        val scale = cap.toDouble() / long
        return Dimensions(max(1, (width * scale).roundToInt()), max(1, (height * scale).roundToInt()))
    }

    fun estimateBytes(target: Dimensions, quality: Int): Long = (target.pixels * bytesPerPixel(quality)).roundToLong()

    /**
     * "Looks identical" estimate at [quality]: a JPEG source scales with the quality step from its own quality (read
     * from the file, or [ASSUMED_CAMERA_QUALITY] when it is efficient enough to probably be a camera JPEG); never
     * more than the source. PNG sources use the bytes-per-pixel model. Returns the source size when no saving can be
     * expected, so the plan says "not worth it".
     */
    fun estimateIdentical(source: PhotoSource, target: Dimensions, quality: Int): Long {
        if (source.mimeType?.lowercase() != "image/jpeg") return estimateBytes(target, quality)
        val sourcePixels = source.width.toLong() * source.height
        val sourceQuality = source.jpegQuality
            ?: if (source.sizeBytes.toDouble() / sourcePixels >= IDENTICAL_MIN_SOURCE_BYTES_PER_PIXEL) ASSUMED_CAMERA_QUALITY else return source.sizeBytes
        val ratio = min(1.0, relativeJpegSize(quality) / relativeJpegSize(sourceQuality))
        return (source.sizeBytes * ratio * target.pixels / sourcePixels).roundToLong()
    }

    fun plan(source: PhotoSource, preset: PhotoPreset, maxDimension: PhotoMaxDimension): Plan<PhotoPlan> {
        val mime = source.mimeType?.lowercase()
        if (mime !in SUPPORTED_MIME) return Plan.Skip(SkipReason.UNSUPPORTED_FORMAT)
        if (source.width <= 0 || source.height <= 0) return Plan.Skip(SkipReason.UNREADABLE)
        if (source.sizeBytes < MIN_PHOTO_BYTES) return Plan.Skip(SkipReason.ALREADY_SMALL)
        val target = targetDimensions(source.width, source.height, maxDimension)
        val ladder = if (preset.checkedAgainstOriginal) IDENTICAL_QUALITY_LADDER else listOf(preset.quality)
        val estimate = if (preset.checkedAgainstOriginal) estimateIdentical(source, target, ladder.first()) else estimateBytes(target, preset.quality)
        val minFraction = if (preset.checkedAgainstOriginal) IDENTICAL_PLAN_MIN_SAVING_FRACTION else CompressionPolicy.PLAN_MIN_SAVING_FRACTION
        if (!CompressionPolicy.worthTrying(source.sizeBytes, estimate, CompressionPolicy.MIN_PHOTO_SAVING_BYTES, minFraction)) {
            return Plan.Skip(SkipReason.NOT_WORTH_IT)
        }
        return Plan.Go(PhotoPlan(target, ladder.first(), estimate, ladder, preset.checkedAgainstOriginal))
    }
}

/** Thresholds for trying, keeping and discarding results, and for free space. */
object CompressionPolicy {
    /** An estimate must promise at least this fraction of savings before a file is tried. */
    const val PLAN_MIN_SAVING_FRACTION = 0.20

    /** A result is kept only when it is at least this fraction smaller than the original. */
    const val RESULT_MIN_SAVING_FRACTION = 0.10

    const val MIN_VIDEO_SAVING_BYTES = 2_000_000L
    const val MIN_PHOTO_SAVING_BYTES = 200_000L

    /** Free space always left untouched for the rest of the system. */
    const val FREE_SPACE_RESERVE_BYTES = 500_000_000L

    /** True when [estimateBytes] promises a meaningful saving over [originalBytes]. */
    fun worthTrying(originalBytes: Long, estimateBytes: Long, minSavingBytes: Long, minFraction: Double = PLAN_MIN_SAVING_FRACTION): Boolean {
        val saving = originalBytes - estimateBytes
        return saving >= minSavingBytes && saving >= originalBytes * minFraction
    }

    /** True when a finished output is small enough to keep under [rule]; otherwise it is discarded and the original kept. */
    fun keepResult(originalBytes: Long, outputBytes: Long, rule: KeepRule = KeepRule.MEANINGFULLY_SMALLER): Boolean = when (rule) {
        KeepRule.MEANINGFULLY_SMALLER -> outputBytes > 0 && outputBytes <= originalBytes * (1 - RESULT_MIN_SAVING_FRACTION)
        KeepRule.SMALLER -> outputBytes in 1 until originalBytes
        KeepRule.ANY -> outputBytes > 0
    }

    /**
     * Free space needed to process one item: the scratch output and its copy into the library exist at the same
     * time. Each is sized at twice the estimate (an encode can overshoot), but never more than the original, since a
     * result that large is discarded anyway. Plus the reserve.
     */
    fun requiredFreeBytes(originalBytes: Long, estimateBytes: Long): Long =
        2 * min(originalBytes, 2 * max(estimateBytes, 0L)) + FREE_SPACE_RESERVE_BYTES

    fun hasRoom(freeBytes: Long, originalBytes: Long, estimateBytes: Long): Boolean =
        freeBytes >= requiredFreeBytes(originalBytes, estimateBytes)
}
