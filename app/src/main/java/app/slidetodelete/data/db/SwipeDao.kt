package app.slidetodelete.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** Aggregate row returned by DeckQueryBuilder.stats. */
data class DeckStatsRow(
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
    @ColumnInfo(name = "undecided_count") val undecidedCount: Int,
    @ColumnInfo(name = "undecided_bytes") val undecidedBytes: Long,
    @ColumnInfo(name = "remaining_count") val remainingCount: Int,
)

/** Picker row for one folder deck. */
data class FolderDeckRow(
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    @ColumnInfo(name = "bucket_name") val bucketName: String?,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
    @ColumnInfo(name = "undecided_count") val undecidedCount: Int,
    /** SQLite returns the bare cover_uri column from the row that produced this MAX. */
    @ColumnInfo(name = "latest_added_seconds") val latestAddedSeconds: Long,
    @ColumnInfo(name = "cover_uri") val coverUri: String,
)

/** Picker row for one month deck; [month] is "YYYY-MM" in device local time. */
data class MonthDeckRow(
    val month: String,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
    @ColumnInfo(name = "undecided_count") val undecidedCount: Int,
)

/** A staged item joined with its index row. */
data class StagedMediaRow(
    @Embedded val media: MediaEntity,
    @ColumnInfo(name = "staged_at_millis") val stagedAtMillis: Long,
    @ColumnInfo(name = "staged_deck_key") val deckKey: String,
)

/** Count and bytes of everything currently staged (only items still in the index). */
data class StagedTotal(
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
)

/** Which screen staged an item (its staged row's deck_key); used to attribute freed space. */
data class StagedKeyRow(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "deck_key") val deckKey: String,
)

/** Staged deletions, keep decisions and the per-deck swipe session. Never touches files. */
@Dao
interface SwipeDao {

    // --- Deck queries (built by DeckQueryBuilder) -------------------------------------------------

    @RawQuery(
        observedEntities = [
            MediaEntity::class, StagedDeletionEntity::class, KeepDecisionEntity::class, SwipeActionEntity::class,
        ],
    )
    fun observeMedia(query: SupportSQLiteQuery): Flow<List<MediaEntity>>

    @RawQuery(
        observedEntities = [
            MediaEntity::class, StagedDeletionEntity::class, KeepDecisionEntity::class, SwipeActionEntity::class,
        ],
    )
    fun observeStats(query: SupportSQLiteQuery): Flow<DeckStatsRow>

    @RawQuery
    suspend fun queryIds(query: SupportSQLiteQuery): List<Long>

    @Query(
        """
        SELECT m.bucket_id AS bucket_id, m.bucket_name AS bucket_name, COUNT(*) AS item_count,
               COALESCE(SUM(m.size_bytes), 0) AS total_bytes,
               COALESCE(SUM(CASE WHEN k.media_id IS NULL AND s.media_id IS NULL THEN 1 ELSE 0 END), 0) AS undecided_count,
               MAX(m.date_added_seconds) AS latest_added_seconds, m.uri AS cover_uri
        FROM media_item m
        LEFT JOIN keep_decision k ON k.media_id = m.id
        LEFT JOIN staged_deletion s ON s.media_id = m.id
        WHERE m.bucket_id IS NOT NULL
        GROUP BY m.bucket_id ORDER BY total_bytes DESC
        """,
    )
    fun observeFolderDecks(): Flow<List<FolderDeckRow>>

    @Query(
        """
        SELECT strftime('%Y-%m', ${MediaSql.EFFECTIVE_DATE} / 1000, 'unixepoch', 'localtime') AS month,
               COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes,
               COALESCE(SUM(CASE WHEN k.media_id IS NULL AND s.media_id IS NULL THEN 1 ELSE 0 END), 0) AS undecided_count
        FROM media_item m
        LEFT JOIN keep_decision k ON k.media_id = m.id
        LEFT JOIN staged_deletion s ON s.media_id = m.id
        GROUP BY month ORDER BY month DESC
        """,
    )
    fun observeMonthDecks(): Flow<List<MonthDeckRow>>

    // --- Staged deletions -------------------------------------------------------------------------

    @Query(
        """
        SELECT COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes
        FROM staged_deletion s INNER JOIN media_item m ON m.id = s.media_id
        """,
    )
    fun observeStagedTotal(): Flow<StagedTotal>

    @Query(
        """
        SELECT m.*, s.staged_at_millis AS staged_at_millis, s.deck_key AS staged_deck_key
        FROM staged_deletion s INNER JOIN media_item m ON m.id = s.media_id
        ORDER BY s.staged_at_millis DESC, s.media_id DESC
        """,
    )
    fun observeStagedMedia(): Flow<List<StagedMediaRow>>

    @Upsert
    suspend fun upsertStaged(rows: List<StagedDeletionEntity>)

    @Query("DELETE FROM staged_deletion WHERE media_id IN (:ids)")
    suspend fun deleteStaged(ids: List<Long>)

    // --- Keep decisions ---------------------------------------------------------------------------

    @Upsert
    suspend fun upsertKeep(row: KeepDecisionEntity)

    @Query("DELETE FROM keep_decision WHERE media_id IN (:ids)")
    suspend fun deleteKeeps(ids: List<Long>)

    @Query("DELETE FROM keep_decision")
    suspend fun deleteAllKeeps()

    @Query("SELECT media_id, deck_key FROM staged_deletion WHERE media_id IN (:ids)")
    suspend fun stagedKeys(ids: List<Long>): List<StagedKeyRow>

    @Query("SELECT COUNT(*) FROM keep_decision k INNER JOIN media_item m ON m.id = k.media_id")
    fun observeKeepCount(): Flow<Int>

    // --- Session history --------------------------------------------------------------------------

    @Insert
    suspend fun insertAction(row: SwipeActionEntity): Long

    @Query("SELECT * FROM swipe_action WHERE deck_key = :deckKey ORDER BY id DESC LIMIT 1")
    suspend fun lastAction(deckKey: String): SwipeActionEntity?

    @Query("SELECT COUNT(*) FROM swipe_action WHERE deck_key = :deckKey")
    fun observeActionCount(deckKey: String): Flow<Int>

    @Query("DELETE FROM swipe_action WHERE id = :id")
    suspend fun deleteAction(id: Long)

    @Query("DELETE FROM swipe_action WHERE deck_key = :deckKey")
    suspend fun deleteActions(deckKey: String)

    @Query("DELETE FROM swipe_action WHERE media_id IN (:mediaIds)")
    suspend fun deleteActionsForMedia(mediaIds: List<Long>)

    @Query("SELECT EXISTS(SELECT 1 FROM media_item WHERE id = :id)")
    suspend fun isIndexed(id: Long): Boolean

    @Query("SELECT bucket_name FROM media_item WHERE bucket_id = :bucketId AND bucket_name IS NOT NULL LIMIT 1")
    suspend fun bucketName(bucketId: Long): String?

    @Query("SELECT * FROM swipe_session WHERE deck_key = :deckKey")
    suspend fun session(deckKey: String): SwipeSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSession(row: SwipeSessionEntity)
}
