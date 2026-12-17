package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.slidetodelete.data.compress.JobState
import app.slidetodelete.data.compress.OriginalState
import app.slidetodelete.data.media.MediaType

/**
 * One item of the compression queue (schema v5). Persisted so the queue survives the app being killed, and so a
 * crash mid-item can be cleaned up: [outputUri] is recorded *before* any byte is written to the new media item,
 * which lets the next run remove a partial output it created itself.
 *
 * [originalSizeBytes] and [originalModifiedSeconds] are the original's change stamp when queued; an item whose
 * original changed since is skipped. The original is only ever disposed of (through DeletionEngine, from the UI)
 * once [state] is DONE, which requires a verified, published output.
 */
@Entity(tableName = "compress_job", indices = [Index("state"), Index("media_id")])
data class CompressJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "media_type") val mediaType: MediaType,
    val uri: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "original_size_bytes") val originalSizeBytes: Long,
    @ColumnInfo(name = "original_modified_seconds") val originalModifiedSeconds: Long,
    /** VideoPreset or PhotoPreset key. */
    val preset: String,
    /** PhotoMaxDimension key; unused for videos. */
    @ColumnInfo(name = "max_dimension") val maxDimension: String,
    val state: JobState,
    /** SkipReason or FailReason name, for SKIPPED and FAILED. */
    val reason: String? = null,
    @ColumnInfo(name = "estimated_bytes") val estimatedBytes: Long,
    @ColumnInfo(name = "output_uri") val outputUri: String? = null,
    @ColumnInfo(name = "output_size_bytes") val outputSizeBytes: Long? = null,
    @ColumnInfo(name = "original_state") val originalState: OriginalState = OriginalState.UNTOUCHED,
    /** How often processing started; an item interrupted by process death twice is failed, not retried forever. */
    val attempts: Int = 0,
    @ColumnInfo(name = "created_at_millis") val createdAtMillis: Long,
    @ColumnInfo(name = "updated_at_millis") val updatedAtMillis: Long,
) {
    /** Bytes the copy saves over the original; null until DONE. */
    val savedBytes: Long? get() = outputSizeBytes?.let { originalSizeBytes - it }
}
