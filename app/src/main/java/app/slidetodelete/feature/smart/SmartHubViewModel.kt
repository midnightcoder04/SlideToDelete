package app.slidetodelete.feature.smart

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.access.AllFilesAccess
import app.slidetodelete.data.access.FolderGrantRepository
import app.slidetodelete.data.analysis.AnalysisState
import app.slidetodelete.data.analysis.MediaAnalysisScheduler
import app.slidetodelete.data.categories.CategoryRegistry
import app.slidetodelete.data.categories.PhotoCategory
import app.slidetodelete.data.categories.PhotoClassifier
import app.slidetodelete.data.db.MediaDao
import app.slidetodelete.data.dupfiles.DuplicateFilesRepository
import app.slidetodelete.data.dupfiles.DuplicateFilesScheduler
import app.slidetodelete.data.dupfiles.DuplicateFilesState
import app.slidetodelete.data.files.DownloadCategory
import app.slidetodelete.data.files.FileAccessMode
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.files.FilesScanState
import app.slidetodelete.data.files.byCategory
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.smart.AgePreset
import app.slidetodelete.data.smart.CardSummary
import app.slidetodelete.data.smart.SmartAnalysis
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.data.smart.SmartCleanupRepository
import app.slidetodelete.data.smart.SmartSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

/** One hub card. [summary] is null while loading or when a non-media card has not been scanned. */
data class HubCard(
    val card: SmartCard,
    val summary: CardSummary?,
    val scanning: Boolean = false,
    /** Non-media card without the access it needs. */
    val needsAccess: Boolean = false,
)

/** One row of the Categories section: a category and its photos at the default confidence (null while loading). */
data class CategoryRow(val category: PhotoCategory, val summary: CardSummary?)

