package app.slidetodelete.data.stats

import androidx.room.withTransaction
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.FreedEventEntity
import app.slidetodelete.data.db.TrashCreditEntity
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

    // --- Restores ------------------------------------------------------------------------------------

    /**
     * Remembers what was just counted (see [recordFreed]) for each media item moved to the system trash, by media id,
     * so a restore from the Trash screen can take exactly that back.
     */
    suspend fun rememberTrashed(counted: Map<Long, Pair<FreedSource, FreedAmount>>) {
        if (counted.isEmpty()) return
        val now = clock.millis()
        val rows = counted.map { (id, c) -> TrashCreditEntity(id, c.first, c.second.bytes, c.second.items, now) }
        rows.chunked(CHUNK).forEach { dao.upsertCredits(it) }
    }

    /** Takes media restored from the system trash through this app back out of the stats; others are ignored. */
    suspend fun recordMediaRestored(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val credits = ids.distinct().chunked(CHUNK).flatMap { dao.credits(it) }
        forgetTrashCredits(ids)
        recordRestored(credits.map { RestoredCredit(it.source, it.bytes, it.items, it.freedAtMillis) })
    }

    /** Drops credits of items that left the trash some other way (deleted for good, expired, restored elsewhere). */
    suspend fun forgetTrashCredits(ids: Collection<Long>) {
        ids.distinct().chunked(CHUNK).forEach { dao.deleteCredits(it) }
    }

    /** Keeps only the credits of items still in the system trash ([trashedIds]). */
    suspend fun pruneTrashCredits(trashedIds: Set<Long>) {
        forgetTrashCredits(dao.creditIds().filter { it !in trashedIds })
    }

    /**
     * Compensates [credits] (items restored through this app): negative `freed_event` rows per source, dated at the
     * original freeing, plus the lifetime total and goal baseline. Nothing goes below zero.
     */
    suspend fun recordRestored(credits: List<RestoredCredit>) {
        val real = credits.filter { it.bytes > 0 || it.items > 0 }
        if (real.isEmpty()) return
        db.withTransaction {
            val logged = dao.bySource()
            val events = RestoreCompensation.events(
                real,
                logged.associate { it.source to it.bytes },
                logged.associate { it.source to it.items.toLong() },
            )
            if (events.isNotEmpty()) {
                dao.insert(events.map { FreedEventEntity(atMillis = it.atMillis, source = it.source, bytes = -it.bytes, items = -it.items) })
            }
        }
        preferences.applyRestored { current, goalSetAt -> RestoreCompensation.totals(current, goalSetAt, real) }
        widgets.requestUpdate()
    }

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
