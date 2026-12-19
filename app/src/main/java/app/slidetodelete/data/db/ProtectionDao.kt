package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A protected album with its current name (from the index when it is still there) and size. */
data class ProtectedBucketRow(
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    @ColumnInfo(name = "bucket_name") val bucketName: String?,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
)

/** One indexed album (any media type), for the "protect an album" picker. */
data class BucketChoiceRow(
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    @ColumnInfo(name = "bucket_name") val bucketName: String?,
    @ColumnInfo(name = "relative_path") val relativePath: String?,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
    @ColumnInfo(name = "is_protected") val isProtected: Boolean,
)

/** Protected albums, the "Protect favourites" switch and the reads the staging paths use to report skips. */
@Dao
interface ProtectionDao {

    @Query(
        """
        SELECT p.bucket_id AS bucket_id,
               COALESCE((SELECT x.bucket_name FROM media_item x WHERE x.bucket_id = p.bucket_id AND x.bucket_name IS NOT NULL LIMIT 1), p.bucket_name) AS bucket_name,
               (SELECT COUNT(*) FROM media_item x WHERE x.bucket_id = p.bucket_id) AS item_count,
               (SELECT COALESCE(SUM(x.size_bytes), 0) FROM media_item x WHERE x.bucket_id = p.bucket_id) AS total_bytes
        FROM protected_bucket p ORDER BY bucket_name COLLATE NOCASE ASC, p.bucket_id ASC
        """,
    )
    fun observeProtectedBuckets(): Flow<List<ProtectedBucketRow>>

    @Query("SELECT bucket_id FROM protected_bucket")
    fun observeProtectedBucketIds(): Flow<List<Long>>

    @Query(
        """
        SELECT m.bucket_id AS bucket_id, MAX(m.bucket_name) AS bucket_name, MIN(m.relative_path) AS relative_path,
               COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes,
               EXISTS (SELECT 1 FROM protected_bucket p WHERE p.bucket_id = m.bucket_id) AS is_protected
        FROM media_item m WHERE m.bucket_id IS NOT NULL
        GROUP BY m.bucket_id ORDER BY bucket_name COLLATE NOCASE ASC, m.bucket_id ASC
        """,
    )
    fun observeBucketChoices(): Flow<List<BucketChoiceRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBucket(row: ProtectedBucketEntity)

    @Query("DELETE FROM protected_bucket WHERE bucket_id = :bucketId")
    suspend fun deleteBucket(bucketId: Long)

    @Query("SELECT bucket_name FROM media_item WHERE bucket_id = :bucketId AND bucket_name IS NOT NULL LIMIT 1")
    suspend fun indexedBucketName(bucketId: Long): String?

    /** Null when the switch was never touched (the default, on). */
    @Query("SELECT protect_favorites FROM protection_setting WHERE id = 1")
    fun observeProtectFavorites(): Flow<Boolean?>

    @Upsert
    suspend fun upsertSetting(row: ProtectionSettingEntity)

    /** Removes staged rows of items that are protected now. Returns how many were un-staged. */
    @Query(MediaSql.UNSTAGE_PROTECTED)
    suspend fun unstageProtected(): Int

    /** Of [ids], the ones that are protected now. */
    @Query("SELECT m.id FROM media_item m WHERE m.id IN (:ids) AND ${MediaSql.IS_PROTECTED}")
    suspend fun protectedIds(ids: List<Long>): List<Long>
}
