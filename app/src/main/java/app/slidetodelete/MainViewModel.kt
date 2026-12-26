package app.slidetodelete

import kotlinx.coroutines.flow.first
import app.slidetodelete.data.swipe.DeckResolver
import app.slidetodelete.data.swipe.DeckId
import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.prefs.AppearanceSettings
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.reminders.ReminderKind
import app.slidetodelete.data.reminders.ReminderPlanner
import app.slidetodelete.navigation.AppRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface RootUiState {
    data object Loading : RootUiState
    data class Ready(val hasMediaAccess: Boolean) : RootUiState
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val accessRepository: AccessRepository,
    private val indexScheduler: MediaIndexScheduler,
    private val preferences: UserPreferencesRepository,
    private val deckResolver: DeckResolver,
) : ViewModel() {

    val uiState: StateFlow<RootUiState> =
        combine(accessRepository.resolved, accessRepository.state) { resolved, state ->
            if (!resolved) RootUiState.Loading else RootUiState.Ready(state.media.hasAccess)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, RootUiState.Loading)

    val appearance: StateFlow<AppearanceSettings> =
        preferences.appearance.stateIn(viewModelScope, SharingStarted.Eagerly, AppearanceSettings())

    private val _pendingRoute = MutableStateFlow<AppRoute?>(null)

    /** A screen to open once (from a notification or the widget); cleared by [onPendingRouteHandled]. */
    val pendingRoute: StateFlow<AppRoute?> = _pendingRoute.asStateFlow()

    fun openRoute(route: AppRoute) {
        _pendingRoute.value = route
    }

    /** Opens the deck swiped last, or the deck list when there is none (any more). */
    fun openLastDeck() {
        viewModelScope.launch {
            val deck = preferences.lastDeckKey.first()?.let(DeckId::parse)?.takeIf { deckResolver.resolve(it) != null }
            openRoute(if (deck != null) AppRoute.SwipeDeck(deck.key) else AppRoute.Swipe)
        }
    }

    fun onPendingRouteHandled() {
        _pendingRoute.value = null
    }

    /** A reminder was tapped: it was useful, so its dismissal streak ends. */
    fun onReminderOpened(kind: ReminderKind) {
        viewModelScope.launch { preferences.updateReminderState { ReminderPlanner.onOpened(it, kind) } }
    }

    /**
     * Grants can change in system settings while we are in the background (and on Android 14+ the
     * selected-photos set can change), so re-check on every resume and resync the index if readable.
     * [activity] is used only for this call, never stored.
     */
    fun onResume(activity: Activity) {
        viewModelScope.launch {
            accessRepository.refresh(activity)
            if (accessRepository.state.value.media.hasAccess) {
                indexScheduler.requestSync()
                indexScheduler.watchForChanges()
            }
        }
    }
}
