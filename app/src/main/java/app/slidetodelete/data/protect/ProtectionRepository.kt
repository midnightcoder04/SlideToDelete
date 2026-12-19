package app.slidetodelete.data.protect

import androidx.room.withTransaction
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.BucketChoiceRow
import app.slidetodelete.data.db.ProtectedBucketEntity
import app.slidetodelete.data.db.ProtectedBucketRow
import app.slidetodelete.data.db.ProtectionSettingEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** What a staging action did: [staged] items staged, [protectedSkipped] left alone because they are protected. */
data class StageOutcome(val staged: Int, val protectedSkipped: Int = 0)

/**
 * Protect favourites and albums. The rules themselves are SQL ([app.slidetodelete.data.db.MediaSql.IS_PROTECTED]),
 * read by every query that proposes items; this repository only edits what they read. Whenever protection grows,
 * items that were already staged and are now protected are un-staged in the same transaction.
 */
@Singleton
class ProtectionRepository @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    private val dao = db.protectionDao()

    /** "Protect favourites"; on by default. */
    val protectFavorites: Flow<Boolean> = dao.observeProtectFavorites().map { it ?: true }.distinctUntilChanged()

    val protectedBuckets: Flow<List<ProtectedBucketRow>> = dao.observeProtectedBuckets()

    val protectedBucketIds: Flow<Set<Long>> = dao.observeProtectedBucketIds().map { it.toSet() }.distinctUntilChanged()

    /** Every indexed album, for the "protect an album" picker. */
    val bucketChoices: Flow<List<BucketChoiceRow>> = dao.observeBucketChoices()

    /** Returns how many staged items were un-staged because they became protected. */
    suspend fun setProtectFavorites(enabled: Boolean): Int = db.withTransaction {
        dao.upsertSetting(ProtectionSettingEntity(protectFavorites = enabled))
        if (enabled) dao.unstageProtected() else 0
    }

    /** Protects an album. Returns how many of its staged items were un-staged. */
    suspend fun protectBucket(bucketId: Long, name: String? = null): Int = db.withTransaction {
        val label = name?.takeIf { it.isNotBlank() } ?: dao.indexedBucketName(bucketId)
        dao.insertBucket(ProtectedBucketEntity(bucketId, label, clock.millis()))
        dao.unstageProtected()
    }

    suspend fun unprotectBucket(bucketId: Long) = dao.deleteBucket(bucketId)
}
