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
    /** The album is protected (shown with a shield; nothing in it is proposed for cleanup). */
    @ColumnInfo(name = "is_protected") val isProtected: Boolean = false,
)

/**
 * On `@Transaction` with plain reads, here and in the other DAOs: Android hands out a long result in windows and runs the
 * query again for each one. Without a transaction another writer (the indexer, dropping what left the library) can
 * shorten the result in between, and reading the next window then crashes.
 */
@Dao
abstract class MediaDao {

    @Transaction
    @Query("SELECT * FROM media_item")
    abstract suspend fun getAll(): List<MediaEntity>

    @Upsert
    protected abstract suspend fun upsert(items: List<MediaEntity>)

    @Query("DELETE FROM media_item WHERE id IN (:ids)")
    protected abstract suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM staged_deletion WHERE media_id IN (:ids)")
    protected abstract suspend fun unstageByIds(ids: List<Long>)

    @Query(MediaSql.UNSTAGE_PROTECTED)
    protected abstract suspend fun unstageProtected(): Int

    /**
     * Applies an index diff atomically, chunked to stay under SQLite's bound-variable limit. An item that became a
     * favourite (or moved into a protected album) since it was staged is un-staged in the same transaction. So are
     * [leftScopeIds], items that still exist but are no longer in a chosen folder; what was kept there stays remembered.
     */
    @Transaction
    open suspend fun apply(upserts: List<MediaEntity>, removedIds: List<Long>, leftScopeIds: List<Long> = emptyList()) {
        leftScopeIds.chunked(CHUNK).forEach { unstageByIds(it) }
        removedIds.chunked(CHUNK).forEach { deleteByIds(it) }
        upserts.chunked(CHUNK).forEach { upsert(it) }
        if (upserts.isNotEmpty()) unstageProtected()
    }

    /** Photos and videos in the index (audio is not part of "the library" counts). */
    @Query(MediaSqlQueries.VISUAL_COUNT)
    abstract fun observeCount(): Flow<Int>

    /** Count and size per type, audio included (MediaBreakdown keeps them apart). */
    @Query(MediaSqlQueries.TYPE_TOTALS)
    abstract fun observeTypeTotals(): Flow<List<TypeTotal>>

    /**
     * Largest photo and video folders (Home and the Folders overview, which open Browse; audio has its own screen).
     * SQLite returns the bare `uri` column from the row that produced MAX(date_added_seconds).
     */
    @Query(MediaSqlQueries.LARGEST_FOLDERS)
    abstract fun observeLargestFolders(limit: Int): Flow<List<FolderTotal>>

    private companion object {
        const val CHUNK = 500
    }
}

/** SQL shared by [MediaDao] and the tests that run it on the exported schema. */
object MediaSqlQueries {
    const val VISUAL_COUNT = "SELECT COUNT(*) FROM media_item m WHERE ${MediaSql.IS_VISUAL}"

    const val TYPE_TOTALS =
        "SELECT media_type, COUNT(*) AS item_count, COALESCE(SUM(size_bytes), 0) AS total_bytes FROM media_item GROUP BY media_type"

    const val LARGEST_FOLDERS = """
        SELECT m.bucket_id AS bucket_id, m.bucket_name AS bucket_name, COUNT(*) AS item_count,
               COALESCE(SUM(m.size_bytes), 0) AS total_bytes, MAX(m.date_added_seconds) AS latest_added_seconds,
               m.uri AS cover_uri, ${MediaSql.IN_PROTECTED_BUCKET} AS is_protected
        FROM media_item m WHERE ${MediaSql.IS_VISUAL} GROUP BY m.bucket_id ORDER BY total_bytes DESC LIMIT :limit
    """
}
