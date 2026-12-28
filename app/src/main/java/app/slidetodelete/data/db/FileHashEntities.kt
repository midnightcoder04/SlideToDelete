package app.slidetodelete.data.db

import androidx.room.Transaction
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Cached content hashes of files for "Duplicate files" (schema v10). [location] is the stable identity: an absolute
 * path, a document URI, or `media:<id>` for an indexed media item hashed to find cross-kind copies. A row is only
 * valid while [sizeBytes] and [modifiedMillis] equal the file's current values; otherwise it is hashed again, so an
 * unchanged file is never re-read. Same hash scheme as `media_analysis` (ContentHasher: SHA-256, partial = size plus
 * three 64 KiB windows).
 */
@Entity(tableName = "file_hash")
data class FileHashEntity(
    @PrimaryKey val location: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "modified_millis") val modifiedMillis: Long,
    @ColumnInfo(name = "partial_hash") val partialHash: String? = null,
    @ColumnInfo(name = "full_hash") val fullHash: String? = null,
    /** Reading failed for this size and date; not retried until the file changes. */
    @ColumnInfo(name = "hash_failed") val hashFailed: Boolean = false,
    @ColumnInfo(name = "updated_at_millis") val updatedAtMillis: Long,
)

/** One fully hashed row, for the quick-win hint. */
data class FileHashRow(
    val location: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "full_hash") val fullHash: String,
)

/** An indexed media item as the duplicate-file scan needs it. */
data class LibraryMediaRow(
    val id: Long,
    val uri: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "relative_path") val relativePath: String?,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "date_modified_seconds") val dateModifiedSeconds: Long,
)

@Dao
interface FileHashDao {
    @Transaction
    @Query("SELECT id, uri, display_name, relative_path, size_bytes, date_modified_seconds FROM media_item WHERE size_bytes >= :minBytes")
    suspend fun libraryMedia(minBytes: Long): List<LibraryMediaRow>

    @Transaction
    @Query("SELECT * FROM file_hash")
    suspend fun all(): List<FileHashEntity>

    @Upsert
    suspend fun upsert(rows: List<FileHashEntity>)

    @Query("DELETE FROM file_hash WHERE location IN (:locations)")
    suspend fun delete(locations: List<String>)

    /** Rows whose full hash is shared with another row: the duplicate groups of the last scan. */
    @Transaction
    @Query(
        "SELECT location, size_bytes, full_hash FROM file_hash f WHERE full_hash IS NOT NULL AND hash_failed = 0 AND " +
            "(SELECT COUNT(*) FROM file_hash g WHERE g.full_hash = f.full_hash AND g.size_bytes = f.size_bytes) > 1",
    )
    fun observeDuplicateRows(): Flow<List<FileHashRow>>
}
