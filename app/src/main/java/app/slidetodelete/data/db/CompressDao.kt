package app.slidetodelete.data.db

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
     * staged for deletion are left out (they are about to go anyway). Largest first; ranking by estimated savings
     * happens in Kotlin.
     */
    @Query(
        "SELECT * FROM media_item WHERE (media_type = 'VIDEO' OR (media_type = 'IMAGE' AND lower(mime_type) IN ('image/jpeg', 'image/png') " +
            "AND size_bytes >= :minPhotoBytes)) AND id NOT IN (SELECT media_id FROM staged_deletion) ORDER BY size_bytes DESC LIMIT :limit",
    )
    fun observeCandidates(minPhotoBytes: Long, limit: Int): Flow<List<MediaEntity>>

    /** Indexed items of an id-set (a selection handed over from Browse or a smart cleanup view). */
    @Query("SELECT * FROM media_item WHERE id IN (SELECT media_id FROM smart_set_member WHERE set_key = :setKey) ORDER BY size_bytes DESC")
    suspend fun setMembers(setKey: String): List<MediaEntity>

    @Query("SELECT * FROM media_item WHERE id IN (:ids)")
    suspend fun media(ids: List<Long>): List<MediaEntity>

    /** Forgets finished items, except done items whose original still waits for the trash request. */
    @Query("DELETE FROM compress_job WHERE state IN ('SKIPPED', 'FAILED', 'CANCELLED') OR (state = 'DONE' AND original_state != 'AWAITING_TRASH')")
    suspend fun clearFinished()
}
