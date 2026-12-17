package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.slidetodelete.data.media.MediaType
import kotlinx.coroutines.flow.Flow

/** Count and total size for one media type. */
data class TypeTotal(
    @ColumnInfo(name = "media_type") val mediaType: MediaType,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
)

/** Aggregate for one MediaStore bucket (folder). [coverUri] is the most recently added item in it. */
data class FolderTotal(
    @ColumnInfo(name = "bucket_id") val bucketId: Long?,
    @ColumnInfo(name = "bucket_name") val bucketName: String?,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
    @ColumnInfo(name = "latest_added_seconds") val latestAddedSeconds: Long,
    @ColumnInfo(name = "cover_uri") val coverUri: String,
)

@Dao
abstract class MediaDao {

    @Query("SELECT * FROM media_item")
    abstract suspend fun getAll(): List<MediaEntity>

    @Upsert
    protected abstract suspend fun upsert(items: List<MediaEntity>)

    @Query("DELETE FROM media_item WHERE id IN (:ids)")
    protected abstract suspend fun deleteByIds(ids: List<Long>)

    /** Applies an index diff atomically, chunked to stay under SQLite's bound-variable limit. */
    @Transaction
    open suspend fun apply(upserts: List<MediaEntity>, removedIds: List<Long>) {
        removedIds.chunked(CHUNK).forEach { deleteByIds(it) }
        upserts.chunked(CHUNK).forEach { upsert(it) }
    }

    @Query("SELECT COUNT(*) FROM media_item")
    abstract fun observeCount(): Flow<Int>

    @Query(
        """
        SELECT media_type, COUNT(*) AS item_count, COALESCE(SUM(size_bytes), 0) AS total_bytes
        FROM media_item GROUP BY media_type
        """,
    )
    abstract fun observeTypeTotals(): Flow<List<TypeTotal>>

    // SQLite returns the bare `uri` column from the row that produced MAX(date_added_seconds).
    @Query(
        """
        SELECT bucket_id, bucket_name, COUNT(*) AS item_count, COALESCE(SUM(size_bytes), 0) AS total_bytes,
               MAX(date_added_seconds) AS latest_added_seconds, uri AS cover_uri
        FROM media_item GROUP BY bucket_id ORDER BY total_bytes DESC LIMIT :limit
        """,
    )
    abstract fun observeLargestFolders(limit: Int): Flow<List<FolderTotal>>

    private companion object {
        const val CHUNK = 500
    }
}
