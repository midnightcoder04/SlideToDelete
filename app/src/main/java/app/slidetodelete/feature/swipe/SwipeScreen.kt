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
import app.slidetodelete.data.swipe.SwipeDecision
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.TopBarAction
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.SwipeDeleteColor
import app.slidetodelete.ui.theme.SwipeKeepColor
import app.slidetodelete.ui.theme.SwipeLaterColor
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
    SwipeScreen(
        state = state,
        autoplayAudio = autoplayAudio,
        showGestureHint = showHint,
        onGestureHintDismissed = viewModel::onGestureHintDismissed,
        onBack = onBack,
        onReview = onReview,
        onDecide = viewModel::decide,
        onUndo = viewModel::undo,
        onRestartSession = viewModel::restartSession,
        onResetKeeps = viewModel::resetKeeps,
        onResetKeepsShown = viewModel::onResetKeepsShown,
        onTrim = onTrim,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeScreen(
    state: SwipeUiState,
    onBack: () -> Unit,
    onReview: () -> Unit,
    onDecide: (MediaItem, SwipeDecision) -> Unit,
    onUndo: () -> Unit,
    onRestartSession: () -> Unit,
    onResetKeeps: () -> Unit,
    onResetKeepsShown: () -> Unit,
    showGestureHint: Boolean = false,
    onGestureHintDismissed: () -> Unit = {},
    autoplayAudio: Boolean = false,
    onTrim: ((Long) -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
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
                        onCommit = onDecide,
                        // Tapping an audio card plays or pauses it; other cards open full screen.
                        onOpen = { item ->
                            if (item.type == MediaType.AUDIO && audioPlayer != null) audioPlayer.toggle(item.uri) else viewing = item
                        },
                        modifier = Modifier.fillMaxSize(),
                        audioPlayer = audioPlayer,
                    )
                }
                if (showGestureHint && top != null) {
                    SwipeGestureHint(onDismiss = onGestureHintDismissed, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        // Undo stays reachable when the deck is finished.
        val actions = @Composable { vertical: Boolean ->
            ActionButtons(
                topState = topState,
                top = top,
                canUndo = state.canUndo,
                onDecide = onDecide,
                onUndo = onUndo,
                vertical = vertical,
            )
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

/** Undo, delete, later, keep: round buttons with a label under each (or a column beside the card in landscape). */
@Composable
private fun ActionButtons(
    topState: SwipeCardState,
    top: MediaItem?,
    canUndo: Boolean,
    onDecide: (MediaItem, SwipeDecision) -> Unit,
    onUndo: () -> Unit,
    vertical: Boolean,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    fun act(decision: SwipeDecision) {
        val item = top ?: return
        scope.launch {
            if (topState.flyOut(decision)) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onDecide(item, decision)
            }
        }
    }
    val enabled = top != null
    val buttons = @Composable { slot: Modifier ->
        RoundAction(R.drawable.ic_undo, R.string.swipe_action_undo, MaterialTheme.colorScheme.secondary, canUndo, small = true, modifier = slot) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onUndo()
        }
        RoundAction(R.drawable.ic_delete, R.string.swipe_action_delete, SwipeDeleteColor, enabled, modifier = slot) { act(SwipeDecision.DELETE) }
        RoundAction(R.drawable.ic_arrow_upward, R.string.swipe_action_later, SwipeLaterColor, enabled, small = true, modifier = slot) { act(SwipeDecision.LATER) }
        RoundAction(R.drawable.ic_check, R.string.swipe_action_keep, SwipeKeepColor, enabled, modifier = slot) { act(SwipeDecision.KEEP) }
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

@Composable
private fun RoundAction(
    icon: Int,
    label: Int,
    color: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    onClick: () -> Unit,
) {
    val text = stringResource(label)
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
                    contentDescription = text,
                    modifier = Modifier.size(if (small) 22.dp else 30.dp),
                )
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            textAlign = TextAlign.Center,
            maxLines = 2,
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
