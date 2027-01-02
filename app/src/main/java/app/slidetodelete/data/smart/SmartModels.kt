package app.slidetodelete.data.smart

import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.data.media.MediaItem
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** Every card of the cleanup hub. [key] is used in navigation and smart-set keys; never change it. */
enum class SmartCard(val key: String, val usesAnalysis: Boolean = false, val nonMedia: Boolean = false) {
    DUPLICATES("duplicates", usesAnalysis = true),
    SIMILAR("similar", usesAnalysis = true),
    BLURRY("blurry", usesAnalysis = true),
    DARK("dark", usesAnalysis = true),
    SCREENSHOTS("screenshots"),
    SCREEN_RECORDINGS("recordings"),
    CHAT_MEDIA("chat"),
    LARGE_VIDEOS("large_videos"),
    LONG_VIDEOS("long_videos"),

    /** Motion photos whose clip can be dropped (a still is made, not a re-encode). Found by the analysis. */
    MOTION_PHOTOS("motion_photos", usesAnalysis = true),
    DOWNLOADS("downloads", nonMedia = true),
    EMPTY_FOLDERS("empty_folders", nonMedia = true),

    /** Identical files of any type in granted folders (all shared storage with all-files access). Phase E. */
    DUPLICATE_FILES("duplicate_files", nonMedia = true),

    /**
     * One on-device photo category (documents, food, ...). Not a hub card of its own: the hub shows a Categories
     * section built from `CategoryRegistry`, and each row opens this card's result view for one category.
     */
    CATEGORY("category", usesAnalysis = true),
    ;

    /** Key of the id-set this card's results are written to for Browse and swipe decks. */
    val setKey: String get() = SET_PREFIX + key

    companion object {
        const val SET_PREFIX = "smart:"

        fun fromKey(key: String): SmartCard? = entries.firstOrNull { it.key == key }

        /** The card a smart-set key belongs to, or null for unknown keys. */
        fun fromSetKey(setKey: String): SmartCard? =
            if (setKey.startsWith(SET_PREFIX)) fromKey(setKey.removePrefix(SET_PREFIX)) else null
    }
}

/** Age presets for old screenshots and screen recordings: items older than this. */
enum class AgePreset {
    DAYS_30, MONTHS_6, YEAR_1;

    fun cutoffMillis(now: Instant, zone: ZoneId): Long {
        val today = now.atZone(zone)
        return when (this) {
            DAYS_30 -> today.minusDays(30)
            MONTHS_6 -> today.minusMonths(6)
            YEAR_1 -> today.minusYears(1)
        }.toInstant().toEpochMilli()
    }
}

/**
 * Maps the 0..1 sensitivity sliders to score thresholds. Higher sensitivity flags more items. The ranges are
 * first guesses from synthetic tests and need tuning on real libraries.
 */
object Sensitivity {
    const val DEFAULT_BLUR = 0.4f
    const val DEFAULT_DARK = 0.33f
    private const val BLUR_MIN = 10.0
    private const val BLUR_MAX = 400.0
    private const val DARK_MIN = 5.0
    private const val DARK_MAX = 65.0

    /** Photos whose sharpness is below this count as blurry. Log scale: the score spans orders of magnitude. */
    fun blurThreshold(sensitivity: Float): Double {
        val s = sensitivity.coerceIn(0f, 1f).toDouble()
        return BLUR_MIN * Math.pow(BLUR_MAX / BLUR_MIN, s)
    }

    /** Photos whose mean luminance (0..255) is below this count as dark. */
    fun darkThreshold(sensitivity: Float): Double = DARK_MIN + sensitivity.coerceIn(0f, 1f) * (DARK_MAX - DARK_MIN)

    private const val DARK_DETAIL_MIN = 50.0
    private const val DARK_DETAIL_MAX = 5_000.0

    /**
     * A dark photo must also be nearly featureless: its sharpness (Laplacian variance, the same score as the blur
     * check) below this. Mean luminance alone also flags dark-mode screenshots and memes (white text on black),
     * whose text edges score in the thousands, while an accidental black shot is only sensor and JPEG noise (tens).
     * Log scale like [blurThreshold]; the slider loosens it together with [darkThreshold].
     */
    fun darkMaxDetail(sensitivity: Float): Double {
        val s = sensitivity.coerceIn(0f, 1f).toDouble()
        return DARK_DETAIL_MIN * Math.pow(DARK_DETAIL_MAX / DARK_DETAIL_MIN, s)
    }
}

/**
 * One media result row with the user's existing decision. [isProtected]: a favourite (while "Protect favourites" is on)
 * or in a protected album. Protected items only ever appear inside duplicate and similar groups, never pre-selected.
 */
data class SmartItem(val item: MediaItem, val isKept: Boolean, val isProtected: Boolean = false) {
    val id: Long get() = item.id

