package app.slidetodelete.data.db

import androidx.room.Transaction
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import app.slidetodelete.data.swipe.SwipeDecision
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
    /** The folder is a protected album: shown with a shield, and none of its items are undecided. */
    @ColumnInfo(name = "is_protected") val isProtected: Boolean = false,
)

/** Picker row for one month deck; [month] is "YYYY-MM" in device local time. */
data class MonthDeckRow(
    val month: String,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
    @ColumnInfo(name = "undecided_count") val undecidedCount: Int,
    /** SQLite returns the bare cover_uri column from the row that produced this MAX. */
    @ColumnInfo(name = "latest_added_seconds") val latestAddedSeconds: Long,
    @ColumnInfo(name = "cover_uri") val coverUri: String,
)

/** How many items a deck's session ended up with [decision], and their size. */
data class RecapRow(
    val decision: SwipeDecision,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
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

    @Transaction
    @RawQuery(
        observedEntities = [
            MediaEntity::class, StagedDeletionEntity::class, KeepDecisionEntity::class, SwipeActionEntity::class,
            ProtectedBucketEntity::class, ProtectionSettingEntity::class, FavoriteRequestEntity::class,
            SmartSetMemberEntity::class,
        ],
    )
    fun observeMedia(query: SupportSQLiteQuery): Flow<List<MediaEntity>>

    @RawQuery(
        observedEntities = [
            MediaEntity::class, StagedDeletionEntity::class, KeepDecisionEntity::class, SwipeActionEntity::class,
            ProtectedBucketEntity::class, ProtectionSettingEntity::class, FavoriteRequestEntity::class,
            SmartSetMemberEntity::class,
        ],
    )
    fun observeStats(query: SupportSQLiteQuery): Flow<DeckStatsRow>

    @Transaction
    @RawQuery(
        observedEntities = [
            MediaEntity::class, StagedDeletionEntity::class, KeepDecisionEntity::class, SwipeActionEntity::class,
            ProtectedBucketEntity::class, ProtectionSettingEntity::class, FavoriteRequestEntity::class,
            SmartSetMemberEntity::class,
        ],
    )
    fun observeIds(query: SupportSQLiteQuery): Flow<List<Long>>

    @Transaction
    @RawQuery
    suspend fun queryIds(query: SupportSQLiteQuery): List<Long>

    /**
     * Photo and video folders: the deck picker and the Folders overview. Item count and size describe the folder;
     * "undecided" (what its deck would offer) leaves out kept, staged and protected items.
     */
    @Query(SwipeSql.FOLDER_DECKS)
    fun observeFolderDecks(): Flow<List<FolderDeckRow>>

    /** Photo and video months for the deck picker; "undecided" leaves out kept, staged and protected items. */
    @Query(SwipeSql.MONTH_DECKS)
    fun observeMonthDecks(): Flow<List<MonthDeckRow>>

    // --- Staged deletions -------------------------------------------------------------------------

    /** Everything staged, audio included: Review commits photos, videos and audio together. */
    @Query(
        """
        SELECT COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes
        FROM staged_deletion s INNER JOIN media_item m ON m.id = s.media_id
        """,
    )
    fun observeStagedTotal(): Flow<StagedTotal>

    @Transaction
    @Query(
        """
        SELECT m.*, s.staged_at_millis AS staged_at_millis, s.deck_key AS staged_deck_key
        FROM staged_deletion s INNER JOIN media_item m ON m.id = s.media_id
        ORDER BY s.staged_at_millis DESC, s.media_id DESC
        """,
    )
    fun observeStagedMedia(): Flow<List<StagedMediaRow>>

    /** Rows of protected items are dropped by the database itself (MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER). */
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

    /** The session's outcome per decision; an item swiped twice counts once, with its last decision. */
    @Query(SwipeSql.RECAP)
    fun observeRecap(deckKey: String): Flow<List<RecapRow>>

    @Query("DELETE FROM swipe_action WHERE id = :id")
    suspend fun deleteAction(id: Long)

    @Query("DELETE FROM swipe_action WHERE deck_key = :deckKey")
    suspend fun deleteActions(deckKey: String)

    /** Only the actions with [decision]; the rest of the history stays. */
    @Query("DELETE FROM swipe_action WHERE deck_key = :deckKey AND decision = :decision")
    suspend fun deleteActions(deckKey: String, decision: SwipeDecision)

    @Query("SELECT EXISTS(SELECT 1 FROM swipe_action WHERE media_id = :mediaId AND decision = :decision)")
    suspend fun hasAction(mediaId: Long, decision: SwipeDecision): Boolean

    // --- The "Decide later" pile, an id set ---------------------------------------------------------

    @Query(SwipeSql.ADD_SKIPPED_TO_SET)
    suspend fun addSkippedToSet(setKey: String)

    @Query(SwipeSql.DELETE_DECIDED_MEMBERS)
    suspend fun deleteDecidedMembers(setKey: String)

    @Query("DELETE FROM smart_set_member WHERE set_key = :setKey AND media_id = :mediaId")
    suspend fun deleteSetMember(setKey: String, mediaId: Long)

    @Query("DELETE FROM swipe_action WHERE media_id IN (:mediaIds)")
    suspend fun deleteActionsForMedia(mediaIds: List<Long>)

    /** Drops [decision] rows of [mediaIds] from every history: their queued effect was applied to the system. */
    @Query("DELETE FROM swipe_action WHERE media_id IN (:mediaIds) AND decision = :decision")
    suspend fun deleteActionsWithDecision(mediaIds: List<Long>, decision: SwipeDecision)

    @Query("SELECT EXISTS(SELECT 1 FROM media_item WHERE id = :id)")
    suspend fun isIndexed(id: Long): Boolean

    @Query("SELECT bucket_name FROM media_item WHERE bucket_id = :bucketId AND bucket_name IS NOT NULL LIMIT 1")
    suspend fun bucketName(bucketId: Long): String?

    @Query("SELECT * FROM swipe_session WHERE deck_key = :deckKey")
    suspend fun session(deckKey: String): SwipeSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSession(row: SwipeSessionEntity)
}

