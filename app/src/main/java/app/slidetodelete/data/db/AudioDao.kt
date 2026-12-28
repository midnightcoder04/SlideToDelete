package app.slidetodelete.data.db

import androidx.room.Transaction
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** One indexed audio file with its decisions, protection and (stamp-valid, original-bytes) content hash. */
data class AudioRow(
    @Embedded val media: MediaEntity,
    @ColumnInfo(name = "full_hash") val fullHash: String?,
    @ColumnInfo(name = "is_kept") val isKept: Boolean,
    @ColumnInfo(name = "is_staged") val isStaged: Boolean,
    @ColumnInfo(name = "is_protected") val isProtected: Boolean,
)

/** Reads behind the Audio screen (SQL in `data/audio/AudioQueries`). Never writes; staging goes through BrowseDao. */
@Dao
interface AudioDao {
    @Transaction
    @RawQuery(
        observedEntities = [
            MediaEntity::class, MediaAnalysisEntity::class, KeepDecisionEntity::class, StagedDeletionEntity::class,
            ProtectedBucketEntity::class, ProtectionSettingEntity::class, FavoriteRequestEntity::class,
        ],
    )
    fun observeAudio(query: SupportSQLiteQuery): Flow<List<AudioRow>>
}
