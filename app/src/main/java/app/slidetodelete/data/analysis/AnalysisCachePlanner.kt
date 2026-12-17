package app.slidetodelete.data.analysis

import app.slidetodelete.data.db.MediaAnalysisEntity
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

    /** True when a photo has no visual signals for its current stamp. Failures are not retried until it changes. */
    fun needsVisual(isPhoto: Boolean, row: MediaAnalysisEntity?): Boolean =
        isPhoto && (row == null || row.visualState == VisualState.PENDING)

    /** An empty row for [stamp], to be filled in by the analyzer. */
    fun freshRow(stamp: ChangeStamp, nowMillis: Long) =
        MediaAnalysisEntity(stamp.id, stamp.sizeBytes, stamp.dateModifiedSeconds, updatedAtMillis = nowMillis)
}