    /** Never pre-selected or staged in bulk: the user kept it, or it is protected. */
    val isSpared: Boolean get() = isKept || isProtected
}

/**
 * Identical files (full content hash match). [defaultKeeperId] follows [KeeperRules.chooseKeeper], taken among the
 * protected copies when there are any, so a protected copy is the one that stays.
 */
data class DuplicateGroup(val hash: String, val items: List<SmartItem>, val defaultKeeperId: Long) {
    /** Bytes freed by removing every copy except [keeperId] and anything kept or protected. */
    fun reclaimable(keeperId: Long = defaultKeeperId): Long = removable(keeperId).sumOf { it.item.sizeBytes }

    /** Copies that "stage all duplicates" would stage: not the keeper, not kept by the user, not protected. */
    fun removable(keeperId: Long = defaultKeeperId): List<SmartItem> = items.filter { it.id != keeperId && !it.isSpared }
}

/** Near-identical photos taken close together. [bestId] is the sharpest. [key] is the first member's id. */
data class SimilarGroup(val key: Long, val items: List<SmartItem>, val bestId: Long, val sharpness: Map<Long, Double?>) {
    /** What "keep best only" would select. Kept and protected items are never selected. */
    fun allButBest(): List<SmartItem> = items.filter { it.id != bestId && !it.isSpared }
}

/**
 * What Home says about similar photos: [count] shots besides the best of their group, taking [bytes]. [coverUri] is the
 * best shot of the newest group. [complete]: every photo has been checked, so an empty result is final.
 */
@Serializable
data class SimilarSummary(val groups: Int, val count: Int, val bytes: Long, val coverUri: String?, val complete: Boolean, val photoCount: Int) {
    /** There is something to clear, or photos left to check for it. */
    val worthShowing: Boolean get() = photoCount > 0 && (count > 0 || !complete)
}

/** [detail] is the photo's sharpness where a ranking needs it as a second signal (dark photos), else null. */
data class ScoredItem(val item: SmartItem, val score: Double, val detail: Double? = null)

data class ChatItem(val item: SmartItem, val chat: ChatMedia)

/**
 * Everything the cleanup hub and its result views show, computed from one read of the index plus the analysis
 * cache. Staged items are left out everywhere (they already wait in Review); kept items are left out of lists
 * but stay in duplicate and similar groups, where they are never pre-selected.
 */
data class SmartSnapshot(
    val photoCount: Int,
    val photosAnalyzed: Int,
    val duplicates: List<DuplicateGroup>,
    /**
     * Items that share their size with another item but could not be checked for exact duplicates because Android
     * withheld their original bytes (no ACCESS_MEDIA_LOCATION). Shown in the duplicates view, never silently dropped.
     */
    val duplicatesUnverifiable: Int = 0,
    val similar: List<SimilarGroup>,
    /** Analysed photos by sharpness, least sharp first (dark photos excluded). */
    val bySharpness: List<ScoredItem>,
    /** Analysed photos by luminance, darkest first, with their sharpness as [ScoredItem.detail]. */
    val byLuminance: List<ScoredItem>,
    /** Oldest first. */
    val screenshots: List<SmartItem>,
    val recordings: List<SmartItem>,
    /** Largest first. */
    val chat: List<ChatItem>,
    /** Largest first, up to [SmartAnalysis.TOP_N]. */
    val largeVideos: List<SmartItem>,
    /** Longest first, up to [SmartAnalysis.TOP_N]. */
    val longVideos: List<SmartItem>,
    /** Convertible motion photos, largest clip first; [ScoredItem.score] is the clip's size in bytes. */
    val motionPhotos: List<ScoredItem> = emptyList(),
    /** Motion photos in a format this app does not convert (Samsung trailer, HEIC, extended XMP, ...). */
    val motionUnsupported: Int = 0,
    /**
     * Per enabled category, its listable photos (not kept, staged or protected) with their score, most confident
     * first. Every stored score is at least the category's minimum; the result view cuts at its slider.
     */
    val categories: Map<PhotoCategory, List<ScoredItem>> = emptyMap(),
    /** Photos classified under the current classifier version (with or without a category). */
    val photosCategorised: Int = 0,
    /** Photos and videos in the index, whatever was decided about them. */
    val itemCount: Int = photoCount,
    /** The duplicate check still has files to read. */
    val duplicatesPending: Boolean = false,
    /** Photos that could not be opened: counted as analysed, but nothing is known about them. */
    val photosUnreadable: Int = 0,
    /** Photos left out of every suggestion because the user kept or protected them. */
    val photosSpared: Int = 0,
) {
    val analysisComplete: Boolean get() = photosAnalyzed >= photoCount

    val categoriesComplete: Boolean get() = photosCategorised >= photoCount
}

/** Live "N items, X reclaimable" for one card. */
data class CardSummary(val count: Int, val bytes: Long)

