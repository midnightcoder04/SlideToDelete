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
import app.slidetodelete.data.prefs.AppearanceSettings
import app.slidetodelete.data.prefs.ThemeMode
import app.slidetodelete.data.reminders.ReminderSettingsChange
import kotlinx.coroutines.flow.first
import app.slidetodelete.data.reminders.ReminderNotifications
import app.slidetodelete.data.reminders.ReminderPlanner
import app.slidetodelete.data.reminders.ReminderScheduler
import app.slidetodelete.data.reminders.ReminderSettings
import app.slidetodelete.data.reset.AppDataResetter
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock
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
    val appearance: AppearanceSettings = AppearanceSettings(),
    val reminders: ReminderSettings = ReminderSettings(),
    val notificationsAllowed: Boolean = true,
)

/** Outcome of "Reset all app data", shown once. */
enum class ResetResult { BLOCKED_BY_COMPRESSION, DONE }

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val accessRepository: AccessRepository,
    private val swipeRepository: SwipeRepository,
    private val folderGrants: FolderGrantRepository,
    private val reminderScheduler: ReminderScheduler,
    private val reminderNotifications: ReminderNotifications,
    private val resetter: AppDataResetter,
    private val clock: Clock,
) : ViewModel() {

    private val folderAddFailed = MutableStateFlow(false)
    private val notificationsAllowed = MutableStateFlow(reminderNotifications.canPost())

    private val _resetResult = MutableStateFlow<ResetResult?>(null)
    val resetResult: StateFlow<ResetResult?> = _resetResult.asStateFlow()

    // Access state is re-read on every resume by MainActivity, so returning from system settings updates it.
    val uiState: StateFlow<SettingsUiState> = combine(
        combine(preferences.deletionSettings, accessRepository.state, swipeRepository.observeKeepCount(), preferences.cleanupTotals) { d, a, k, t ->
            SettingsUiState(d, a[AccessTier.MEDIA_MANAGEMENT], k, t, allFiles = a[AccessTier.ALL_FILES])
        },
        folderGrants.grants,
        folderAddFailed,
        preferences.compressionSettings,
    ) { base, grants, failed, compression -> base.copy(folders = grants, folderAddFailed = failed, compression = compression) }
        .combine(combine(preferences.appearance, preferences.reminderSettings, notificationsAllowed, ::Triple)) { base, (appearance, reminders, allowed) ->
            base.copy(appearance = appearance, reminders = reminders, notificationsAllowed = allowed)
        }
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

    // --- Appearance -------------------------------------------------------------------------------------

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { preferences.setTheme(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferences.setDynamicColor(enabled) }
    }

    // --- Reminders --------------------------------------------------------------------------------------

    /** Re-checked on resume: notifications can be blocked in system settings at any time. */
    fun refreshNotificationPermission() {
        notificationsAllowed.value = reminderNotifications.canPost()
    }

    /**
     * Applies a reminder change and (re)schedules the periodic check. Turning a kind on (or changing its time) starts
     * it fresh: its pause is lifted and slots before now never fire.
     */
    fun updateReminders(transform: (ReminderSettings) -> ReminderSettings) {
        viewModelScope.launch {
            // Settings has the only writer of reminder settings, so read-then-write cannot race with another edit.
            val old = preferences.reminderSettings.first()
            val updated = ReminderSettingsChange.apply(old, transform(old), clock.millis())
            preferences.updateReminderSettings { updated }
            val turnedOn = ReminderSettingsChange.turnedOn(old, updated)
            if (turnedOn.isNotEmpty()) {
                preferences.updateReminderState { state -> turnedOn.fold(state, ReminderPlanner::onReenabled) }
            }
            reminderScheduler.sync(updated)
            if (updated.anyEnabled) reminderNotifications.ensureChannel()
        }
    }

    // --- Reset ------------------------------------------------------------------------------------------

    fun resetAllData() {
        viewModelScope.launch {
            _resetResult.value = if (resetter.compressionActive()) {
                ResetResult.BLOCKED_BY_COMPRESSION
            } else {
                resetter.reset()
                ResetResult.DONE
            }
        }
    }

    fun onResetResultShown() {
        _resetResult.value = null
    }
}
