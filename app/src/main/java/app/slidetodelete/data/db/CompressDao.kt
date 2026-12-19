package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.slidetodelete.data.compress.JobState
import kotlinx.coroutines.flow.Flow

/** The compression queue. Never touches user files. */
@Dao
interface CompressDao {

    @Insert
    suspend fun insert(jobs: List<CompressJobEntity>): List<Long>

    @Update
    suspend fun update(job: CompressJobEntity)

    @Update
    suspend fun updateAll(jobs: List<CompressJobEntity>)

    @Query("SELECT * FROM compress_job WHERE id = :id")
    suspend fun get(id: Long): CompressJobEntity?

    @Query("SELECT * FROM compress_job ORDER BY created_at_millis DESC, id DESC")
    fun observeAll(): Flow<List<CompressJobEntity>>

    @Query("SELECT * FROM compress_job WHERE state = :state ORDER BY id")
    suspend fun withState(state: JobState): List<CompressJobEntity>

    /** The next queued item, oldest first. */
    @Query("SELECT * FROM compress_job WHERE state = 'QUEUED' ORDER BY id LIMIT 1")
    suspend fun nextQueued(): CompressJobEntity?

    @Query("SELECT COUNT(*) FROM compress_job WHERE state = 'QUEUED'")
    suspend fun queuedCount(): Int

    /** Media ids that are queued, running, or were compressed and still have their copy. */
    @Query("SELECT media_id FROM compress_job WHERE state IN ('QUEUED', 'RUNNING') OR (state = 'DONE' AND original_state != 'TRASHED')")
    fun observeBusyMediaIds(): Flow<List<Long>>

    /**
     * Compression candidates from the index: every video, and JPEG/PNG photos of at least [minPhotoBytes]. Items
     * staged for deletion are left out (they are about to go anyway), and so are protected ones (favourites, protected
     * albums): compressing replaces the original. Largest first; ranking by estimated savings happens in Kotlin.
     */
    @Query(CompressSql.CANDIDATES)
    fun observeCandidates(minPhotoBytes: Long, limit: Int): Flow<List<MediaEntity>>

    /**
     * Indexed photos and videos of an id-set (a selection handed over from Browse or a smart cleanup view). Protected
     * items are left out here too: a hand-over never offers to shrink a favourite or an item of a protected album.
     */
    @Query(CompressSql.SET_MEMBERS)
    suspend fun setMembers(setKey: String): List<MediaEntity>

    @Query("SELECT * FROM media_item WHERE id IN (:ids)")
    suspend fun media(ids: List<Long>): List<MediaEntity>

    /** Folder and name of every compressed copy in the index (see [CompressSql.COMPRESSED_COPIES]). */
    @Query(CompressSql.COMPRESSED_COPIES)
    fun observeCompressedCopies(): Flow<List<CopyName>>

    /** Forgets finished items, except done items whose original still waits for the trash request. */
    @Query(CompressSql.CLEAR_FINISHED)
    suspend fun clearFinished()
}

/** Folder and display name of an indexed media item. */
data class CopyName(
    @ColumnInfo(name = "relative_path") val relativePath: String?,
    @ColumnInfo(name = "display_name") val displayName: String,
)

/** SQL shared by [CompressDao] and the tests that run it on the exported schema. */
object CompressSql {
    /** [CompressDao.observeCandidates]: binds minPhotoBytes, then limit. */
    const val CANDIDATES =
        "SELECT m.* FROM media_item m WHERE (m.media_type = 'VIDEO' OR (m.media_type = 'IMAGE' AND lower(m.mime_type) IN ('image/jpeg', 'image/png') " +
            "AND m.size_bytes >= :minPhotoBytes)) AND m.id NOT IN (SELECT media_id FROM staged_deletion) AND ${MediaSql.NOT_PROTECTED} " +
            "ORDER BY m.size_bytes DESC LIMIT :limit"

    /** [CompressDao.setMembers]: binds the set key. */
    const val SET_MEMBERS =
        "SELECT m.* FROM media_item m WHERE m.id IN (SELECT media_id FROM smart_set_member WHERE set_key = :setKey) " +
            "AND ${MediaSql.IS_VISUAL} AND ${MediaSql.NOT_PROTECTED} ORDER BY m.size_bytes DESC"

    /**
     * Clearing forgets the records of finished items, including done ones whose original was kept. That is safe
     * because "already has a compressed copy" is not taken from these records: candidates are matched against the
     * copies themselves ([COMPRESSED_COPIES]).
     */
    const val CLEAR_FINISHED =
        "DELETE FROM compress_job WHERE state IN ('SKIPPED', 'FAILED', 'CANCELLED') OR (state = 'DONE' AND original_state != 'AWAITING_TRASH')"

    /** Items whose name contains the copy suffix; OutputNaming.copyKey decides which really are copies. */
    const val COMPRESSED_COPIES =
        "SELECT m.relative_path AS relative_path, m.display_name AS display_name FROM media_item m " +
            "WHERE ${MediaSql.IS_VISUAL} AND m.display_name LIKE '%\\_compressed%' ESCAPE '\\'"
}
