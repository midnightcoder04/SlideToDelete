package app.slidetodelete.feature.home

import android.app.Activity
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.prefs.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val accessRepository: AccessRepository,
    private val preferences: UserPreferencesRepository,
) : ViewModel() {

    /** Null until read. The introduction runs before the permission step on first launch. */
    val introSeen: StateFlow<Boolean?> = preferences.introSeen
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun onIntroDone() {
        viewModelScope.launch { preferences.setIntroSeen() }
    }

    val mediaStatus: StateFlow<AccessStatus> = accessRepository.state
        .map { it.media }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), accessRepository.state.value.media)

    val permissions: Array<String> = accessRepository.permissionsFor(AccessTier.MEDIA)

    fun onPermissionResult(activity: Activity?) {
        viewModelScope.launch { accessRepository.onRequestResult(activity) }
    }

    fun appSettingsIntent(): Intent = accessRepository.appSettingsIntent()
}
