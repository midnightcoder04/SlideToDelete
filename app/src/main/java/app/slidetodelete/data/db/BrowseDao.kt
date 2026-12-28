package app.slidetodelete.data.db

import androidx.paging.PagingSource
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** One browser row: the indexed item plus whether the user already kept or staged it. */
data class BrowseRow(
    @Embedded val media: MediaEntity,
    @ColumnInfo(name = "is_kept") val isKept: Boolean,
    @ColumnInfo(name = "is_staged") val isStaged: Boolean,
    /** A favourite (while protected) or in a protected album: shown with a shield, never staged. */
    @ColumnInfo(name = "is_protected") val isProtected: Boolean = false,
)

/** Count and total size of everything matching a browser filter. */
data class FilterSummaryRow(
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
)

/**
 * Browser queries (built by BrowseQueryBuilder) plus the decision writes behind its bulk actions and the
 * custom deck table. Like SwipeDao, this only ever writes decision tables; files are never touched here.
 */
@Dao
interface BrowseDao {

    // --- Browsing --------------------------------------------------------------------------------

    @RawQuery(
        observedEntities = [
            MediaEntity::class, KeepDecisionEntity::class, StagedDeletionEntity::class, ProtectedBucketEntity::class,
            ProtectionSettingEntity::class, FavoriteRequestEntity::class,
        ],
    )
    fun pagingSource(query: SupportSQLiteQuery): PagingSource<Int, BrowseRow>

    @RawQuery(observedEntities = [MediaEntity::class, KeepDecisionEntity::class, StagedDeletionEntity::class])
    fun observeSummary(query: SupportSQLiteQuery): Flow<FilterSummaryRow>

    @Transaction
    @RawQuery
    suspend fun queryIds(query: SupportSQLiteQuery): List<Long>

    @Query("SELECT * FROM media_item WHERE id IN (:ids)")
    suspend fun mediaByIds(ids: List<Long>): List<MediaEntity>

    // --- Bulk decisions --------------------------------------------------------------------------

    /**
     * Keeps an existing staged row (and its original deck and time) when the item is already staged. Rows of protected
     * items are dropped by the database itself (MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER); callers that report counts
     * use [protectedIds] first.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertStagedIfAbsent(rows: List<StagedDeletionEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertKeepsIfAbsent(rows: List<KeepDecisionEntity>)

    @Query("DELETE FROM staged_deletion WHERE media_id IN (:ids)")
    suspend fun deleteStaged(ids: List<Long>)

    @Query("DELETE FROM keep_decision WHERE media_id IN (:ids)")
    suspend fun deleteKeeps(ids: List<Long>)

    /** Of [ids], the ones protected now (staging skips them and says how many). */
    @Query("SELECT m.id FROM media_item m WHERE m.id IN (:ids) AND ${MediaSql.IS_PROTECTED}")
    suspend fun protectedIds(ids: List<Long>): List<Long>

    /** Of [ids], the ones still in the index (bulk actions never create rows for items that are gone). */
    @Query("SELECT id FROM media_item WHERE id IN (:ids)")
    suspend fun indexedIds(ids: List<Long>): List<Long>

    /** Of [ids], the ones on the delete list. */
    @Query("SELECT media_id FROM staged_deletion WHERE media_id IN (:ids)")
    suspend fun stagedIds(ids: List<Long>): List<Long>

    /** Of [ids], the ones marked as kept. */
    @Query("SELECT media_id FROM keep_decision WHERE media_id IN (:ids)")
    suspend fun keptIds(ids: List<Long>): List<Long>

    // --- Custom decks ----------------------------------------------------------------------------

    @Query("SELECT * FROM custom_deck WHERE name IS NOT NULL ORDER BY name COLLATE NOCASE ASC, created_at_millis ASC")
    fun observeSavedDecks(): Flow<List<CustomDeckEntity>>

    @Query("SELECT * FROM custom_deck WHERE deck_key = :deckKey")
    suspend fun customDeck(deckKey: String): CustomDeckEntity?

    @Upsert
    suspend fun upsertCustomDeck(row: CustomDeckEntity)

    @Query("UPDATE custom_deck SET name = :name WHERE deck_key = :deckKey AND name IS NOT NULL")
    suspend fun renameCustomDeck(deckKey: String, name: String): Int

    @Query("DELETE FROM custom_deck WHERE deck_key = :deckKey")
    suspend fun deleteCustomDeckRow(deckKey: String)

    @Query("DELETE FROM swipe_action WHERE deck_key = :deckKey")
    suspend fun deleteSwipeActions(deckKey: String)

    @Query("DELETE FROM swipe_session WHERE deck_key = :deckKey")
    suspend fun deleteSwipeSession(deckKey: String)

    /**
     * Removes a custom deck and its swipe session (undo history and LATER skips), which would otherwise be
     * unreachable. Staged and kept rows made from the deck stay: staged items still wait in Review and keeps
     * still hide items everywhere; their deck_key is informational only.
     */
    @Transaction
    suspend fun deleteCustomDeck(deckKey: String) {
        deleteCustomDeckRow(deckKey)
        deleteSwipeActions(deckKey)
        deleteSwipeSession(deckKey)
    }
}
