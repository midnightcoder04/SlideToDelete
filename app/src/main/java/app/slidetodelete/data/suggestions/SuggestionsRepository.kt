package app.slidetodelete.data.suggestions

import androidx.sqlite.db.SimpleSQLiteQuery
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.apps.AppsRepository
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.dupfiles.DuplicateFileRules
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.smart.AgePreset
import app.slidetodelete.data.swipe.SqlQuery
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Home's quick wins, from aggregate queries over the existing index and analysis cache plus the app list the
 * unused-apps screen last loaded. Observing this never starts indexing, analysis or a file scan.
 */
@OptIn(FlowPreview::class)
@Singleton
class SuggestionsRepository @Inject constructor(
    db: AppDatabase,
    private val access: AccessRepository,
    private val apps: AppsRepository,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
) {
    private val dao = db.suggestionsDao()
    private val fileHashDao = db.fileHashDao()

    fun observe(): Flow<SuggestionStrip> {
        // Fixed when Home subscribes; a day's drift in "older than 30 days" is irrelevant for a hint.
        val cutoff = AgePreset.DAYS_30.cutoffMillis(clock.instant(), clock.zone)
        val media = combine(
            dao.observeHashRows(SuggestionQueries.duplicateRows().toRoom())
                .map { rows -> SuggestionRanker.duplicates(rows.map { HashRow(it.hash, it.sizeBytes, it.isKept) }) },
            dao.observeCount(SuggestionQueries.oldScreenshots(cutoff).toRoom())
                .map { Suggestion(SuggestionKind.OLD_SCREENSHOTS, it.count, it.bytes) },
            dao.observeCount(SuggestionQueries.largeVideos(SuggestionRanker.LARGE_VIDEO_BYTES).toRoom())
                .map { Suggestion(SuggestionKind.LARGE_VIDEOS, it.count, it.bytes) },
            dao.observeFolderTotals(SuggestionQueries.folderTotals().toRoom())
                .map { rows -> SuggestionRanker.chat(rows.map { FolderTotalRow(it.relativePath, it.count, it.bytes) }) },
        ) { dup, shots, videos, chat -> listOf(dup, shots, videos, chat) }
            // The indexer writes in batches; recomputing once it settles is enough for a hint.
            .debounce(DEBOUNCE_MILLIS)

        val duplicateFiles = fileHashDao.observeDuplicateRows().map { rows ->
            val (count, bytes) = DuplicateFileRules.hintBytes(rows.map { Triple(it.location, it.sizeBytes, it.fullHash) })
            Suggestion(SuggestionKind.DUPLICATE_FILES, count, bytes)
        }
        return combine(media, apps.lastLoaded, access.state, preferences.suggestionPromptDismissed, duplicateFiles) { m, appList, state, dismissed, dupFiles ->
            SuggestionRanker.rank(
                SuggestionInputs(
                    duplicates = m[0],
                    oldScreenshots = m[1],
                    largeVideos = m[2],
                    chat = m[3],
                    unusedApps = appList?.let { SuggestionRanker.unusedApps(it, clock.millis()) },
                    duplicateFiles = dupFiles,
                    fileAccess = access.hasAllFilesAccess() || access.hasFolderGrants(),
                    mediaAccess = state.media.hasAccess,
                    usageAccess = state[AccessTier.USAGE_ACCESS] == AccessStatus.GRANTED,
                    promptDismissed = dismissed,
                ),
            )
        }.distinctUntilChanged()
    }

    suspend fun dismissPrompt() = preferences.setSuggestionPromptDismissed()

    private fun SqlQuery.toRoom() = SimpleSQLiteQuery(sql, args.toTypedArray())

    private companion object {
        const val DEBOUNCE_MILLIS = 500L
    }
}
