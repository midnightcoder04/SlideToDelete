package app.slidetodelete.data.analysis

import app.slidetodelete.data.categories.CategoryDecision
import app.slidetodelete.data.db.MediaAnalysisEntity
import app.slidetodelete.data.db.MotionState
import app.slidetodelete.data.db.VisualState

/** The change stamp of an indexed item: an analysis row is reused only while both values are unchanged. */
data class ChangeStamp(val id: Long, val sizeBytes: Long, val dateModifiedSeconds: Long)

/** [dropIds]: rows to delete (media gone or changed); [valid]: rows that can be reused, by media id. */
data class CachePlan(val dropIds: List<Long>, val valid: Map<Long, MediaAnalysisEntity>)

object AnalysisCachePlanner {

    /** Splits cached rows into reusable and dropped ones: dropped when the item left the index or its stamp changed. */
    fun plan(media: Collection<ChangeStamp>, cached: Collection<MediaAnalysisEntity>): CachePlan {
        val stamps = media.associateBy { it.id }
        val drop = ArrayList<Long>()
        val valid = HashMap<Long, MediaAnalysisEntity>(cached.size)
        for (row in cached) {
            val stamp = stamps[row.mediaId]
            if (stamp == null || stamp.sizeBytes != row.sizeBytes || stamp.dateModifiedSeconds != row.dateModifiedSeconds) {
                drop += row.mediaId
            } else {
                valid[row.mediaId] = row
            }
        }
        drop.sort()
        return CachePlan(drop, valid)
    }

    /** True when a photo has no visual signals for its current stamp. Failures are retried by `AnalysisDao.resetAnalysis`. */
    fun needsVisual(isPhoto: Boolean, row: MediaAnalysisEntity?): Boolean =
        isPhoto && (row == null || row.visualState == VisualState.PENDING)

    /** Photo formats a motion photo can come in: JPEG (converted) and HEIC/HEIF (detected, not converted). */
    val MOTION_MIME_TYPES = setOf("image/jpeg", "image/heic", "image/heif")

    /** True when a JPEG or HEIC photo has not been checked for an embedded clip under its current stamp. */
    fun needsMotion(mimeType: String?, row: MediaAnalysisEntity?): Boolean =
        mimeType?.lowercase() in MOTION_MIME_TYPES && (row == null || row.motionState == MotionState.PENDING)

    /**
     * True when a photo has no category computed with the current classifier, map and rules ([version], normally
     * `CategoryRegistry.version`). A row from an older version is recomputed, so a new model or a category switched
     * off never leaves stale labels behind. Only photos (not screenshots or animations) are classified.
     */
    fun needsCategory(isPhoto: Boolean, row: MediaAnalysisEntity?, version: Int): Boolean =
        isPhoto && (row == null || row.categoryVersion != version)

    /** [row] with [decision] recorded under [version]; a null decision (the photo could not be read) stores "none". */
    fun withCategory(row: MediaAnalysisEntity, decision: CategoryDecision?, version: Int, nowMillis: Long): MediaAnalysisEntity =
        row.copy(
            category = decision?.category?.key,
            categoryScore = decision?.category?.let { decision.score.toDouble() },
            categoryVersion = version,
            updatedAtMillis = nowMillis,
        )

    /** An empty row for [stamp], to be filled in by the analyzer. */
    fun freshRow(stamp: ChangeStamp, nowMillis: Long) =
        MediaAnalysisEntity(stamp.id, stamp.sizeBytes, stamp.dateModifiedSeconds, updatedAtMillis = nowMillis)
}
