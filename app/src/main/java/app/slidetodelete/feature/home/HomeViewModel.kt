package app.slidetodelete.feature.home

import android.app.Activity
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.media.FolderSummary
import app.slidetodelete.data.media.IndexingState
import app.slidetodelete.data.media.MediaBreakdown
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.media.MediaRepository
import app.slidetodelete.data.storage.DeviceStorage
import app.slidetodelete.data.storage.DeviceStorageRepository
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.stats.GoalMath
import app.slidetodelete.data.stats.GoalProgress
import app.slidetodelete.data.suggestions.SuggestionStrip
import app.slidetodelete.data.suggestions.SuggestionsRepository
import app.slidetodelete.widget.WidgetUpdater
import java.time.Clock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val storage: DeviceStorage? = null,
    val media: MediaBreakdown = MediaBreakdown.Empty,
    val largestFolders: List<FolderSummary> = emptyList(),
    val indexing: IndexingState = IndexingState.Idle,
    val mediaAccess: AccessStatus = AccessStatus.GRANTED,
    val features: List<CleanupFeature> = CleanupFeature.entries,
    /** Items staged for deletion but not yet committed; home offers "Review staged" while non-empty. */
    val staged: StagedTotal = StagedTotal(0, 0L),
    /** Null when no goal is set. */
    val goal: GoalProgress? = null,
    val suggestions: SuggestionStrip = SuggestionStrip.Empty,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val accessRepository: AccessRepository,
    private val storageRepository: DeviceStorageRepository,
    mediaRepository: MediaRepository,
    indexScheduler: MediaIndexScheduler,
    swipeRepository: SwipeRepository,
    private val preferences: UserPreferencesRepository,
    private val suggestionsRepository: SuggestionsRepository,
    private val widgets: WidgetUpdater,
    private val clock: Clock,
) : ViewModel() {

    private val goal = combine(preferences.goal, preferences.cleanupTotals) { goal, totals ->
        goal?.let { GoalMath.progress(it, totals.bytesFreed) }
    }

    private val extras = combine(goal, suggestionsRepository.observe()) { g, s -> g to s }

    private val storage = MutableStateFlow<DeviceStorage?>(null)

    private val library = combine(
        mediaRepository.observeBreakdown(),
        mediaRepository.observeLargestFolders(LARGEST_FOLDERS),
        swipeRepository.observeStagedTotal(),
    ) { media, folders, staged -> Triple(media, folders, staged) }

    val uiState: StateFlow<HomeUiState> = combine(
        storage,
        library,
        indexScheduler.indexingState,
        accessRepository.state,
        extras,
    ) { storage, (media, folders, staged), indexing, access, (goal, suggestions) ->
        HomeUiState(
            storage = storage,
            media = media,
            largestFolders = folders,
            indexing = indexing,
            mediaAccess = access.media,
            staged = staged,
            goal = goal,
            suggestions = suggestions,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    val mediaPermissions: Array<String> = accessRepository.permissionsFor(AccessTier.MEDIA)

    /** Called on every resume; free space changes outside the app. */
    fun refreshStorage() {
        viewModelScope.launch { storage.value = storageRepository.read() }
    }

    fun onPermissionResult(activity: Activity?) {
        viewModelScope.launch { accessRepository.onRequestResult(activity) }
    }

    fun appSettingsIntent(): Intent = accessRepository.appSettingsIntent()

    /** Starts a new goal from now: only space freed from this moment on counts toward it. */
    fun setGoal(targetBytes: Long) {
        viewModelScope.launch {
            preferences.startGoal(targetBytes, clock.millis(), GoalMath::newGoal)
            widgets.requestUpdate()
        }
    }

    fun clearGoal() {
        viewModelScope.launch {
            preferences.clearGoal()
            widgets.requestUpdate()
        }
    }

    fun onGoalCelebrated() {
        viewModelScope.launch { preferences.setGoalCelebrated() }
    }

    fun dismissSuggestionPrompt() {
        viewModelScope.launch { suggestionsRepository.dismissPrompt() }
    }

    private companion object {
        const val LARGEST_FOLDERS = 5
    }
}
