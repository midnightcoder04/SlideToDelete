package app.slidetodelete.data.swipe

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import app.slidetodelete.data.compress.CompressionRepository
import app.slidetodelete.data.db.AlbumChoiceRow
import app.slidetodelete.data.db.AlbumMoveEntity
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.FavoriteRequestEntity
import app.slidetodelete.data.db.FavoriteRequestState
import app.slidetodelete.data.db.PendingCounts
import app.slidetodelete.data.db.DeckStatsRow
import app.slidetodelete.data.db.FolderDeckRow
import app.slidetodelete.data.db.KeepDecisionEntity
import app.slidetodelete.data.db.MonthDeckRow
import app.slidetodelete.data.db.RecapRow
import app.slidetodelete.data.db.SmartSetMemberEntity
import app.slidetodelete.data.db.StagedDeletionEntity
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.db.SwipeActionEntity
import app.slidetodelete.data.db.SwipeSessionEntity
import app.slidetodelete.data.db.toModel
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.prefs.UserPreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** Size of a deck and how far the user has got through it. */
data class DeckStats(
    val itemCount: Int,
    val totalBytes: Long,
    /** Not kept and not staged. */
    val undecidedCount: Int,
    val undecidedBytes: Long,
    /** Undecided and not skipped in the current session: what is left in the swipe queue. */
    val remainingCount: Int,
) {
    companion object {
        val Empty = DeckStats(0, 0L, 0, 0L, 0)
    }
}

/** What was decided in a deck's session, for the finished page. */
data class SessionRecap(
    /** Kept in any way: also favourites, album moves and shrinks. */
    val kept: Int = 0,
    /** Still on the delete list. */
    val listed: Int = 0,
    val listedBytes: Long = 0L,
) {
    val sorted: Int get() = kept + listed

    companion object {
        fun of(rows: List<RecapRow>): SessionRecap = rows.fold(SessionRecap()) { recap, row ->
            when (row.decision) {
                SwipeDecision.DELETE -> recap.copy(listed = row.itemCount, listedBytes = row.totalBytes)
                SwipeDecision.LATER -> recap
                SwipeDecision.KEEP, SwipeDecision.FAVORITE, SwipeDecision.MOVE, SwipeDecision.SHRINK ->
                    recap.copy(kept = recap.kept + row.itemCount)
            }
        }
    }
}

/** A staged item plus the row that staged it (kept so the review screen can restage it unchanged). */
data class StagedMedia(val item: MediaItem, val row: StagedDeletionEntity)

/**
 * Swipe decisions: the deck queue, staging, keeps and the persisted per-deck undo history.
 * Writes only to the decision tables; user files are touched exclusively by DeletionEngine.
 */
