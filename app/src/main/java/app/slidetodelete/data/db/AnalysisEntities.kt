package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Cached per-item analysis signals (schema v4). A row is valid only while its change stamp ([sizeBytes] and
 * [dateModifiedSeconds]) equals the media_item row's; readers join on the stamp and the analyzer drops stale
 * rows, so nothing is reused after a file changes. Rows whose media left the index are pruned by the analyzer.
 *
 * Hashes are computed lazily: [partialHash] only for items that share their size with another item,
 * [fullHash] only for items that also share the partial hash. A duplicate is only ever claimed on [fullHash], and
 * only when [hashSource] is `HashSource.ORIGINAL` (schema v5: hashes of location-redacted bytes are not trusted).
 */
@Entity(tableName = "media_analysis")
data class MediaAnalysisEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "date_modified_seconds") val dateModifiedSeconds: Long,
    @ColumnInfo(name = "partial_hash") val partialHash: String? = null,
    @ColumnInfo(name = "full_hash") val fullHash: String? = null,
    /** Reading the content failed for this stamp; tried again after a day or when the user asks. */
    @ColumnInfo(name = "hash_failed") val hashFailed: Boolean = false,
    /** One of `HashSource`; added in schema v5, where every older hash was wiped. */
    @ColumnInfo(name = "hash_source", defaultValue = "0") val hashSource: Int = 0,
    /** One of [VisualState]. */
    @ColumnInfo(name = "visual_state") val visualState: Int = VisualState.PENDING,
    /** 64-bit difference hash; null for non-photos, failures and flat images (no usable structure). */
    val dhash: Long? = null,
    /** Variance of the Laplacian on the normalised grey image; higher is sharper. */
    val sharpness: Double? = null,
    /** Mean luminance, 0..255. */
    val luminance: Double? = null,
    @ColumnInfo(name = "updated_at_millis") val updatedAtMillis: Long,
    /** One of [MotionState] (schema v9); only JPEG and HEIC photos are checked. */
    @ColumnInfo(name = "motion_state", defaultValue = "0") val motionState: Int = MotionState.PENDING,
    /** Bytes of the embedded clip of a motion photo: what turning it into a still saves. */
    @ColumnInfo(name = "motion_video_bytes") val motionVideoBytes: Long? = null,
    /** For [MotionState.UNSUPPORTED]: the `MotionUnsupported` name. */
    @ColumnInfo(name = "motion_unsupported") val motionUnsupported: String? = null,
    /**
     * On-device photo category (schema v11): a `PhotoCategory.key`, or null for "none" (nothing confident, not a photo,
     * or the picture could not be read). Only meaningful while [categoryVersion] equals `CategoryRegistry.version`.
     */
    val category: String? = null,
    /** The category's score, 0..1; null when [category] is null. */
    @ColumnInfo(name = "category_score") val categoryScore: Double? = null,
    /** `CategoryRegistry.version` the category was computed with; 0 = not classified yet. Other values are recomputed. */
    @ColumnInfo(name = "category_version", defaultValue = "0") val categoryVersion: Int = 0,
)

/** Motion-photo check of one photo (schema v9). */
object MotionState {
    const val PENDING = 0

    /** Not a motion photo (or not a JPEG/HEIC photo). */
    const val NONE = 1

    /** A motion photo that can be turned into a still. */
    const val CONVERTIBLE = 2

    /** A motion photo in a format the app does not convert. */
    const val UNSUPPORTED = 3

    /** The file could not be read; tried again after a day or when the user asks. */
    const val FAILED = 4
}

object VisualState {
    const val PENDING = 0
    const val DONE = 1
    const val FAILED = 2
}

/**
 * Membership of a named id-set (schema v4): smart-cleanup results that are not expressible as a filter
 * (duplicate groups, similar groups, ranked lists). Browse and swipe decks reach them through the
 * `smartSet` filter, which joins on this table instead of binding id lists.
 */
@Entity(tableName = "smart_set_member", primaryKeys = ["set_key", "media_id"])
data class SmartSetMemberEntity(
    @ColumnInfo(name = "set_key") val setKey: String,
    @ColumnInfo(name = "media_id") val mediaId: Long,
)
