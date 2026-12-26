package app.slidetodelete.data.browse

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.BrowseRow
import app.slidetodelete.data.db.FilterSummaryRow
import app.slidetodelete.data.db.KeepDecisionEntity
import app.slidetodelete.data.db.StagedDeletionEntity
import app.slidetodelete.data.db.toModel
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.protect.StageOutcome
import app.slidetodelete.data.swipe.DeckOrder
import app.slidetodelete.data.swipe.MediaFilter
import app.slidetodelete.data.swipe.SqlQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Items picked for sharing; [totalSelected] is larger than [items].size when the share was capped. */
data class ShareBatch(val items: List<MediaItem>, val totalSelected: Int)

/**
 * Read side of the browser plus its bulk decisions (stage, keep). Writes only decision tables; deleting files
 * stays with DeletionEngine via the Review screen.
 */
@Singleton
class BrowseRepository @Inject constructor(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    private val dao = db.browseDao()

    /**
     * Paged rows for [filter] in [order]. Room's limit/offset paging source re-runs the page query on demand
     * and invalidates on any change to the media, kept or staged tables, so only a few pages are in memory.
     */
    fun pages(filter: MediaFilter, order: DeckOrder): Flow<PagingData<BrowseRow>> =
        Pager(
            config = PagingConfig(
                pageSize = PAGE_SIZE,
                prefetchDistance = PAGE_SIZE,
                initialLoadSize = PAGE_SIZE * 2,
                enablePlaceholders = true,
                maxSize = PAGE_SIZE * 10,
            ),
        ) { dao.pagingSource(BrowseQueryBuilder.rows(filter, order).toRoom()) }.flow

    fun observeSummary(filter: MediaFilter): Flow<FilterSummaryRow> =
        dao.observeSummary(BrowseQueryBuilder.summary(filter).toRoom()).distinctUntilChanged()

    /** The ids [selection] stands for under [filter], in [order], limited to items still in the index. */
    suspend fun selectedIds(selection: Selection, filter: MediaFilter, order: DeckOrder): List<Long> = when (selection) {
        is Selection.Only -> {
            val wanted = selection.items.keys.toList()
            val present = HashSet<Long>(wanted.size)
            wanted.chunked(CHUNK).forEach { present.addAll(dao.indexedIds(it)) }
            wanted.filter { it in present }
        }
        is Selection.AllExcept -> selection.resolve(dao.queryIds(BrowseQueryBuilder.matchingIds(filter, order).toRoom()))
    }

    /**
     * Stages the selection for deletion (un-keeping it first). Already staged items keep their row. Protected items
     * (favourites, protected albums) are skipped and counted in [StageOutcome.protectedSkipped].
     */
    suspend fun stage(selection: Selection, filter: MediaFilter, order: DeckOrder): StageOutcome = db.withTransaction {
        stageIdsLocked(selectedIds(selection, filter, order), SOURCE_KEY)
    }

    /**
     * Stages [ids] (items no longer in the index are ignored) under [sourceKey], skipping protected ones. The
     * database refuses protected rows anyway (MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER); the check here is what
     * lets the caller say how many were skipped.
     */
    suspend fun stageIds(ids: Collection<Long>, sourceKey: String): StageOutcome = db.withTransaction {
        val wanted = ids.distinct()
        val present = HashSet<Long>(wanted.size)
        wanted.chunked(CHUNK).forEach { present.addAll(dao.indexedIds(it)) }
        stageIdsLocked(wanted.filter { it in present }, sourceKey)
    }

    private suspend fun stageIdsLocked(ids: List<Long>, sourceKey: String): StageOutcome {
        val protectedIds = HashSet<Long>()
        ids.chunked(CHUNK).forEach { protectedIds.addAll(dao.protectedIds(it)) }
        val allowed = ids.filter { it !in protectedIds }
        val now = clock.millis()
        allowed.chunked(CHUNK).forEach { chunk ->
            dao.deleteKeeps(chunk)
            dao.insertStagedIfAbsent(chunk.map { StagedDeletionEntity(it, now, sourceKey) })
        }
        return StageOutcome(allowed.size, protectedIds.size)
    }

    /** Marks the selection as kept (un-staging it first), hiding it from every swipe deck. */
    suspend fun keep(selection: Selection, filter: MediaFilter, order: DeckOrder): Int = db.withTransaction {
        val ids = selectedIds(selection, filter, order)
        val now = clock.millis()
        ids.chunked(CHUNK).forEach { chunk ->
            dao.deleteStaged(chunk)
            dao.insertKeepsIfAbsent(chunk.map { KeepDecisionEntity(it, now, SOURCE_KEY) })
        }
        ids.size
    }

    /** Takes [id] off the delete list and forgets that it was kept: it is undecided again. */
    suspend fun clearDecision(id: Long) = db.withTransaction {
        dao.deleteStaged(listOf(id))
        dao.deleteKeeps(listOf(id))
    }

    /** Up to [limit] selected items in display order, for a share intent. */
    suspend fun shareBatch(selection: Selection, filter: MediaFilter, order: DeckOrder, limit: Int): ShareBatch {
        val ids = selectedIds(selection, filter, order)
        val picked = ids.take(limit)
        val byId = picked.chunked(CHUNK).flatMap { dao.mediaByIds(it) }.associateBy { it.id }
        return ShareBatch(picked.mapNotNull { byId[it]?.toModel() }, ids.size)
    }

    private fun SqlQuery.toRoom() = SimpleSQLiteQuery(sql, args.toTypedArray())

    companion object {
        /**
         * deck_key written on staged/kept rows created by the browser. It is a source tag, not a deck
         * (DeckId.parse returns null for it); nothing reads it back except as information.
         */
        const val SOURCE_KEY = "browse"
        const val PAGE_SIZE = 90
        private const val CHUNK = 500
    }
}
