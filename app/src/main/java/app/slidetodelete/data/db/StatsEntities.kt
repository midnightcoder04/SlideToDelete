package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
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

    @Query("SELECT * FROM freed_event WHERE at_millis >= :sinceMillis ORDER BY at_millis")
    fun observeSince(sinceMillis: Long): Flow<List<FreedEventEntity>>

    @Query("SELECT source, SUM(bytes) AS bytes, SUM(items) AS items FROM freed_event GROUP BY source")
    fun observeBySource(): Flow<List<SourceTotalRow>>

    @Query("SELECT MIN(at_millis) FROM freed_event")
    fun observeFirstEventMillis(): Flow<Long?>
}
