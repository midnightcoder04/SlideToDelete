package app.slidetodelete.data.db

import androidx.room.Transaction
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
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

    @Transaction
    @Query("SELECT * FROM compress_job ORDER BY created_at_millis DESC, id DESC")
    fun observeAll(): Flow<List<CompressJobEntity>>

    @Query("SELECT * FROM compress_job WHERE state = :state ORDER BY id")
    suspend fun withState(state: JobState): List<CompressJobEntity>

    /**
     * The next queued item: the user's own items first (oldest first), then auto-shrink items, which are only
     * returned with [includeAutomatic] (while charging).
     */
    @Query(CompressSql.NEXT_QUEUED)
    suspend fun nextQueued(includeAutomatic: Boolean): CompressJobEntity?

    @Query("SELECT COUNT(*) FROM compress_job WHERE state = 'QUEUED'")
    suspend fun queuedCount(): Int

    /** Media ids that are queued, running, or were compressed and still have their copy. */
    @Transaction
    @Query("SELECT media_id FROM compress_job WHERE state IN ('QUEUED', 'RUNNING') OR (state = 'DONE' AND original_state != 'TRASHED')")
    fun observeBusyMediaIds(): Flow<List<Long>>

    /**
     * Compression candidates from the index: every video, and JPEG/PNG photos of at least [minPhotoBytes]. Items
     * staged for deletion are left out (they are about to go anyway), and so are protected ones (favourites, protected
     * albums): compressing replaces the original. Largest first; ranking by estimated savings happens in Kotlin.
     */
    @Transaction
    @Query(CompressSql.CANDIDATES)
    fun observeCandidates(minPhotoBytes: Long, limit: Int): Flow<List<MediaEntity>>

    /**
     * Indexed photos and videos of an id-set (a selection handed over from Browse or a smart cleanup view). Protected
     * items are left out here too: a hand-over never offers to shrink a favourite or an item of a protected album.
     */
    @Transaction
    @Query(CompressSql.SET_MEMBERS)
    suspend fun setMembers(setKey: String): List<MediaEntity>

    @Query("SELECT * FROM media_item WHERE id IN (:ids)")
    suspend fun media(ids: List<Long>): List<MediaEntity>

    /** Whether [mediaId] is queued, running, or was compressed and still has its copy (as [observeBusyMediaIds]). */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM compress_job WHERE media_id = :mediaId AND (state IN ('QUEUED', 'RUNNING') OR " +
            "(state = 'DONE' AND original_state != 'TRASHED')))",
    )
    suspend fun isBusy(mediaId: Long): Boolean

    /** Removes the user's own queued (not started) compression of [mediaId]; returns how many rows went. */
    @Query("DELETE FROM compress_job WHERE media_id = :mediaId AND state = 'QUEUED' AND kind = 'COMPRESS' AND automatic = 0")
    suspend fun deleteQueuedCompression(mediaId: Long): Int

    /** Folder and name of every compressed copy in the index (see [CompressSql.COMPRESSED_COPIES]). */
    @Transaction
    @Query(CompressSql.COMPRESSED_COPIES)
    fun observeCompressedCopies(): Flow<List<CopyName>>

    /** Forgets finished items, except done items whose original still waits for the trash request or a decision. */
    @Query(CompressSql.CLEAR_FINISHED)
    suspend fun clearFinished()

    /** Auto-shrink candidates (see [CompressSql.AUTO_CANDIDATES]). */
    @Transaction
    @Query(CompressSql.AUTO_CANDIDATES)
    suspend fun autoCandidates(photos: Boolean, videos: Boolean, minPhotoBytes: Long, cutoffMillis: Long, limit: Int): List<MediaEntity>

    @Upsert
    suspend fun recordAutoAttempts(rows: List<AutoShrinkAttemptEntity>)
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
        "DELETE FROM compress_job WHERE state IN ('SKIPPED', 'FAILED', 'CANCELLED') OR " +
            "(state = 'DONE' AND original_state NOT IN ('AWAITING_TRASH', 'AWAITING_DECISION'))"

    /** [CompressDao.nextQueued]: binds includeAutomatic. */
    const val NEXT_QUEUED =
        "SELECT * FROM compress_job WHERE state = 'QUEUED' AND (automatic = 0 OR :includeAutomatic) ORDER BY automatic, id LIMIT 1"

    /**
     * [CompressDao.autoCandidates]: photos (JPEG/PNG of at least minPhotoBytes) and/or videos dated before cutoffMillis
     * that are not staged, not protected, have no compression record at all (queued, running, done, skipped, failed:
     * neither the user's nor an earlier night's) and were not already tried automatically with their current change
     * stamp. Largest first. Binds photos, videos, minPhotoBytes, cutoffMillis, limit.
     */
    const val AUTO_CANDIDATES =
        "SELECT m.* FROM media_item m WHERE ((:videos AND m.media_type = 'VIDEO') OR (:photos AND m.media_type = 'IMAGE' " +
            "AND lower(m.mime_type) IN ('image/jpeg', 'image/png') AND m.size_bytes >= :minPhotoBytes)) " +
            "AND ${MediaSql.EFFECTIVE_DATE} < :cutoffMillis " +
            "AND m.id NOT IN (SELECT media_id FROM staged_deletion) AND m.id NOT IN (SELECT media_id FROM compress_job) " +
            "AND NOT EXISTS (SELECT 1 FROM auto_shrink_attempt a WHERE a.media_id = m.id AND a.size_bytes = m.size_bytes " +
            "AND a.date_modified_seconds = m.date_modified_seconds) AND ${MediaSql.NOT_PROTECTED} " +
            "ORDER BY m.size_bytes DESC LIMIT :limit"

    /** Items whose name contains the copy suffix; OutputNaming.copyKey decides which really are copies. */
    const val COMPRESSED_COPIES =
        "SELECT m.relative_path AS relative_path, m.display_name AS display_name FROM media_item m " +
            "WHERE ${MediaSql.IS_VISUAL} AND m.display_name LIKE '%\\_compressed%' ESCAPE '\\'"
}