@Singleton
class SwipeRepository @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
    private val preferences: UserPreferencesRepository,
    private val compression: CompressionRepository,
) {
    private val dao = db.swipeDao()
    private val queues = db.swipeQueueDao()
    private val compressDao = db.compressDao()

    // --- Decks ------------------------------------------------------------------------------------

    fun observeQueue(deck: DeckDefinition, randomSeed: Long, limit: Int): Flow<List<MediaItem>> =
        dao.observeMedia(DeckQueryBuilder.queue(deck, randomSeed, limit).toRoom())
            .map { rows -> rows.map { it.toModel() } }
            .distinctUntilChanged()

    /**
     * All ids of the queue in deck order. Emits after every change, also one that leaves the list as it was: an item put
     * back by undo has to be seen even if its removal never was.
     */
    fun observeQueueIds(deck: DeckDefinition, randomSeed: Long): Flow<List<Long>> =
        dao.observeIds(DeckQueryBuilder.queueIds(deck, randomSeed).toRoom())

    /** The items with these [ids] that are in the index, by id. */
    fun observeItems(ids: List<Long>): Flow<Map<Long, MediaItem>> =
        if (ids.isEmpty()) {
            flowOf(emptyMap())
        } else {
            dao.observeMedia(DeckQueryBuilder.items(ids).toRoom())
                .map { rows -> rows.associate { it.id to it.toModel() } }
                .distinctUntilChanged()
        }

    fun observeStats(deck: DeckDefinition): Flow<DeckStats> =
        dao.observeStats(DeckQueryBuilder.stats(deck).toRoom()).map { it.toModel() }.distinctUntilChanged()

    suspend fun folderName(bucketId: Long): String? = dao.bucketName(bucketId)

    fun observeFolderDecks(): Flow<List<FolderDeckRow>> = dao.observeFolderDecks()

    fun observeMonthDecks(): Flow<List<MonthDeckRow>> = dao.observeMonthDecks()

    /**
     * Returns the deck's open session, starting one if there is none or it is over (see [sessionOver]). The "Decide
     * later" pile is offered as a whole each time: what was skipped again in it comes back, what was decided leaves it.
     */
    suspend fun openSession(deckKey: String): SwipeSessionEntity = db.withTransaction {
        if (deckKey == DeckId.Later.key) {
            fillPile()
            dao.deleteDecidedMembers(DeckId.Later.SET_KEY)
            dao.deleteActions(deckKey, SwipeDecision.LATER)
        }
        dao.session(deckKey)?.takeUnless { sessionOver(deckKey, it.startedAtMillis, clock.millis(), clock.zone) }
            ?: restartSession(deckKey)
    }

    /** Ends the session: skipped items come back and the undo history is cleared. Decisions stay. */
    suspend fun restartSession(deckKey: String): SwipeSessionEntity = db.withTransaction {
        dao.deleteActions(deckKey)
        newSession(deckKey).also { dao.putSession(it) }
    }

    /**
     * Starts a quick round: picks up to [size] random undecided photos and videos as the new contents of
     * [DeckId.Round] and restarts its session. Decisions made in earlier rounds stay. Returns how many items the round
     * has; 0 when nothing is left to sort (the previous round then stays as it was).
     */
    suspend fun startRound(size: Int): Int = db.withTransaction {
        val ids = dao.queryIds(DeckQueryBuilder.randomUndecidedIds(randomSeed(), size).toRoom())
        if (ids.isNotEmpty()) {
            db.analysisDao().replaceSet(DeckId.Round.SET_KEY, ids)
            restartSession(DeckId.Round.key)
        }
        ids.size
    }

    /** Puts what was skipped before there was a "Decide later" pile on it. Does nothing the next time. */
    suspend fun fillPile() = dao.addSkippedToSet(DeckId.Later.SET_KEY)

    /** What this deck's session decided so far. */
    fun observeRecap(deckKey: String): Flow<SessionRecap> =
        dao.observeRecap(deckKey).map(SessionRecap::of).distinctUntilChanged()

    fun observeHistorySize(deckKey: String): Flow<Int> = dao.observeActionCount(deckKey)

    // --- Decisions --------------------------------------------------------------------------------

    /**
     * Records a swipe (see [SwipeHistory.record]); [album] is required for [SwipeDecision.MOVE]. Returns the decision
     * actually recorded (a SHRINK of an item that is already queued or shrunk is recorded as a KEEP). A SHRINK job is
     * queued but the compression queue is not started here: the swipe screen starts it when the user leaves, so an
     * undo right after the swipe still finds the job waiting.
     */
    suspend fun record(deckKey: String, mediaId: Long, decision: SwipeDecision, album: AlbumTarget? = null): SwipeDecision {
        val recorded = db.withTransaction { SwipeHistory.record(store, deckKey, mediaId, decision, clock.millis(), album) }
        preferences.addSwipes(1)
        return recorded
    }

    // --- Favourite and album-move queues ------------------------------------------------------------

    /** What waits for the batched favourite and write requests. */
    fun observePendingCounts(): Flow<PendingCounts> = queues.observePendingCounts().distinctUntilChanged()

    /** Photo and video albums for the "Move to an album" picker. */
    fun observeAlbumChoices(): Flow<List<AlbumChoiceRow>> = queues.observeAlbumChoices()

    /** Undoes the newest action in [deckKey]'s session; returns it, or null if there was nothing to undo. */
    suspend fun undo(deckKey: String): SwipeRecord? =
        db.withTransaction { SwipeHistory.undo(store, deckKey) }?.also { preferences.addSwipes(-1) }

    // --- Staging ----------------------------------------------------------------------------------

    fun observeStagedTotal(): Flow<StagedTotal> = dao.observeStagedTotal().distinctUntilChanged()

    /** Staged items still in the index, most recently staged first. */
    fun observeStagedMedia(): Flow<List<StagedMedia>> =
        dao.observeStagedMedia().map { rows ->
            rows.map { StagedMedia(it.media.toModel(), StagedDeletionEntity(it.media.id, it.stagedAtMillis, it.deckKey)) }
        }

    /** Un-stages items from the review screen. The swipe history is left alone, so undo still works. */
    suspend fun unstage(ids: Collection<Long>) = db.withTransaction {
        ids.chunked(CHUNK).forEach { dao.deleteStaged(it) }
    }

    /** Puts previously staged rows back exactly as they were (review screen re-select). */
    suspend fun restage(rows: Collection<StagedDeletionEntity>) = db.withTransaction {
        rows.chunked(CHUNK).forEach { dao.upsertStaged(it) }
    }

    /** Called once items are confirmed gone from MediaStore: drops their staged rows and history. */
    suspend fun forgetRemoved(ids: Collection<Long>) = db.withTransaction {
        ids.chunked(CHUNK).forEach {
            dao.deleteStaged(it)
            dao.deleteActionsForMedia(it)
        }
    }

    // --- Keeps ------------------------------------------------------------------------------------

    fun observeKeepCount(): Flow<Int> = dao.observeKeepCount()

    /** Makes kept items inside [deck] swipeable again. Returns how many were reset. */
    suspend fun resetKeeps(deck: DeckDefinition): Int = db.withTransaction {
        val ids = dao.queryIds(DeckQueryBuilder.keptIds(deck).toRoom())
        ids.chunked(CHUNK).forEach { dao.deleteKeeps(it) }
        ids.size
    }

    suspend fun resetAllKeeps() = dao.deleteAllKeeps()

    // --- Internals --------------------------------------------------------------------------------

    private fun newSession(deckKey: String) =
        SwipeSessionEntity(deckKey, clock.millis(), randomSeed())

    private fun randomSeed() = Random.nextLong(0, Int.MAX_VALUE.toLong())

    private val store = object : DecisionStore {
        override suspend fun appendAction(deckKey: String, mediaId: Long, decision: SwipeDecision, atMillis: Long) {
            dao.insertAction(SwipeActionEntity(deckKey = deckKey, mediaId = mediaId, decision = decision, createdAtMillis = atMillis))
        }

        override suspend fun lastAction(deckKey: String): SwipeRecord? =
            dao.lastAction(deckKey)?.let { SwipeRecord(it.id, it.deckKey, it.mediaId, it.decision) }

        override suspend fun removeAction(actionId: Long) = dao.deleteAction(actionId)

        override suspend fun stage(mediaId: Long, deckKey: String, atMillis: Long) =
            dao.upsertStaged(listOf(StagedDeletionEntity(mediaId, atMillis, deckKey)))

        override suspend fun unstage(mediaId: Long) = dao.deleteStaged(listOf(mediaId))

        override suspend fun keep(mediaId: Long, deckKey: String, atMillis: Long) =
            dao.upsertKeep(KeepDecisionEntity(mediaId, atMillis, deckKey))

        override suspend fun unkeep(mediaId: Long) = dao.deleteKeeps(listOf(mediaId))

        override suspend fun isIndexed(mediaId: Long): Boolean = dao.isIndexed(mediaId)

        override suspend fun queueFavorite(mediaId: Long, deckKey: String, atMillis: Long) =
            queues.upsertFavorite(FavoriteRequestEntity(mediaId, deckKey, FavoriteRequestState.PENDING, atMillis))

        override suspend fun dropFavorite(mediaId: Long) = queues.deleteFavorites(listOf(mediaId))

        override suspend fun queueAlbumMove(mediaId: Long, deckKey: String, target: AlbumTarget, atMillis: Long) =
            queues.upsertMove(AlbumMoveEntity(mediaId, deckKey, target.relativePath, target.name, atMillis))

        override suspend fun dropAlbumMove(mediaId: Long) = queues.deleteMoves(listOf(mediaId))

        override suspend fun queueShrink(mediaId: Long, atMillis: Long): Boolean {
            if (compressDao.isBusy(mediaId)) return false
            val item = compressDao.media(listOf(mediaId)).firstOrNull()?.toModel() ?: return false
            val job = compression.swipeShrinkJob(item, atMillis) ?: return false
            compressDao.insert(listOf(job))
            return true
        }

        override suspend fun addToPile(mediaId: Long) =
            db.analysisDao().insertSetMembers(listOf(SmartSetMemberEntity(DeckId.Later.SET_KEY, mediaId)))

        override suspend fun removeFromPile(mediaId: Long) = dao.deleteSetMember(DeckId.Later.SET_KEY, mediaId)

        override suspend fun isSkippedAnywhere(mediaId: Long): Boolean = dao.hasAction(mediaId, SwipeDecision.LATER)

        override suspend fun dropShrink(mediaId: Long): Boolean = compressDao.deleteQueuedCompression(mediaId) > 0
    }

    private fun SqlQuery.toRoom() = SimpleSQLiteQuery(sql, args.toTypedArray())

    private fun DeckStatsRow.toModel() =
        DeckStats(itemCount, totalBytes, undecidedCount, undecidedBytes, remainingCount)

    companion object {
        private const val CHUNK = 500

        /**
         * Whether a session started at [startedAtMillis] is over by itself. Only "On this day" ends: tomorrow it holds
         * other items, so today's skips and undo history must not carry over.
         */
        internal fun sessionOver(deckKey: String, startedAtMillis: Long, nowMillis: Long, zone: ZoneId): Boolean {
            fun day(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
            return deckKey == DeckId.OnThisDay.key && day(startedAtMillis) != day(nowMillis)
        }
    }
}
