package app.slidetodelete.data.db

import androidx.room.Transaction
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

data class CountBytesRow(
    @ColumnInfo(name = "item_count") val count: Int,
    @ColumnInfo(name = "total_bytes") val bytes: Long,
)

data class HashSizeRow(
    val hash: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "is_kept") val isKept: Boolean,
)

data class FolderTotalsRow(
    @ColumnInfo(name = "relative_path") val relativePath: String?,
    @ColumnInfo(name = "item_count") val count: Int,
    @ColumnInfo(name = "total_bytes") val bytes: Long,
)

/** Read-only aggregates behind Home's quick-win suggestions (SQL in SuggestionQueries). */
@Dao
interface SuggestionsDao {

    @Transaction
    @RawQuery(
        observedEntities = [
            MediaEntity::class, MediaAnalysisEntity::class, KeepDecisionEntity::class, StagedDeletionEntity::class,
            ProtectedBucketEntity::class, ProtectionSettingEntity::class, FavoriteRequestEntity::class,
        ],
    )
    fun observeHashRows(query: SupportSQLiteQuery): Flow<List<HashSizeRow>>

    @RawQuery(
        observedEntities = [
            MediaEntity::class, KeepDecisionEntity::class, StagedDeletionEntity::class, ProtectedBucketEntity::class,
            ProtectionSettingEntity::class, FavoriteRequestEntity::class,
        ],
    )
    fun observeCount(query: SupportSQLiteQuery): Flow<CountBytesRow>

    @RawQuery(
        observedEntities = [
            MediaEntity::class, KeepDecisionEntity::class, StagedDeletionEntity::class, ProtectedBucketEntity::class,
            ProtectionSettingEntity::class, FavoriteRequestEntity::class,
        ],
    )
    fun observeFolderTotals(query: SupportSQLiteQuery): Flow<List<FolderTotalsRow>>
}
