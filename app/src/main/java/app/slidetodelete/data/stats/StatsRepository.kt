package app.slidetodelete.data.stats

import androidx.room.withTransaction
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.FreedEventEntity
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.widget.WidgetUpdater
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

data class FreedAmount(val bytes: Long, val items: Int)

/** Pure attribution of removed media to the screen that staged it. */
object FreedAttribution {
    /** [removed] are (bytes, deck_key of the staged row or null) for each removed item. */
    fun bySource(removed: List<Pair<Long, String?>>): Map<FreedSource, FreedAmount> =
        removed.groupBy({ FreedSource.fromDeckKey(it.second) }, { it.first })
            .mapValues { (_, sizes) -> FreedAmount(sizes.sumOf { it.coerceAtLeast(0L) }, sizes.size) }
}

/**
 * The single place that records freed space: the lifetime total in preferences (which predates per-source
 * tracking) and one `freed_event` row per source. Called by `data/delete` only after a removal is confirmed.
 */
@Singleton
class StatsRepository @Inject constructor(
    private val db: AppDatabase,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
    private val widgets: WidgetUpdater,
) {
    private val dao = db.statsDao()

    /** Deck keys of the staged rows of [ids]; read before the rows are dropped. */
    suspend fun stagedKeys(ids: Collection<Long>): Map<Long, String> =
        ids.distinct().chunked(CHUNK).flatMap { db.swipeDao().stagedKeys(it) }.associate { it.mediaId to it.deckKey }

    suspend fun recordFreed(amounts: Map<FreedSource, FreedAmount>) {
        val positive = amounts.filterValues { it.bytes > 0 || it.items > 0 }
        if (positive.isEmpty()) return
        val now = clock.millis()
        preferences.addFreed(positive.values.sumOf { it.bytes }, positive.values.sumOf { it.items })
        db.withTransaction {
            dao.insert(positive.map { (source, amount) -> FreedEventEntity(atMillis = now, source = source, bytes = amount.bytes, items = amount.items) })
        }
        widgets.requestUpdate()
    }

    suspend fun recordFreed(source: FreedSource, bytes: Long, items: Int) =
        recordFreed(mapOf(source to FreedAmount(bytes, items)))

    fun observeSince(sinceMillis: Long): Flow<List<FreedAt>> =
        dao.observeSince(sinceMillis).map { rows -> rows.map { FreedAt(it.atMillis, it.bytes) } }

    fun observeBySource(): Flow<Map<FreedSource, Long>> =
        dao.observeBySource().map { rows -> rows.associate { it.source to it.bytes } }

    /** When per-source tracking first recorded something; null before any commit since version 1.0. */
    fun observeTrackingSince(): Flow<Long?> = dao.observeFirstEventMillis()

    private companion object {
        const val CHUNK = 500
    }
}
