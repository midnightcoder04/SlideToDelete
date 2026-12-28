package app.slidetodelete.data.db

import androidx.room.Transaction
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.media.MediaType
import kotlinx.coroutines.flow.Flow

/** What a move item is. Persisted by name: never rename a constant. */
enum class MoveKind {
    /** An indexed photo, video or audio file; its phone copy is removed through DeletionEngine (system request). */
    MEDIA,

    /** A non-media file (all-files path or granted-folder document); removed through FileDeletionEngine. */
    FILE,
}

/** Lifecycle of one move item. Persisted by name: never rename a constant. */
enum class MoveState {
    /** Selected on some screen, waiting for the user to confirm on the Moves screen. Nothing happens yet. */
    DRAFT,

    /** Confirmed; the worker copies it when its turn comes. */
    QUEUED,

    /** Being copied. A crash leaves it here; the worker removes its temp file and queues it again. */
    COPYING,

    /** A verified copy is at the destination; the phone copy (media) waits for the system request from the screen. */
    AWAITING_REMOVAL,

    /** Verified copy at the destination and the phone copy is gone. The only state whose bytes count as moved. */
    DONE,

    /** Verified copy at the destination, phone copy kept (protected meanwhile, or removing it failed). */
    COPIED_KEPT,

    /** Not copied; see [MoveResult]. The phone copy is untouched and nothing of ours is at the destination. */
    FAILED,

    /** Cancelled before it was copied. */
    CANCELLED,
}

/** Detail of a move item's outcome. Persisted by name: never rename a constant. */
enum class MoveResult {
    COPIED,

    /** The destination already held a file with that name and identical content; nothing was written. */
    ALREADY_THERE,

    /** The name was taken by a different file; written as "name (1).ext". */
    RENAMED,

    /** Source and destination are on the same storage: moving would free nothing. */
    SAME_VOLUME,

    /** The file changed or vanished since it was selected. */
    SOURCE_CHANGED,

    /** The file could not be read. */
    SOURCE_UNREADABLE,

    /** Re-reading the copy gave different bytes. The copy was deleted. */
    HASH_MISMATCH,

    /** The copy came back shorter than what was written. The copy was deleted. */
    SHORT_WRITE,

    /** Writing failed for another reason (for example a file larger than the card's file system allows). */
    COPY_FAILED,

    /** Protected (favourite or protected album) when the phone copy was about to be removed. */
    PROTECTED,

    /** The copy at the destination vanished or changed before the phone copy was removed. */
    COPY_MISSING,

    /** Removing the phone copy failed; both copies exist. */
    REMOVE_FAILED,
}

/**
 * One file in the move queue (schema v10). [sourceLocation] is the media content URI ([MoveKind.MEDIA]), an absolute
 * path ([FileBackend.LOCAL]) or a document URI ([FileBackend.DOCUMENT]). [relativePath] is the folder the file is in
 * relative to its volume (e.g. `DCIM/Camera/`), recreated under the destination's top folder. [removal] is fixed when
 * the user confirms, so what the confirmation said is what happens to the phone copy. [tempUri] is recorded before a
 * byte is written, so an interrupted copy can always be cleaned up.
 */
@Entity(tableName = "move_item", indices = [Index("state"), Index("media_id")])
data class MoveItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: MoveKind,
    @ColumnInfo(name = "media_id") val mediaId: Long? = null,
    @ColumnInfo(name = "media_type") val mediaType: MediaType? = null,
    val backend: FileBackend? = null,
    @ColumnInfo(name = "source_location") val sourceLocation: String,
    @ColumnInfo(name = "tree_uri") val treeUri: String? = null,
    @ColumnInfo(name = "parent_location") val parentLocation: String? = null,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "relative_path") val relativePath: String,
    /** "primary" or a volume UUID in lower case; null when unknown. */
    @ColumnInfo(name = "source_volume") val sourceVolume: String? = null,
    @ColumnInfo(name = "mime_type") val mimeType: String? = null,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "modified_millis") val modifiedMillis: Long,
    @ColumnInfo(name = "source_key") val sourceKey: String,
    val removal: RemovalMode? = null,
    val state: MoveState,
    val result: MoveResult? = null,
    @ColumnInfo(name = "destination_tree") val destinationTree: String? = null,
    @ColumnInfo(name = "temp_uri") val tempUri: String? = null,
    @ColumnInfo(name = "destination_uri") val destinationUri: String? = null,
    @ColumnInfo(name = "destination_name") val destinationName: String? = null,
    val sha256: String? = null,
    @ColumnInfo(name = "created_at_millis") val createdAtMillis: Long,
    @ColumnInfo(name = "updated_at_millis") val updatedAtMillis: Long,
)

@Dao
interface MoveDao {
    @Insert
    suspend fun insert(rows: List<MoveItemEntity>): List<Long>

    @Update
    suspend fun update(row: MoveItemEntity)

    @Update
    suspend fun updateAll(rows: List<MoveItemEntity>)

    @Query("SELECT * FROM move_item WHERE id = :id")
    suspend fun get(id: Long): MoveItemEntity?

    @Transaction
    @Query("SELECT * FROM move_item ORDER BY created_at_millis DESC, id DESC")
    fun observeAll(): Flow<List<MoveItemEntity>>

    @Transaction
    @Query("SELECT * FROM move_item WHERE state = :state ORDER BY id")
    suspend fun withState(state: MoveState): List<MoveItemEntity>

    @Query("SELECT * FROM move_item WHERE state = 'QUEUED' ORDER BY id LIMIT 1")
    suspend fun nextQueued(): MoveItemEntity?

    @Query("SELECT COUNT(*) FROM move_item WHERE state IN ('QUEUED', 'COPYING')")
    suspend fun activeCount(): Int

    @Query("SELECT COUNT(*) FROM move_item WHERE state = 'QUEUED'")
    suspend fun queuedCount(): Int

    /** Locations already in the queue (not finished), so the same file is never queued twice. */
    @Transaction
    @Query("SELECT source_location FROM move_item WHERE state IN ('DRAFT', 'QUEUED', 'COPYING', 'AWAITING_REMOVAL')")
    suspend fun busyLocations(): List<String>

    @Query("SELECT * FROM media_item WHERE id IN (:ids)")
    suspend fun media(ids: List<Long>): List<MediaEntity>

    @Query("DELETE FROM move_item WHERE state = 'DRAFT'")
    suspend fun deleteDrafts()

    @Query("DELETE FROM move_item WHERE state IN ('DONE', 'COPIED_KEPT', 'FAILED', 'CANCELLED')")
    suspend fun clearFinished()
}
