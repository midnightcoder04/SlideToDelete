package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import app.slidetodelete.data.media.MediaType
import kotlinx.coroutines.flow.Flow

/** What the analyzer needs to know about one indexed item (built by `SmartQueries.analysisTargets`). */
data class AnalysisTargetRow(
    val id: Long,
    @ColumnInfo(name = "media_type") val mediaType: MediaType,
    val uri: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "date_modified_seconds") val dateModifiedSeconds: Long,
    @ColumnInfo(name = "effective_date") val effectiveDateMillis: Long,
    /** MediaKind.PHOTO: an image that is neither a screenshot nor animated. Only these get visual signals. */
    @ColumnInfo(name = "is_photo") val isPhoto: Boolean,
    @ColumnInfo(name = "mime_type") val mimeType: String? = null,
)

/** An indexed item with its (stamp-valid) analysis and decision flags, for the smart-cleanup computations. */
data class SmartRow(
    @Embedded val media: MediaEntity,
    /** Only set when hashed from original bytes. */
    @ColumnInfo(name = "full_hash") val fullHash: String?,
    /** `HashSource`, or null without an analysis row. */
    @ColumnInfo(name = "hash_source") val hashSource: Int?,
    val dhash: Long?,
    val sharpness: Double?,
    val luminance: Double?,
    /** Null when there is no valid analysis row. */
    @ColumnInfo(name = "visual_state") val visualState: Int?,
    @ColumnInfo(name = "is_photo") val isPhoto: Boolean,
    @ColumnInfo(name = "is_screenshot") val isScreenshot: Boolean,
    @ColumnInfo(name = "is_recording") val isRecording: Boolean,
    @ColumnInfo(name = "is_kept") val isKept: Boolean,
    @ColumnInfo(name = "is_staged") val isStaged: Boolean,
    /** Favourite (while protected) or in a protected album: never listed, never pre-selected in a group. */
    @ColumnInfo(name = "is_protected") val isProtected: Boolean = false,
    /** `MotionState`, or null without a valid analysis row (schema v9). */
    @ColumnInfo(name = "motion_state") val motionState: Int? = null,
    @ColumnInfo(name = "motion_video_bytes") val motionVideoBytes: Long? = null,
    /** `PhotoCategory.key` under the current classifier version, else null (schema v11). */
    val category: String? = null,
    @ColumnInfo(name = "category_score") val categoryScore: Double? = null,
    /** True when the photo was classified with the current version (with or without a category). */
    @ColumnInfo(name = "is_categorised") val isCategorised: Boolean = false,
)

/** Number of photos per stored category under one classifier version. */
data class CategoryCountRow(val category: String, val count: Int)

/** Analysis cache, smart-cleanup reads and the id-set table. Never touches user files. */
@Dao
interface AnalysisDao {

    @Transaction
    @RawQuery
    suspend fun smartRows(query: SupportSQLiteQuery): List<SmartRow>

    @Transaction
    @RawQuery
    suspend fun analysisTargets(query: SupportSQLiteQuery): List<AnalysisTargetRow>

    @Transaction
    @Query("SELECT * FROM media_analysis")
    suspend fun allAnalysis(): List<MediaAnalysisEntity>

    @Upsert
    suspend fun upsertAnalysis(rows: List<MediaAnalysisEntity>)

    @Query("DELETE FROM media_analysis WHERE media_id IN (:ids)")
    suspend fun deleteAnalysis(ids: List<Long>)

    @Transaction
    @RawQuery(
        observedEntities = [
            MediaEntity::class, MediaAnalysisEntity::class, KeepDecisionEntity::class, StagedDeletionEntity::class,
            ProtectedBucketEntity::class, ProtectionSettingEntity::class, FavoriteRequestEntity::class,
        ],
    )
    fun observeSmartRows(query: SupportSQLiteQuery): Flow<List<SmartRow>>

    // --- Id sets -----------------------------------------------------------------------------------

    @Query("DELETE FROM smart_set_member WHERE set_key = :setKey")
    suspend fun clearSet(setKey: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSetMembers(rows: List<SmartSetMemberEntity>)

    /** Replaces the members of [setKey], chunked so no statement binds more than a few hundred values. */
    @Transaction
    suspend fun replaceSet(setKey: String, ids: List<Long>) {
        clearSet(setKey)
        ids.distinct().chunked(CHUNK).forEach { chunk -> insertSetMembers(chunk.map { SmartSetMemberEntity(setKey, it) }) }
    }

    @Query("SELECT COUNT(*) FROM media_analysis WHERE visual_state != 0")
    fun observeAnalyzedCount(): Flow<Int>

    /**
     * Stored categories with their photo counts under [version] (any score). Cheap enough to observe: the deck picker
     * only offers a category deck once analysis has found something for it.
     */
    @Query(
        "SELECT category, COUNT(*) AS count FROM media_analysis WHERE category IS NOT NULL AND category_version = :version " +
            "GROUP BY category",
    )
    fun observeCategoryCounts(version: Int): Flow<List<CategoryCountRow>>

    private companion object {
        const val CHUNK = 400
    }
}
