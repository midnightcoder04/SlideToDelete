package app.slidetodelete.feature.home

import android.app.Activity
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.media.FolderSummary
import app.slidetodelete.data.media.IndexingState
import app.slidetodelete.data.media.MediaBreakdown
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.media.MediaRepository
import app.slidetodelete.data.storage.DeviceStorage
import app.slidetodelete.data.storage.DeviceStorageRepository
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
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val accessRepository: AccessRepository,
    private val storageRepository: DeviceStorageRepository,
    mediaRepository: MediaRepository,
    indexScheduler: MediaIndexScheduler,
) : ViewModel() {

    private val storage = MutableStateFlow<DeviceStorage?>(null)

    val uiState: StateFlow<HomeUiState> = combine(
        storage,
        mediaRepository.observeBreakdown(),
        mediaRepository.observeLargestFolders(LARGEST_FOLDERS),
        indexScheduler.indexingState,
        accessRepository.state,
    ) { storage, media, folders, indexing, access ->
        HomeUiState(
            storage = storage,
            media = media,
            largestFolders = folders,
            indexing = indexing,
            mediaAccess = access.media,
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

    private companion object {
        const val LARGEST_FOLDERS = 5
    }
}
