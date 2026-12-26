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
import app.slidetodelete.feature.swipe.label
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

    fun resetToDefaults() {
        viewModelScope.launch { preferences.resetSwipeActions() }
    }

    fun setAlbum(target: AlbumTarget) {
        viewModelScope.launch { preferences.setSwipeAlbumTarget(target) }
    }
}

@get:androidx.annotation.StringRes
private val SwipeDirection.settingsTitle: Int
    get() = when (this) {
        SwipeDirection.LEFT -> R.string.settings_swipe_left
        SwipeDirection.RIGHT -> R.string.settings_swipe_right
        SwipeDirection.UP -> R.string.settings_swipe_up
        SwipeDirection.DOWN -> R.string.settings_swipe_down
    }

@get:androidx.annotation.StringRes
private val SwipeAction?.description: Int
    get() = when (this) {
        SwipeAction.DELETE -> R.string.settings_swipe_desc_delete
        SwipeAction.KEEP -> R.string.settings_swipe_desc_keep
        SwipeAction.LATER -> R.string.settings_swipe_desc_later
        SwipeAction.SHARE -> R.string.settings_swipe_desc_share
        SwipeAction.FAVORITE -> R.string.settings_swipe_desc_favorite
        SwipeAction.MOVE_TO_ALBUM -> R.string.settings_swipe_desc_album
        SwipeAction.SHRINK -> R.string.settings_swipe_desc_shrink
        null -> R.string.settings_swipe_desc_none
    }

/**
 * "Swipe actions": one row per direction (opening a single-choice list of actions), the album for "Move to an album"
 * when that action is in use, "Buttons on the card" (small or hidden), "Swipe sounds", and "Reset to defaults" (directions and buttons). Each action sits on one direction only; picking an action that
 * is on another direction swaps the two, which the list says next to that action before it is picked.
 */
@Composable
fun SwipeActionsSection(modifier: Modifier = Modifier, viewModel: SwipeActionsViewModel = hiltViewModel()) {
    val actions by viewModel.actions.collectAsStateWithLifecycle()
    val album by viewModel.album.collectAsStateWithLifecycle()
    val choices by viewModel.albumChoices.collectAsStateWithLifecycle()
    val buttons by viewModel.buttons.collectAsStateWithLifecycle()
    val sounds by viewModel.sounds.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<SwipeDirection?>(null) }
    var pickingAlbum by rememberSaveable { mutableStateOf(false) }
    var pickingButtons by rememberSaveable { mutableStateOf(false) }

    SettingsGroup(
        stringResource(R.string.settings_section_swipe_actions),
        modifier,
        supporting = stringResource(R.string.settings_swipe_actions_body),
    ) {
        SwipeDirection.entries.forEach { direction ->
            NavigationRow(
                title = stringResource(direction.settingsTitle),
                body = stringResource(actions.actionFor(direction)?.label ?: R.string.swipe_action_none),
                onClick = { editing = direction },
            )
        }
        if (actions.directionOf(SwipeAction.MOVE_TO_ALBUM) != null) {
            NavigationRow(
                title = stringResource(R.string.settings_swipe_album),
                body = album?.name ?: stringResource(R.string.settings_swipe_album_none),
                onClick = { pickingAlbum = true },
            )
        }
        NavigationRow(
            title = stringResource(R.string.settings_swipe_buttons),
            body = stringResource(buttons.title),
            onClick = { pickingButtons = true },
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
            enabled = !actions.isDefault || buttons != SwipeButtons.DEFAULT,
            showChevron = false,
            onClick = viewModel::resetToDefaults,
        )
    }

    editing?.let { direction ->
        ActionChoiceDialog(
            direction = direction,
            actions = actions,
            onPick = { action ->
                editing = null
                viewModel.assign(direction, action)
            },
            onDismiss = { editing = null },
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
                            note = null,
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

@Composable
private fun ActionChoiceDialog(
    direction: SwipeDirection,
    actions: SwipeActionMap,
    onPick: (SwipeAction?) -> Unit,
    onDismiss: () -> Unit,
) {
    val current = actions.actionFor(direction)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(direction.settingsTitle)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Text(
                    stringResource(R.string.settings_swipe_one_each),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = Spacing.s),
                )
                (listOf<SwipeAction?>(null) + SwipeAction.entries).forEach { action ->
                    val partner = action?.let { actions.swapPartner(direction, it) }
                    val swapNote = partner?.let {
                        stringResource(
                            R.string.settings_swipe_swaps,
                            stringResource(it.label),
                            stringResource(current?.label ?: R.string.swipe_action_none),
                        )
                    }
                    ChoiceRow(
                        title = stringResource(action?.label ?: R.string.swipe_action_none),
                        body = stringResource(action.description),
                        note = swapNote,
                        selected = action == current,
                        onClick = { onPick(action) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** A radio row; the whole row is the touch target, and the text wraps freely at large font sizes. */
@Composable
private fun ChoiceRow(title: String, body: String, note: String?, selected: Boolean, onClick: () -> Unit) {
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
            if (note != null) {
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
