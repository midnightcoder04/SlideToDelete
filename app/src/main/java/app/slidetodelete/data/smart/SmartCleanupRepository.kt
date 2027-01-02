package app.slidetodelete.data.smart

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import app.slidetodelete.data.analysis.MediaAnalysisScheduler
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.KeepDecisionEntity
import app.slidetodelete.data.db.StagedDeletionEntity
import app.slidetodelete.data.protect.StageOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.withContext
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read side of smart cleanup plus the decision writes behind its actions. Like the browser it only writes
 * decision tables and id-sets; files are deleted exclusively through Review and `data/delete`.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@Singleton
class SmartCleanupRepository @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
    analysis: MediaAnalysisScheduler,
) {
    private val dao = db.analysisDao()
    private val browseDao = db.browseDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** How long the last read and computation took; spaces the next ones while the analysis is writing. */
    @Volatile
    private var lastReadMillis = 0L

    /**
     * The current snapshot, recomputed off the main thread: at once after the index or a decision changes, and now and then
     * while the analyzer writes its results. Reading a large library holds up the analyzer's next write, so refreshing
     * after each of its batches made the analysis itself several times slower. Null until the first result.
     */
    val snapshot: StateFlow<SmartSnapshot?> = merge(
        db.invalidationTracker.createFlow(*LIBRARY_TABLES).debounce(DEBOUNCE_MILLIS),
        db.invalidationTracker.createFlow("media_analysis", emitInitialState = false).conflate().transform {
            emit(it)
            // The latest change waits here, so the last batch is never missed.
            delay(maxOf(ANALYSIS_REFRESH_MILLIS, lastReadMillis * READ_SHARE))
        },
        // The run is over: show its final result without that wait.
        analysis.state.map { it.running }.distinctUntilChanged().drop(1).filter { !it }.map { },
    ).mapLatest {
        val started = System.nanoTime()
        val q = SmartQueries.rows()
        SmartAnalysis.compute(dao.smartRows(SimpleSQLiteQuery(q.sql, q.args.toTypedArray())))
            .also { lastReadMillis = (System.nanoTime() - started) / 1_000_000 }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(KEEP_ALIVE_MILLIS), null)

    /**
     * Similar photos in one figure for Home. Read once per call instead of observed like [snapshot], so nothing is
     * recomputed for every swipe once the user has moved on.
     */
    suspend fun similarSummary(): SimilarSummary = withContext(Dispatchers.Default) {
        val q = SmartQueries.photoRows()
        SmartAnalysis.similarSummary(dao.smartRows(SimpleSQLiteQuery(q.sql, q.args.toTypedArray())))
    }

    /** Stores [ids] as the result set of [card] and returns its key for a `smartSet` filter. */
    suspend fun writeSet(card: SmartCard, ids: List<Long>): String = writeSet(card.setKey, ids)

    /** Stores [ids] under [setKey] (a card's or a category's, see `CategoryKeys`) and returns the key. */
    suspend fun writeSet(setKey: String, ids: List<Long>): String {
        dao.replaceSet(setKey, ids)
        return setKey
    }

    /**
     * Stages [ids] for deletion (un-keeping them first). Already staged items keep their row. Protected items are
     * skipped (and counted); smart cleanup never pre-selects them, but a user can tick one inside a group. [source] is
     * the deck_key written (per category for category results) and must start with [SOURCE_PREFIX].
     */
    suspend fun stage(ids: Collection<Long>, card: SmartCard, source: String = sourceKey(card)): StageOutcome = db.withTransaction {
        val now = clock.millis()
        val present = present(ids)
        val protectedIds = present.chunked(CHUNK).flatMapTo(HashSet()) { browseDao.protectedIds(it) }
        val allowed = present.filter { it !in protectedIds }
        allowed.chunked(CHUNK).forEach { chunk ->
            browseDao.deleteKeeps(chunk)
            browseDao.insertStagedIfAbsent(chunk.map { StagedDeletionEntity(it, now, source) })
        }
        StageOutcome(allowed.size, protectedIds.size)
    }

    /** Marks [ids] as kept (un-staging them first). [source] must start with [SOURCE_PREFIX]. */
    suspend fun keep(ids: Collection<Long>, card: SmartCard, source: String = sourceKey(card)): Int = db.withTransaction {
        val now = clock.millis()
        val present = present(ids)
        present.chunked(CHUNK).forEach { chunk ->
            browseDao.deleteStaged(chunk)
            browseDao.insertKeepsIfAbsent(chunk.map { KeepDecisionEntity(it, now, source) })
        }
        present.size
    }

    /**
     * One step of the "one group at a time" view: puts [ids] of [group] on the delete list and returns exactly the ones
     * added, for [undoStage]. Checked against the database as it is now, because the view can be a moment behind: kept and
     * protected items are left alone, and nothing is added when no identical copy would be left outside the list.
     */
    suspend fun stageStep(group: CleanupGroup, ids: Set<Long>, card: SmartCard): List<Long> = db.withTransaction {
        val now = clock.millis()
        val present = present(group.ids)
        val staged = present.chunked(CHUNK).flatMapTo(HashSet()) { browseDao.stagedIds(it) }
        val spared = present.chunked(CHUNK).flatMapTo(HashSet()) { browseDao.protectedIds(it) + browseDao.keptIds(it) }
        val adding = present.filter { it in group.safeMarks(ids) && it !in staged && it !in spared }
        if (group.exact && present.all { it in staged || it in adding }) return@withTransaction emptyList()
        adding.chunked(CHUNK).forEach { chunk -> browseDao.insertStagedIfAbsent(chunk.map { StagedDeletionEntity(it, now, sourceKey(card)) }) }
        adding
    }

    /** Marks all of [group] as kept and returns exactly the ones that were not before, for [undoKeep]. */
    suspend fun keepStep(group: CleanupGroup, card: SmartCard): List<Long> = db.withTransaction {
        val now = clock.millis()
        val present = present(group.ids)
        val decided = present.chunked(CHUNK).flatMapTo(HashSet()) { browseDao.keptIds(it) + browseDao.stagedIds(it) }
        val adding = present.filter { it !in decided }
        adding.chunked(CHUNK).forEach { chunk -> browseDao.insertKeepsIfAbsent(chunk.map { KeepDecisionEntity(it, now, sourceKey(card)) }) }
        adding
    }

    suspend fun undoStage(ids: List<Long>) = db.withTransaction { ids.chunked(CHUNK).forEach { browseDao.deleteStaged(it) } }

    suspend fun undoKeep(ids: List<Long>) = db.withTransaction { ids.chunked(CHUNK).forEach { browseDao.deleteKeeps(it) } }

    private suspend fun present(ids: Collection<Long>): List<Long> =
        ids.distinct().chunked(CHUNK).flatMap { browseDao.indexedIds(it) }

    companion object {
        /** deck_key written on staged/kept rows from smart cleanup: a source tag, not a deck. */
        fun sourceKey(card: SmartCard) = "$SOURCE_PREFIX${card.key}"

        /** Prefix of every [sourceKey]; stats attribute commits of these rows to smart cleanup. */
        const val SOURCE_PREFIX = "smart:"

        private const val CHUNK = 500
        private const val DEBOUNCE_MILLIS = 400L
        private const val ANALYSIS_REFRESH_MILLIS = 2_000L

        /** While analysing, at most about one part in this many of the time goes into refreshing the results. */
        private const val READ_SHARE = 5
        private val LIBRARY_TABLES =
            arrayOf("media_item", "keep_decision", "staged_deletion", "protected_bucket", "protection_setting", "favorite_request")
        private const val KEEP_ALIVE_MILLIS = 15_000L
    }
}
