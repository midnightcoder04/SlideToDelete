package app.slidetodelete.feature.settings

import android.content.Intent
import android.net.Uri
import app.slidetodelete.data.access.FolderGrant
import app.slidetodelete.data.access.FolderGrantRepository
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.compress.CompressionSettings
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
    /** Tier 2 folders. */
    val folders: List<FolderGrant> = emptyList(),
    /** Tier 3; UNAVAILABLE in the `play` flavor, where its row does not exist. */
    val allFiles: AccessStatus = AccessStatus.UNAVAILABLE,
    val folderAddFailed: Boolean = false,
    val compression: CompressionSettings = CompressionSettings(),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val accessRepository: AccessRepository,
    private val swipeRepository: SwipeRepository,
    private val folderGrants: FolderGrantRepository,
) : ViewModel() {

    private val folderAddFailed = MutableStateFlow(false)

    // Access state is re-read on every resume by MainActivity, so returning from system settings updates it.
    val uiState: StateFlow<SettingsUiState> = combine(
        combine(preferences.deletionSettings, accessRepository.state, swipeRepository.observeKeepCount(), preferences.cleanupTotals) { d, a, k, t ->
            SettingsUiState(d, a[AccessTier.MEDIA_MANAGEMENT], k, t, allFiles = a[AccessTier.ALL_FILES])
        },
        folderGrants.grants,
        folderAddFailed,
        preferences.compressionSettings,
    ) { base, grants, failed, compression -> base.copy(folders = grants, folderAddFailed = failed, compression = compression) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun addFolder(uri: Uri) {
        folderAddFailed.value = !folderGrants.add(uri)
    }

    fun revokeFolder(grant: FolderGrant) = folderGrants.revoke(grant)

    fun onFolderMessageShown() {
        folderAddFailed.value = false
    }

    fun setSkipTrash(enabled: Boolean) {
        viewModelScope.launch { preferences.setSkipTrash(enabled) }
    }

    fun setConfirmBeforeCommit(enabled: Boolean) {
        viewModelScope.launch { preferences.setConfirmBeforeCommit(enabled) }
    }

    fun setCompression(transform: (CompressionSettings) -> CompressionSettings) {
        viewModelScope.launch { preferences.setCompressionSettings(transform(uiState.value.compression)) }
    }

    fun resetAllKeeps() {
        viewModelScope.launch { swipeRepository.resetAllKeeps() }
    }

    fun manageMediaIntent(): Intent? = accessRepository.manageMediaIntent()
}
