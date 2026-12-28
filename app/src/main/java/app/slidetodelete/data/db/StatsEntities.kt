package app.slidetodelete.data.db

import androidx.room.Transaction
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import app.slidetodelete.data.stats.FreedSource
import kotlinx.coroutines.flow.Flow

/**
 * Space actually freed by one settled commit, per [source]. Written only after the removal was confirmed (items gone
 * from MediaStore, files moved or deleted, originals of compressed copies trashed), at the same time as the lifetime
 * total in preferences grows. Added in schema v6; activity before v6 has no rows and is never back-filled.
 */
@Entity(tableName = "freed_event", indices = [Index("at_millis")])
data class FreedEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "at_millis") val atMillis: Long,
    val source: FreedSource,
    val bytes: Long,
    /** Items that left the library; 0 for compression (the item is still there, only smaller). */
    val items: Int,
)

/**
 * What was counted as freed for one media item this app moved to the system trash, so a restore from the Trash
 * screen can take exactly that back out of the stats. [bytes] is the counted amount (the item's size, or for an
 * original replaced by a compressed copy only the saving). Added in schema v7; items trashed earlier have no row and
 * are never compensated (nothing is guessed).
 */
@Entity(tableName = "trash_credit")
data class TrashCreditEntity(
    @PrimaryKey @ColumnInfo(name = "media_id") val mediaId: Long,
    val source: FreedSource,
    val bytes: Long,
    val items: Int,
    @ColumnInfo(name = "freed_at_millis") val freedAtMillis: Long,
)

/** Bytes and items per source over the whole log. */
data class SourceTotalRow(
    val source: FreedSource,
    val bytes: Long,
    val items: Int,
)

@Dao
interface StatsDao {

    @Insert
    suspend fun insert(events: List<FreedEventEntity>)

    @Transaction
    @Query("SELECT * FROM freed_event WHERE at_millis >= :sinceMillis ORDER BY at_millis")
    fun observeSince(sinceMillis: Long): Flow<List<FreedEventEntity>>

    @Query("SELECT source, SUM(bytes) AS bytes, SUM(items) AS items FROM freed_event GROUP BY source")
    fun observeBySource(): Flow<List<SourceTotalRow>>

    @Query("SELECT MIN(at_millis) FROM freed_event")
    fun observeFirstEventMillis(): Flow<Long?>

    @Query("SELECT source, SUM(bytes) AS bytes, SUM(items) AS items FROM freed_event GROUP BY source")
    suspend fun bySource(): List<SourceTotalRow>

    // --- Trash credits -------------------------------------------------------------------------------

    @Upsert
    suspend fun upsertCredits(rows: List<TrashCreditEntity>)

    @Query("SELECT * FROM trash_credit WHERE media_id IN (:ids)")
    suspend fun credits(ids: List<Long>): List<TrashCreditEntity>

    @Transaction
    @Query("SELECT media_id FROM trash_credit")
    suspend fun creditIds(): List<Long>

    @Query("DELETE FROM trash_credit WHERE media_id IN (:ids)")
    suspend fun deleteCredits(ids: List<Long>)
}
