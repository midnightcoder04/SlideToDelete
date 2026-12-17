package app.slidetodelete.feature.settings

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.prefs.CleanupTotals
import app.slidetodelete.data.prefs.DeletionSettings
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.swipe.SwipeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val deletion: DeletionSettings = DeletionSettings(),
    /** UNAVAILABLE below Android 12, where the row is hidden. */
    val manageMedia: AccessStatus = AccessStatus.UNAVAILABLE,
    val keptCount: Int = 0,
    val totals: CleanupTotals = CleanupTotals(),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val accessRepository: AccessRepository,
    private val swipeRepository: SwipeRepository,
) : ViewModel() {

    // Access state is re-read on every resume by MainActivity, so returning from system settings updates it.
    val uiState: StateFlow<SettingsUiState> = combine(
        preferences.deletionSettings,
        accessRepository.state,
        swipeRepository.observeKeepCount(),
        preferences.cleanupTotals,
    ) { deletion, access, kept, totals ->
        SettingsUiState(deletion, access[AccessTier.MEDIA_MANAGEMENT], kept, totals)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun setSkipTrash(enabled: Boolean) {
        viewModelScope.launch { preferences.setSkipTrash(enabled) }
    }

    fun setConfirmBeforeCommit(enabled: Boolean) {
        viewModelScope.launch { preferences.setConfirmBeforeCommit(enabled) }
    }

    fun resetAllKeeps() {
        viewModelScope.launch { swipeRepository.resetAllKeeps() }
    }

    fun manageMediaIntent(): Intent? = accessRepository.manageMediaIntent()
}