data class SmartHubUiState(
    val loaded: Boolean = false,
    val analysis: AnalysisState = AnalysisState.Idle,
    val photoCount: Int = 0,
    val photosAnalyzed: Int = 0,
    val cards: List<HubCard> = emptyList(),
    val fileMode: FileAccessMode = FileAccessMode.NONE,
    /** False in the `play` flavor: the empty-folders card and all-files prompts are hidden. */
    val allFilesSupported: Boolean = false,
    val allFilesStatus: AccessStatus = AccessStatus.UNAVAILABLE,
    /** One row per enabled category (`CategoryRegistry`). */
    val categories: List<CategoryRow> = emptyList(),
    val photosCategorised: Int = 0,
    /** The classifier could not be loaded on this device. */
    val categoriesUnavailable: Boolean = false,
    /** The library is still being read for the first time: nothing can be said about it yet. */
    val readingLibrary: Boolean = false,
    /** The duplicate check still has files to read. */
    val duplicatesPending: Boolean = false,
    val photosUnreadable: Int = 0,
    val photosSpared: Int = 0,
) {
    val analysisComplete: Boolean get() = photosAnalyzed >= photoCount

    /** Analysis still has work: visual signals, duplicates, or categories where the classifier runs. */
    val workPending: Boolean get() = !analysisComplete || duplicatesPending || (!categoriesUnavailable && photosCategorised < photoCount)
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SmartHubViewModel @Inject constructor(
    private val repository: SmartCleanupRepository,
    private val scheduler: MediaAnalysisScheduler,
    private val files: FilesRepository,
    private val grants: FolderGrantRepository,
    private val access: AccessRepository,
    allFiles: AllFilesAccess,
    preferences: UserPreferencesRepository,
    mediaDao: MediaDao,
    private val index: MediaIndexScheduler,
    private val clock: Clock,
    private val duplicateFiles: DuplicateFilesRepository,
    private val duplicateScheduler: DuplicateFilesScheduler,
    private val classifier: PhotoClassifier,
) : ViewModel() {

    private val allFilesSupported = allFiles.supported

    val uiState: StateFlow<SmartHubUiState> = combine(
        repository.snapshot,
        analysisState(),
        combine(files.state, duplicateFiles.state, ::Pair),
        combine(access.state, grants.grants) { state, _ -> state },
        combine(libraryRead(), mediaDao.observeCount(), ::Pair),
    ) { snapshot, analysis, (fileState, dupState), accessState, (indexing, indexed) ->
        val mode = files.accessMode()
        // The snapshot follows the index a moment later; until then "nothing found" would be wrong.
        val reading = snapshot != null && snapshot.itemCount == 0 && (indexing || indexed > 0)
        SmartHubUiState(
            loaded = snapshot != null,
            analysis = analysis,
            photoCount = snapshot?.photoCount ?: 0,
            photosAnalyzed = snapshot?.photosAnalyzed ?: 0,
            cards = cards(snapshot.takeUnless { reading }, fileState, dupState, mode, accessState[AccessTier.ALL_FILES]),
            fileMode = mode,
            allFilesSupported = allFilesSupported,
            allFilesStatus = accessState[AccessTier.ALL_FILES],
            categories = CategoryRegistry.shown.map { c -> CategoryRow(c, snapshot?.takeUnless { reading }?.let { SmartAnalysis.categorySummary(it, c) }) },
            photosCategorised = snapshot?.photosCategorised ?: 0,
            categoriesUnavailable = classifier.loadFailed,
            readingLibrary = reading,
            duplicatesPending = snapshot?.duplicatesPending ?: false,
            photosUnreadable = snapshot?.photosUnreadable ?: 0,
            photosSpared = snapshot?.photosSpared ?: 0,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SmartHubUiState(allFilesSupported = allFilesSupported))

    init {
        viewModelScope.launch {
            preferences.setSmartAnalysisEnabled()
            scheduler.requestNow()
        }
        // New photos while the hub is open: analyse them now rather than at the next charge.
        mediaDao.observeCount().distinctUntilChanged().drop(1).debounce(RESCAN_DEBOUNCE_MILLIS)
            .onEach { scheduler.requestNow() }
            .launchIn(viewModelScope)
        scanFilesIfNeeded()
    }

    private var paused = false

    /** The analysis; a finished run shows as running until its last results are here, or it would look unfinished. */
    private fun analysisState(): Flow<AnalysisState> {
        var before = AnalysisState.Idle
        return scheduler.state.transformLatest { state ->
            if (before.running && !state.running && !paused) delay(SETTLE_MILLIS)
            if (state.running) paused = false
            before = state
            emit(state)
        }
    }

    /** Whether the library is being read; over only a moment after the work ends, when its result has arrived here too. */
    private fun libraryRead(): Flow<Boolean> {
        var before = false
        return index.indexingState.map { it.running }.distinctUntilChanged().transformLatest { running ->
            if (before && !running) delay(SETTLE_MILLIS)
            before = running
            emit(running)
        }
    }

    /** Media is readable but original bytes are not: ask for ACCESS_MEDIA_LOCATION (no extra dialog). */
    fun needsOriginalAccess(): Boolean = access.hasMediaAccess() && !access.hasOriginalMediaAccess()

    /** Withheld items are retried by the next analysis run once access exists. */
    fun onOriginalAccessResult() {
        viewModelScope.launch { scheduler.requestNow() }
    }

    fun pauseAnalysis() {
        paused = true
        scheduler.cancel()
    }

    fun resumeAnalysis() {
        viewModelScope.launch { scheduler.requestNow() }
    }

    /** Looks for new photos first, then analyses again what could not be read, or [everything]. */
    fun analyseAgain(everything: Boolean) {
        index.requestSync()
        scheduler.requestAgain(everything)
    }

    fun scanDownloads() {
        viewModelScope.launch { files.scanDownloads() }
    }

    fun scanEmptyFolders() {
        viewModelScope.launch { files.scanEmptyFolders() }
    }

    /** Persists a folder picked in the system picker and scans it. */
    fun onFolderPicked(uri: Uri) {
        if (grants.add(uri)) scanDownloads()
    }

    /** Called on resume: access may have changed in system settings. */
    fun onResume() = scanFilesIfNeeded()

    private fun scanFilesIfNeeded() {
        val state = files.state.value
        val mode = files.accessMode()
        if (mode != FileAccessMode.NONE && !state.scanningDownloads && (state.downloads == null || state.downloads.mode != mode)) {
            scanDownloads()
        }
        if (mode == FileAccessMode.ALL_FILES && !state.scanningEmptyFolders && state.emptyFolders == null) scanEmptyFolders()
    }

    /** Duplicate files are scanned only when asked (a scan can read many files), as foreground work. */
    fun scanDuplicateFiles() = duplicateScheduler.start()

    private fun cards(
        snapshot: SmartSnapshot?,
        fileState: FilesScanState,
        dupState: DuplicateFilesState,
        mode: FileAccessMode,
        allFiles: AccessStatus,
    ): List<HubCard> {
        val now = clock.instant()
        val zone = clock.zone
        return SmartCard.entries.mapNotNull { card ->
            when (card) {
                SmartCard.DOWNLOADS -> {
                    val result = fileState.downloads?.takeIf { mode != FileAccessMode.NONE }
                    val summary = result?.let { r ->
                        val all = r.byCategory(AgePreset.MONTHS_6.cutoffMillis(now, zone)).values.flatten().distinctBy { it.location }
                        CardSummary(all.size, all.sumOf { it.sizeBytes })
                    }
                    HubCard(card, summary, scanning = fileState.scanningDownloads, needsAccess = mode == FileAccessMode.NONE)
                }
                SmartCard.DUPLICATE_FILES -> {
                    val result = dupState.result?.takeIf { mode != FileAccessMode.NONE && it.mode == mode }
                    val summary = result?.let { r -> CardSummary(r.groups.sumOf { it.extras().size }, r.groups.sumOf { it.reclaimable() }) }
                    HubCard(card, summary, scanning = dupState.running, needsAccess = mode == FileAccessMode.NONE)
                }
                SmartCard.EMPTY_FOLDERS -> if (!allFilesSupported) {
                    null
                } else {
                    val summary = fileState.emptyFolders?.takeIf { mode == FileAccessMode.ALL_FILES }?.let { CardSummary(it.folders.size, 0L) }
                    HubCard(card, summary, scanning = fileState.scanningEmptyFolders, needsAccess = allFiles != AccessStatus.GRANTED)
                }
                // Categories have their own section (one row per category).
                SmartCard.CATEGORY -> null
                else -> HubCard(card, snapshot?.let { SmartAnalysis.summary(card, it, now, zone) })
            }
        }
    }

    private companion object {
        const val RESCAN_DEBOUNCE_MILLIS = 3_000L
        const val SETTLE_MILLIS = 2_500L
    }
}

/** Categories offered on the downloads view. */
val DOWNLOAD_TABS: List<DownloadCategory> = listOf(DownloadCategory.COPY, DownloadCategory.APK, DownloadCategory.LARGE, DownloadCategory.OLD)
