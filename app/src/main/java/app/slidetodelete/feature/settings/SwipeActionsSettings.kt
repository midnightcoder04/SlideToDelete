package app.slidetodelete.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.slidetodelete.R
import app.slidetodelete.data.db.AlbumChoiceRow
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeButtons
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.feature.swipe.AlbumPickerDialog
import app.slidetodelete.ui.components.NavigationRow
import app.slidetodelete.ui.components.SwitchRow
import app.slidetodelete.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The swipe-action configuration: read by Settings, the introduction and the album row. */
@HiltViewModel
class SwipeActionsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    swipeRepository: SwipeRepository,
) : ViewModel() {

    /** Starts at the defaults; the stored value follows within a frame. */
    val actions: StateFlow<SwipeActionMap> = preferences.swipeActions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SwipeActionMap.DEFAULT)

    val album: StateFlow<AlbumTarget?> = preferences.swipeAlbumTarget
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val albumChoices: StateFlow<List<AlbumChoiceRow>> = swipeRepository.observeAlbumChoices()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "Buttons on the card"; starts at the default, the stored value follows within a frame. */
    val buttons: StateFlow<SwipeButtons> = preferences.swipeButtons
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SwipeButtons.DEFAULT)

    val sounds: StateFlow<Boolean> = preferences.swipeSounds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setSounds(enabled: Boolean) {
        viewModelScope.launch { preferences.setSwipeSounds(enabled) }
    }

    val fullScreen: StateFlow<Boolean> = preferences.swipeFullScreen
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setFullScreen(enabled: Boolean) {
        viewModelScope.launch { preferences.setSwipeFullScreen(enabled) }
    }

    /** Sideways swipes browse; the directions above then wait until it is turned off. */
    val browseMode: StateFlow<Boolean> = preferences.browseMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setBrowseMode(enabled: Boolean) {
        viewModelScope.launch { preferences.setBrowseMode(enabled) }
    }

    /** Whether the swipe tutorial has been seen (so "Show swipe tutorial" has something to do); null until read. */
    val tutorialSeen: StateFlow<Boolean?> = preferences.swipeHintSeen
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setButtons(buttons: SwipeButtons) {
        viewModelScope.launch { preferences.setSwipeButtons(buttons) }
    }

    /** The tutorial shows again the next time a deck is opened. */
    fun replayTutorial() {
        viewModelScope.launch { preferences.setSwipeHintSeen(false) }
    }

    fun assign(direction: SwipeDirection, action: SwipeAction?) {
        viewModelScope.launch { preferences.updateSwipeActions { it.assign(direction, action) } }
    }

    /** "Favourites instead of Decide later". */
    fun setFavoriteInsteadOfLater(on: Boolean) {
        viewModelScope.launch { preferences.updateSwipeActions { it.withFavoriteInsteadOfLater(on) } }
    }

    /** The usual directions; the buttons stay as they are. */
    fun resetDirections() {
        viewModelScope.launch { preferences.updateSwipeActions { SwipeActionMap.DEFAULT } }
    }

    fun resetToDefaults() {
        viewModelScope.launch { preferences.resetSwipeActions() }
    }

    fun setAlbum(target: AlbumTarget) {
        viewModelScope.launch { preferences.setSwipeAlbumTarget(target) }
    }
}

/**
 * "Swipe actions": the directions on a [SwipePad], favourites instead of "Decide later", the album for "Move to an album"
 * when that action is in use, "Full screen", "Swipe sounds", and "Reset to defaults" (directions and the card's buttons, which are set
 * under Advanced). While sideways swipes browse (also under Advanced) the directions are shown but cannot be changed.
 */
