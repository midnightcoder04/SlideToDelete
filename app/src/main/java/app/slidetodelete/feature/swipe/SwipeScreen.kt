package app.slidetodelete.feature.swipe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.feature.audio.rememberAudioPlayerState
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.media.MediaItem
import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.slidetodelete.data.db.AlbumChoiceRow
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.swipe.ActionBlock
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.feature.browse.shareIntent
import app.slidetodelete.ui.delete.MediaRequestEffect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.TopBarAction
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
fun SwipeRoute(
    onBack: () -> Unit,
    onReview: () -> Unit,
    onTrim: ((Long) -> Unit)? = null,
    viewModel: SwipeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val showHint by viewModel.showGestureHint.collectAsStateWithLifecycle()
    val autoplayAudio by viewModel.autoplayAudio.collectAsStateWithLifecycle()
    val actions by viewModel.actions.collectAsStateWithLifecycle()
    val album by viewModel.album.collectAsStateWithLifecycle()
    val albumChoices by viewModel.albumChoices.collectAsStateWithLifecycle()
    val leave by viewModel.leave.collectAsStateWithLifecycle()
    val applyRequest by viewModel.applyRequest.collectAsStateWithLifecycle()
    val context = LocalContext.current

    MediaRequestEffect(applyRequest, viewModel::onApplyLaunched, viewModel::onApplyResult)
    // The share sheet or the home button: start what "Shrink" queued, so it never waits for a return that may not come.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.startShrinks() }
    BackHandler { viewModel.leave(LeaveTarget.BACK) }

    val go = leave as? LeaveState.Go
    val doneText = go?.summary?.takeIf { !it.isEmpty && !it.hasProblems }?.let { applySummaryText(it) }
    LaunchedEffect(go) {
        if (go != null) {
            doneText?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            viewModel.onLeft()
            if (go.target == LeaveTarget.BACK) onBack() else onReview()
        }
    }

    SwipeScreen(
        state = state,
        actions = actions,
        album = album,
        albumChoices = albumChoices,
        autoplayAudio = autoplayAudio,
        showGestureHint = showHint,
        onGestureHintDismissed = viewModel::onGestureHintDismissed,
        onBack = { viewModel.leave(LeaveTarget.BACK) },
        onReview = { viewModel.leave(LeaveTarget.REVIEW) },
        onDecide = viewModel::decide,
        onBlocked = viewModel::onBlocked,
        onSetAlbum = viewModel::setAlbum,
        onUndo = viewModel::undo,
        onRestartSession = viewModel::restartSession,
        onResetKeeps = viewModel::resetKeeps,
        onResetKeepsShown = viewModel::onResetKeepsShown,
        messages = viewModel.messages,
        applying = leave == LeaveState.Applying,
        onTrim = onTrim,
    )

    (leave as? LeaveState.Report)?.let { report ->
        AlertDialog(
            onDismissRequest = viewModel::onReportDismissed,
            title = { Text(stringResource(R.string.swipe_apply_report_title)) },
            text = { Text(applySummaryText(report.summary)) },
            confirmButton = { TextButton(onClick = viewModel::onReportDismissed) { Text(stringResource(R.string.action_close)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeScreen(
    state: SwipeUiState,
    onBack: () -> Unit,
    onReview: () -> Unit,
    onDecide: (MediaItem, SwipeAction) -> Unit,
    onUndo: () -> Unit,
    onRestartSession: () -> Unit,
    onResetKeeps: () -> Unit,
    onResetKeepsShown: () -> Unit,
    showGestureHint: Boolean = false,
    onGestureHintDismissed: () -> Unit = {},
    autoplayAudio: Boolean = false,
    onTrim: ((Long) -> Unit)? = null,
    actions: SwipeActionMap = SwipeActionMap.DEFAULT,
    album: AlbumTarget? = null,
    albumChoices: List<AlbumChoiceRow> = emptyList(),
    onBlocked: (SwipeAction, ActionBlock) -> Unit = { _, _ -> },
    onSetAlbum: (AlbumTarget, MediaItem?) -> Unit = { _, _ -> },
    messages: Flow<SwipeMessage> = emptyFlow(),
    applying: Boolean = false,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.browse_share_title)
    // Album picker: open for the first "Move to an album" (then [pendingMove] gets moved once an album is picked) or
    // from "Change".
    var pickingAlbum by rememberSaveable { mutableStateOf(false) }
    var pendingMove by remember { mutableStateOf<MediaItem?>(null) }

    /**
     * What the screen does when a direction's action runs on [item]. Advancing actions have already flown the card
     * out; the others leave it in place.
     */
    fun act(item: MediaItem, action: SwipeAction) {
        val block = blockOf(action, item, album)
        when {
            block != null -> onBlocked(action, block)
            action == SwipeAction.SHARE -> try {
                context.startActivity(shareIntent(listOf(item), shareTitle))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, R.string.swipe_share_failed, Toast.LENGTH_SHORT).show()
            }
            action == SwipeAction.MOVE_TO_ALBUM && album == null -> {
                pendingMove = item
                pickingAlbum = true
            }
            else -> onDecide(item, action)
        }
    }
    // One player for the audio deck's top card; photo and video decks never create it.
    val audioPlayer = if (state.deckId == DeckId.Audio) rememberAudioPlayerState() else null
    var confirmResetKeeps by rememberSaveable { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<MediaItem?>(null) }
    val snackbar = remember { SnackbarHostState() }

    val resetMessage = state.resetKeepsResult?.let {
        pluralStringResource(R.plurals.swipe_reset_keeps_done, it, NumberFormat.getIntegerInstance().format(it))
    }
    LaunchedEffect(resetMessage) {
        if (resetMessage != null) {
            onResetKeepsShown()
            snackbar.showSnackbar(resetMessage)
        }
    }
    val resources = LocalResources.current
    LaunchedEffect(messages) {
        messages.collect { message ->
            val text = when (message) {
                SwipeMessage.ShrinkNotQueued -> resources.getString(R.string.swipe_shrink_not_queued)
                SwipeMessage.ShrinkAlreadyStarted -> resources.getString(R.string.swipe_shrink_undo_started)
                is SwipeMessage.Blocked -> when (message.block) {
                    ActionBlock.NOT_FOR_AUDIO -> resources.getString(R.string.swipe_blocked_audio_long, resources.getString(message.action.label))
                    ActionBlock.ALBUM_REFUSES_TYPE -> resources.getString(R.string.swipe_blocked_album_long, message.album?.name.orEmpty())
                }
            }
            snackbar.showSnackbar(text)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                title = state.deckId?.let { deckTitle(it, state.label) } ?: stringResource(R.string.feature_swipe_title),
                onBack = onBack,
                actions = {
                    if (state.deckId != null) {
                        Box {
                            TopBarAction(R.drawable.ic_more_vert, stringResource(R.string.action_more), { menuOpen = true })
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.swipe_menu_restart)) },
                                    onClick = {
                                        menuOpen = false
                                        onRestartSession()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.swipe_menu_reset_keeps)) },
                                    onClick = {
                                        menuOpen = false
                                        confirmResetKeeps = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (state.invalidDeck) {
            EmptyState(
                title = stringResource(R.string.swipe_invalid_deck),
                icon = R.drawable.ic_info,
                actionLabel = stringResource(R.string.action_back),
                onAction = onBack,
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        val top = state.cards.firstOrNull()
        val topState = remember(top?.id) { SwipeCardState() }
        val moveAssigned = actions.directionOf(SwipeAction.MOVE_TO_ALBUM) != null
        if (audioPlayer != null) {
            // A new top card stops the previous track; it starts by itself only with "Autoplay audio" on.
            LaunchedEffect(top?.id) {
                if (top != null && top.type == MediaType.AUDIO && autoplayAudio) audioPlayer.play(top.uri) else audioPlayer.stop()
            }
        }
        val cardArea = @Composable { cardModifier: Modifier ->
            Box(cardModifier, contentAlignment = Alignment.Center) {
                when {
                    state.loading -> LoadingState()
                    top == null -> DeckFinished(state, onReview, onRestartSession)
                    else -> SwipeCardStack(
                        items = state.cards,
                        topState = topState,
                        playVideo = viewing == null,
                        actions = actions,
                        album = album,
                        onAct = ::act,
                        onChangeAlbum = { pickingAlbum = true },
                        // Tapping an audio card plays or pauses it; other cards open full screen.
                        onOpen = { item ->
                            if (item.type == MediaType.AUDIO && audioPlayer != null) audioPlayer.toggle(item.uri) else viewing = item
                        },
                        modifier = Modifier.fillMaxSize(),
                        audioPlayer = audioPlayer,
                    )
                }
                if (showGestureHint && top != null) {
                    SwipeGestureHint(actions, onDismiss = onGestureHintDismissed, modifier = Modifier.align(Alignment.BottomCenter), album = album)
                }
                if (applying) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.align(Alignment.Center).padding(Spacing.l),
                    ) {
                        Row(Modifier.padding(Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(24.dp))
                            Spacer(Modifier.width(Spacing.m))
                            Text(stringResource(R.string.swipe_apply_working), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        // Undo stays reachable when the deck is finished.
        val actions = @Composable { vertical: Boolean ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (moveAssigned) {
                    AlbumRow(album, onChange = { pickingAlbum = true }, modifier = Modifier.padding(bottom = Spacing.s))
                }
                ActionButtons(
                    topState = topState,
                    top = top,
                    canUndo = state.canUndo,
                    actions = actions,
                    album = album,
                    onAct = ::act,
                    onUndo = onUndo,
                    vertical = vertical,
                )
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            if (maxWidth > maxHeight) {
                // Landscape: the card takes the height, decisions sit beside it.
                Row(Modifier.fillMaxSize().padding(horizontal = Spacing.l, vertical = Spacing.s)) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        ProgressHeader(state, onReview)
                        Spacer(Modifier.height(Spacing.s))
                        cardArea(Modifier.weight(1f).fillMaxWidth())
                    }
                    Spacer(Modifier.width(Spacing.l))
                    Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) { actions(true) }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(horizontal = Spacing.m)) {
                    ProgressHeader(state, onReview, Modifier.padding(horizontal = Spacing.xs))
                    Spacer(Modifier.height(Spacing.m))
                    cardArea(Modifier.weight(1f).fillMaxWidth())
                    Spacer(Modifier.height(Spacing.l))
                    actions(false)
                    Spacer(Modifier.height(Spacing.m))
                }
            }
        }
    }

    if (pickingAlbum) {
        AlbumPickerDialog(
            choices = albumChoices,
            current = album,
            onPick = { target ->
                pickingAlbum = false
                // The swipe that asked for an album now moves its card there.
                onSetAlbum(target, pendingMove)
                pendingMove = null
            },
            onDismiss = {
                pickingAlbum = false
                pendingMove = null
            },
        )
    }

    viewing?.let { FullScreenViewer(it, onDismiss = { viewing = null }, onTrim = onTrim?.let { trim -> { item -> viewing = null; trim(item.id) } }) }

    if (confirmResetKeeps) {
        AlertDialog(
            onDismissRequest = { confirmResetKeeps = false },
            title = { Text(stringResource(R.string.swipe_reset_keeps_title)) },
            text = { Text(stringResource(R.string.swipe_reset_keeps_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmResetKeeps = false
                    onResetKeeps()
                }) { Text(stringResource(R.string.action_reset)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetKeeps = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun ProgressHeader(state: SwipeUiState, onReview: () -> Unit, modifier: Modifier = Modifier) {
    val format = NumberFormat.getIntegerInstance()
    val progress by animateFloatAsState(state.progress, tween(400), label = "deck progress")
    Column(modifier.fillMaxWidth()) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                pluralStringResource(
                    R.plurals.swipe_remaining,
                    state.stats.remainingCount,
                    format.format(state.stats.remainingCount),
                ),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(vertical = Spacing.s),
            )
            if (state.staged.itemCount > 0) {
                FilledTonalButton(onClick = onReview) {
                    Text(
                        pluralStringResource(
                            R.plurals.swipe_staged_counter,
                            state.staged.itemCount,
                            format.format(state.staged.itemCount),
                            formatSize(state.staged.totalBytes),
                        ),
                    )
                }
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            strokeCap = StrokeCap.Round,
        )
    }
}

/**
 * Undo plus one round button per direction that does something, ordered left, up, down, right (a column beside the
 * card in landscape). Horizontal directions get the big buttons. A direction that cannot be used for the current card
 * is shown disabled with the reason as its label.
 */
@Composable
private fun ActionButtons(
    topState: SwipeCardState,
    top: MediaItem?,
    canUndo: Boolean,
    actions: SwipeActionMap,
    album: AlbumTarget?,
    onAct: (MediaItem, SwipeAction) -> Unit,
    onUndo: () -> Unit,
    vertical: Boolean,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    fun act(direction: SwipeDirection, action: SwipeAction) {
        val item = top ?: return
        if (advancesCard(action, item, album)) {
            scope.launch {
                if (topState.flyOut(direction)) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    onAct(item, action)
                }
            }
        } else {
            onAct(item, action)
        }
    }
    val buttons = @Composable { slot: Modifier ->
        RoundAction(
            icon = R.drawable.ic_undo,
            text = stringResource(R.string.swipe_action_undo),
            description = stringResource(R.string.swipe_action_undo),
            color = MaterialTheme.colorScheme.secondary,
            enabled = canUndo,
            small = true,
            modifier = slot,
        ) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onUndo()
        }
        actions.assigned.forEach { (direction, action) ->
            val block = top?.let { blockOf(action, it, album) }
            RoundAction(
                icon = action.icon,
                text = block?.let { stringResource(it.shortLabel) } ?: stringResource(action.buttonLabel),
                description = actionName(action, album),
                color = action.color,
                enabled = top != null && block == null,
                small = direction.vertical,
                modifier = slot,
            ) { act(direction, action) }
        }
    }
    if (vertical) {
        Column(
            Modifier.width(IntrinsicSize.Max).widthIn(max = 120.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { buttons(Modifier) }
    } else {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Top,
        ) { buttons(Modifier.weight(1f)) }
    }
}

/** The album "Move to an album" files into, with a way to change it. */
@Composable
private fun AlbumRow(album: AlbumTarget?, onChange: () -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_folder),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = Spacing.xs),
        )
        Text(
            album?.let { stringResource(R.string.swipe_album_current, it.name) } ?: stringResource(R.string.swipe_album_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onChange) {
            Text(stringResource(if (album == null) R.string.swipe_album_choose else R.string.swipe_album_change))
        }
    }
}

@Composable
private fun RoundAction(
    icon: Int,
    text: String,
    description: String,
    color: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(BIG_BUTTON), contentAlignment = Alignment.Center) {
            FilledIconButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.size(if (small) SMALL_BUTTON else BIG_BUTTON),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = color, contentColor = Color.White),
            ) {
                Icon(
                    painterResource(icon),
                    contentDescription = if (enabled || description == text) description else "$description, $text",
                    modifier = Modifier.size(if (small) 22.dp else 30.dp),
                )
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text,
            // Hyphenate long single words ("Favour-ite") instead of breaking them anywhere at large font sizes.
            style = MaterialTheme.typography.labelMedium.copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph),
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            // The button already carries the label for TalkBack.
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

@Composable
private fun DeckFinished(state: SwipeUiState, onReview: () -> Unit, onRestartSession: () -> Unit) {
    val format = NumberFormat.getIntegerInstance()
    val empty = state.stats.itemCount == 0
    EmptyState(
        title = stringResource(if (empty) R.string.swipe_empty_title else R.string.swipe_done_title),
        body = stringResource(if (empty) R.string.swipe_empty_body else R.string.swipe_done_body),
        icon = if (empty) R.drawable.ic_info else R.drawable.ic_check_circle,
        actionLabel = if (state.staged.itemCount > 0) stringResource(R.string.review_cta, formatSize(state.staged.totalBytes)) else null,
        onAction = onReview,
        secondaryLabel = if (state.skippedCount > 0) {
            pluralStringResource(R.plurals.swipe_bring_back_skipped, state.skippedCount, format.format(state.skippedCount))
        } else {
            null
        },
        onSecondary = onRestartSession,
    )
}

private val BIG_BUTTON = 68.dp
private val SMALL_BUTTON = 52.dp
