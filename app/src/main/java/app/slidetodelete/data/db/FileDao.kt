package app.slidetodelete.data.db

import androidx.room.Transaction
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Count and bytes of staged non-media files. */
data class StagedFileTotal(
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
)

/** Staged non-media files and app-trash records. Records only; files are moved by `data/delete`. */
@Dao
interface FileDao {

    // --- Staging -----------------------------------------------------------------------------------

    @Transaction
    @Query("SELECT * FROM staged_file ORDER BY staged_at_millis DESC, location ASC")
    fun observeStagedFiles(): Flow<List<StagedFileEntity>>

    @Query("SELECT COUNT(*) AS item_count, COALESCE(SUM(size_bytes), 0) AS total_bytes FROM staged_file")
    fun observeStagedFileTotal(): Flow<StagedFileTotal>

    @Query("SELECT * FROM staged_file WHERE location IN (:locations)")
    suspend fun stagedFiles(locations: List<String>): List<StagedFileEntity>

    @Upsert
    suspend fun upsertStagedFiles(rows: List<StagedFileEntity>)

    @Query("DELETE FROM staged_file WHERE location IN (:locations)")
    suspend fun deleteStagedFiles(locations: List<String>)

    // --- App trash records -------------------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTrash(row: FileTrashEntity): Long

    @Update
    suspend fun updateTrash(row: FileTrashEntity)

    @Query("DELETE FROM file_trash WHERE id = :id")
    suspend fun deleteTrash(id: Long)

    @Query("SELECT * FROM file_trash WHERE id = :id")
    suspend fun trash(id: Long): FileTrashEntity?

    @Transaction
    @Query("SELECT * FROM file_trash ORDER BY trashed_at_millis DESC, id DESC")
    suspend fun allTrash(): List<FileTrashEntity>

    @Transaction
    @Query("SELECT * FROM file_trash WHERE state = 'TRASHED' ORDER BY trashed_at_millis DESC, id DESC")
    fun observeTrashed(): Flow<List<FileTrashEntity>>
}