@Composable
fun SwipeActionsSection(modifier: Modifier = Modifier, viewModel: SwipeActionsViewModel = hiltViewModel()) {
    val actions by viewModel.actions.collectAsStateWithLifecycle()
    val album by viewModel.album.collectAsStateWithLifecycle()
    val choices by viewModel.albumChoices.collectAsStateWithLifecycle()
    val buttons by viewModel.buttons.collectAsStateWithLifecycle()
    val sounds by viewModel.sounds.collectAsStateWithLifecycle()
    val browsing by viewModel.browseMode.collectAsStateWithLifecycle()
    val fullScreen by viewModel.fullScreen.collectAsStateWithLifecycle()
    var pickingAlbum by rememberSaveable { mutableStateOf(false) }

    SettingsGroup(
        modifier = modifier,
        supporting = stringResource(if (browsing) R.string.settings_swipe_actions_browsing else R.string.settings_swipe_actions_body),
    ) {
        SwipePad(actions, viewModel::assign, Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s), enabled = !browsing)
        actions.favoriteInsteadOfLater?.takeUnless { browsing }?.let { on ->
            SwitchRow(
                title = stringResource(R.string.settings_swipe_favorite_instead),
                checked = on,
                onCheckedChange = viewModel::setFavoriteInsteadOfLater,
                body = stringResource(R.string.settings_swipe_favorite_instead_body),
            )
        }
        if (!browsing && actions.directionOf(SwipeAction.MOVE_TO_ALBUM) != null) {
            NavigationRow(
                title = stringResource(R.string.settings_swipe_album),
                body = album?.name ?: stringResource(R.string.settings_swipe_album_none),
                onClick = { pickingAlbum = true },
            )
        }
        SwitchRow(
            title = stringResource(R.string.settings_swipe_full_screen),
            checked = fullScreen,
            onCheckedChange = viewModel::setFullScreen,
            body = stringResource(R.string.settings_swipe_full_screen_body),
        )
        SwitchRow(
            title = stringResource(R.string.settings_swipe_sounds),
            checked = sounds,
            onCheckedChange = viewModel::setSounds,
            body = stringResource(R.string.settings_swipe_sounds_body),
        )
        NavigationRow(
            title = stringResource(R.string.settings_swipe_reset),
            body = stringResource(R.string.settings_swipe_reset_body),
            enabled = !actions.isDefault || buttons != SwipeButtons.DEFAULT || browsing,
            showChevron = false,
            onClick = viewModel::resetToDefaults,
        )
    }

    if (pickingAlbum) {
        AlbumPickerDialog(
            choices = choices,
            current = album,
            onPick = {
                pickingAlbum = false
                viewModel.setAlbum(it)
            },
            onDismiss = { pickingAlbum = false },
        )
    }
}

/** "Swipe sideways to browse" (under Advanced). */
@Composable
fun BrowseModeRow(viewModel: SwipeActionsViewModel = hiltViewModel()) {
    val browsing by viewModel.browseMode.collectAsStateWithLifecycle()
    SwitchRow(
        title = stringResource(R.string.settings_browse_mode),
        checked = browsing,
        onCheckedChange = viewModel::setBrowseMode,
        body = stringResource(R.string.settings_browse_mode_body),
    )
}

/** "Buttons on the card" (under Advanced): small or hidden. */
@Composable
fun SwipeButtonsRow(viewModel: SwipeActionsViewModel = hiltViewModel()) {
    val buttons by viewModel.buttons.collectAsStateWithLifecycle()
    var pickingButtons by rememberSaveable { mutableStateOf(false) }
    NavigationRow(
        title = stringResource(R.string.settings_swipe_buttons),
        body = stringResource(buttons.title),
        onClick = { pickingButtons = true },
    )
    if (pickingButtons) {
        AlertDialog(
            onDismissRequest = { pickingButtons = false },
            title = { Text(stringResource(R.string.settings_swipe_buttons)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    SwipeButtons.entries.forEach { choice ->
                        ChoiceRow(
                            title = stringResource(choice.title),
                            body = stringResource(choice.description),
                            selected = choice == buttons,
                            onClick = {
                                pickingButtons = false
                                viewModel.setButtons(choice)
                            },
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pickingButtons = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/**
 * "Show swipe tutorial" (in About, next to "Show introduction"): the first-run tutorial shows again on the next deck
 * opened. Disabled while it is already waiting to be shown.
 */
@Composable
fun SwipeTutorialRow(modifier: Modifier = Modifier, viewModel: SwipeActionsViewModel = hiltViewModel()) {
    val seen by viewModel.tutorialSeen.collectAsStateWithLifecycle()
    NavigationRow(
        title = stringResource(R.string.settings_show_swipe_tutorial),
        body = stringResource(if (seen == false) R.string.settings_show_swipe_tutorial_pending else R.string.settings_show_swipe_tutorial_body),
        onClick = viewModel::replayTutorial,
        modifier = modifier,
        icon = R.drawable.ic_swipe,
        enabled = seen == true,
        showChevron = false,
    )
}

@get:androidx.annotation.StringRes
private val SwipeButtons.title: Int
    get() = when (this) {
        SwipeButtons.SMALL -> R.string.settings_swipe_buttons_small
        SwipeButtons.HIDDEN -> R.string.settings_swipe_buttons_hidden
    }

@get:androidx.annotation.StringRes
private val SwipeButtons.description: Int
    get() = when (this) {
        SwipeButtons.SMALL -> R.string.settings_swipe_buttons_small_desc
        SwipeButtons.HIDDEN -> R.string.settings_swipe_buttons_hidden_desc
    }

/** A radio row; the whole row is the touch target, and the text wraps freely at large font sizes. */
@Composable
internal fun ChoiceRow(title: String, body: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(Spacing.s))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