/** SQL shared by [SwipeDao] and the tests that run it on the exported schema. */
object SwipeSql {
    /** Everything skipped with LATER in any deck and still undecided joins the set; members stay. */
    const val ADD_SKIPPED_TO_SET = """
        INSERT OR IGNORE INTO smart_set_member (set_key, media_id)
        SELECT DISTINCT :setKey, a.media_id FROM swipe_action a
        WHERE a.decision = 'LATER'
          AND a.media_id NOT IN (SELECT media_id FROM keep_decision) AND a.media_id NOT IN (SELECT media_id FROM staged_deletion)
    """

    /** Items that were kept or put on the delete list leave the set. */
    const val DELETE_DECIDED_MEMBERS = """
        DELETE FROM smart_set_member WHERE set_key = :setKey
          AND (media_id IN (SELECT media_id FROM keep_decision) OR media_id IN (SELECT media_id FROM staged_deletion))
    """

    const val FOLDER_DECKS = """
        SELECT m.bucket_id AS bucket_id, m.bucket_name AS bucket_name, COUNT(*) AS item_count,
               COALESCE(SUM(m.size_bytes), 0) AS total_bytes,
               COALESCE(SUM(CASE WHEN k.media_id IS NULL AND s.media_id IS NULL AND ${MediaSql.NOT_PROTECTED} THEN 1 ELSE 0 END), 0) AS undecided_count,
               MAX(m.date_added_seconds) AS latest_added_seconds, m.uri AS cover_uri,
               ${MediaSql.IN_PROTECTED_BUCKET} AS is_protected
        FROM media_item m
        LEFT JOIN keep_decision k ON k.media_id = m.id
        LEFT JOIN staged_deletion s ON s.media_id = m.id
        WHERE m.bucket_id IS NOT NULL AND ${MediaSql.IS_VISUAL}
        GROUP BY m.bucket_id ORDER BY total_bytes DESC
    """

    const val MONTH_DECKS = """
        SELECT strftime('%Y-%m', ${MediaSql.EFFECTIVE_DATE} / 1000, 'unixepoch', 'localtime') AS month,
               COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes,
               COALESCE(SUM(CASE WHEN k.media_id IS NULL AND s.media_id IS NULL AND ${MediaSql.NOT_PROTECTED} THEN 1 ELSE 0 END), 0) AS undecided_count,
               MAX(m.date_added_seconds) AS latest_added_seconds, m.uri AS cover_uri
        FROM media_item m
        LEFT JOIN keep_decision k ON k.media_id = m.id
        LEFT JOIN staged_deletion s ON s.media_id = m.id
        WHERE ${MediaSql.IS_VISUAL}
        GROUP BY month ORDER BY month DESC
    """

    /** Items taken off the delete list again (in Review) are left out. SQLite takes the bare columns from the MAX row. */
    const val RECAP = """
        SELECT decision, COUNT(*) AS item_count, COALESCE(SUM(size_bytes), 0) AS total_bytes
        FROM (
            SELECT MAX(a.id) AS last_id, a.decision AS decision, m.size_bytes AS size_bytes, s.media_id AS staged_id
            FROM swipe_action a
            INNER JOIN media_item m ON m.id = a.media_id
            LEFT JOIN staged_deletion s ON s.media_id = a.media_id
            WHERE a.deck_key = :deckKey
            GROUP BY a.media_id
        )
        WHERE decision != 'DELETE' OR staged_id IS NOT NULL
        GROUP BY decision
    """
}
