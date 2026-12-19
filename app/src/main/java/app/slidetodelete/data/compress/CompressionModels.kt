package app.slidetodelete.data.compress

/**
 * Video quality presets. [key] is persisted (settings, queued jobs); never change it.
 *
 * Balanced keeps the resolution and lowers the bitrate; Smaller caps the short side at 1080 px (1080p); Smallest
 * caps it at 720 px. [bitsPerPixel] is the HEVC target in bits per pixel per frame; H.264 gets
 * [VideoMath.H264_FACTOR] times more. [maxSourceFraction] caps the target relative to the source's own video
 * bitrate, so an already efficient file is still made meaningfully smaller or skipped.
 */
enum class VideoPreset(val key: String, val maxShortSide: Int?, val bitsPerPixel: Double, val maxSourceFraction: Double) {
    BALANCED("balanced", maxShortSide = null, bitsPerPixel = 0.075, maxSourceFraction = 0.6),
    SMALLER("smaller", maxShortSide = 1080, bitsPerPixel = 0.065, maxSourceFraction = 0.5),
    SMALLEST("smallest", maxShortSide = 720, bitsPerPixel = 0.055, maxSourceFraction = 0.4),
    ;

    companion object {
        val DEFAULT = BALANCED
        fun fromKey(key: String?): VideoPreset = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * Photo presets; every output is a JPEG. [key] is persisted (settings, queued jobs); never change it.
 *
 * [LOOKS_IDENTICAL] (the default) keeps a result only when [Similarity] finds it matches the original, trying the
 * qualities of [PhotoMath.IDENTICAL_QUALITY_LADDER] in turn; [quality] is its first rung. The other presets are the
 * smaller alternatives: one encode at their quality, not checked against the original.
 */
enum class PhotoPreset(val key: String, val quality: Int, val checkedAgainstOriginal: Boolean) {
    LOOKS_IDENTICAL("identical", PhotoMath.IDENTICAL_QUALITY_LADDER.first(), checkedAgainstOriginal = true),
    HIGH("high", 85, checkedAgainstOriginal = false),
    MEDIUM("medium", 75, checkedAgainstOriginal = false),
    LOW("low", 60, checkedAgainstOriginal = false),
    ;

    companion object {
        val DEFAULT = LOOKS_IDENTICAL
        fun fromKey(key: String?): PhotoPreset = entries.firstOrNull { it.key == key } ?: DEFAULT

        /**
         * Version of the stored photo preset preference. Version 1 (no version stored) had HIGH as the default and
         * wrote it back whenever any compression setting changed, so a stored "high" there means "never chose".
         */
        const val PREF_VERSION = 2

        /**
         * The preset for a stored [key] written under preference [version] (null: written before versions existed).
         * Users who still had the old default get the new one; any other stored choice is kept as it is.
         */
        fun fromStored(key: String?, version: Int?): PhotoPreset =
            if ((version ?: 1) < PREF_VERSION && key == HIGH.key) DEFAULT else fromKey(key)
    }
}

/** Optional cap on a photo's long edge. [key] is persisted. */
enum class PhotoMaxDimension(val key: String, val pixels: Int?) {
    ORIGINAL("original", null),
    PX_4096("4096", 4096),
    PX_3072("3072", 3072),
    PX_2048("2048", 2048),
    ;

    companion object {
        val DEFAULT = ORIGINAL
        fun fromKey(key: String?): PhotoMaxDimension = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** What happens to an original once its compressed copy is saved and verified. [key] is persisted. */
enum class OriginalHandling(val key: String) {
    /** Default: the original goes to the system trash through DeletionEngine (recoverable for 30 days). */
    TRASH("trash"),

    /** Keep both files. */
    KEEP_BOTH("keep"),
    ;

    companion object {
        val DEFAULT = TRASH
        fun fromKey(key: String?): OriginalHandling = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** The compression settings (Settings screen, defaults for new batches). */
data class CompressionSettings(
    val videoPreset: VideoPreset = VideoPreset.DEFAULT,
    val photoPreset: PhotoPreset = PhotoPreset.DEFAULT,
    val photoMaxDimension: PhotoMaxDimension = PhotoMaxDimension.DEFAULT,
    val originals: OriginalHandling = OriginalHandling.DEFAULT,
)

/** Video codec of the output. HEVC is preferred; H.264 when the device has no HEVC encoder. */
enum class VideoCodec { HEVC, H264 }

/** How HDR input is handled. */
enum class HdrHandling {
    /** SDR input: nothing to do. */
    NONE,

    /** Keep HDR (HEVC 10-bit encoder with HDR editing support). */
    KEEP,

    /** Tone-map to SDR with OpenGL, so the result is not washed out. */
    TONE_MAP_OPEN_GL,

    /** Tone-map to SDR with MediaCodec (Android 12+ devices that support it). */
    TONE_MAP_MEDIACODEC,
}

/** Why an item was not compressed. Stored by name in `compress_job.reason`; never rename. */
enum class SkipReason {
    /** The file is gone or no longer in the library. */
    GONE,

    /** The file changed after it was queued. */
    CHANGED,

    /** Not a JPEG/PNG photo or a video the app handles (RAW/DNG, GIF, WebP, HEIC...). */
    UNSUPPORTED_FORMAT,

    /** Animated PNG: re-encoding would keep only the first frame. */
    ANIMATED,

    /** Motion photo: re-encoding would drop the embedded video. */
    MOTION_PHOTO,

    /** PNG with transparency: JPEG cannot keep it. */
    HAS_TRANSPARENCY,

    /** Already small; not worth touching. */
    ALREADY_SMALL,

    /** The estimate is not meaningfully smaller than the original. */
    NOT_WORTH_IT,

    /** The result was larger or not at least 10% smaller; it was discarded. */
    RESULT_NOT_SMALLER,

    /** Duration or dimensions could not be read. */
    UNREADABLE,

    /** HDR video that can neither be kept as HDR nor tone-mapped on this device. */
    HDR_UNSUPPORTED,

    /** Original bytes (with location data) are not readable, so the copy would lose GPS data. */
    NEEDS_LOCATION_ACCESS,

    /** The folder does not accept new media of this type. */
    FOLDER_NOT_WRITABLE,

    /** "Looks identical": no copy matched the original closely enough, even at the highest quality tried. */
    NOT_IDENTICAL,

    /** "Looks identical": Ultra HDR / gain-map photo, whose HDR part the check cannot compare. */
    GAIN_MAP,

    /** "Looks identical": wide-gamut, non-sRGB or high-bit-depth photo, whose colours could not be shown to survive. */
    COLOR_PROFILE,

    /** Motion photo to still: the file is no longer a motion photo (edited since it was listed). */
    NOT_MOTION_PHOTO,

    /** Motion photo to still: a format this app does not convert (Samsung trailer, HEIC, extended XMP, odd layout). */
    MOTION_UNSUPPORTED,

    /** Trim: the kept range no longer fits the video, or is shorter than the minimum. */
    TRIM_RANGE,
}

/** Why a compression failed. Stored by name in `compress_job.reason`; never rename. */
enum class FailReason {
    /** The encoder reported an error. */
    ENCODER_ERROR,

    /** The output did not pass verification; it was discarded. */
    VERIFICATION_FAILED,

    /** Writing the new media item failed; the partial output was removed. */
    WRITE_FAILED,

    /** The app was killed mid-item more than once. */
    INTERRUPTED,

    /** Anything else. */
    UNEXPECTED,
}
