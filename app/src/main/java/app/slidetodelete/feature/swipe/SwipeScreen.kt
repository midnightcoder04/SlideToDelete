package app.slidetodelete.feature.swipe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.swipe.SwipeDecision
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.SwipeDeleteColor
import app.slidetodelete.ui.theme.SwipeKeepColor
import app.slidetodelete.ui.theme.SwipeLaterColor
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
fun SwipeRoute(
    onBack: () -> Unit,
    onReview: () -> Unit,
    viewModel: SwipeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val showHint by viewModel.showGestureHint.collectAsStateWithLifecycle()
    SwipeScreen(
        state = state,
        showGestureHint = showHint,
        onGestureHintDismissed = viewModel::onGestureHintDismissed,
        onBack = onBack,
        onReview = onReview,
        onDecide = viewModel::decide,
        onUndo = viewModel::undo,
        onRestartSession = viewModel::restartSession,
        onResetKeeps = viewModel::resetKeeps,
        onResetKeepsShown = viewModel::onResetKeepsShown,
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
) {
    var menuOpen by remember { mutableStateOf(false) }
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
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.deckId?.let { deckTitle(it, state.label) } ?: stringResource(R.string.feature_swipe_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (state.deckId != null) {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.action_more))
                        }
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
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            if (state.invalidDeck) {
                Message(stringResource(R.string.swipe_invalid_deck))
                return@Column
            }
            ProgressHeader(state, onReview)
            Spacer(Modifier.height(12.dp))
            val top = state.cards.firstOrNull()
            val topState = remember(top?.id) { SwipeCardState() }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    state.loading -> CircularProgressIndicator()
                    top == null -> DeckFinished(state, onReview, onRestartSession)
                    else -> SwipeCardStack(
                        items = state.cards,
                        topState = topState,
                        playVideo = viewing == null,
                        onCommit = onDecide,
                        onOpen = { viewing = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (showGestureHint && top != null) {
                    SwipeGestureHint(onDismiss = onGestureHintDismissed, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
            Spacer(Modifier.height(16.dp))
            // Undo stays reachable when the deck is finished.
            ActionButtons(
                topState = topState,
                top = top,
                canUndo = state.canUndo,
                onDecide = onDecide,
                onUndo = onUndo,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    viewing?.let { FullScreenViewer(it, onDismiss = { viewing = null }) }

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
private fun ProgressHeader(state: SwipeUiState, onReview: () -> Unit) {
    val format = NumberFormat.getIntegerInstance()
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(
                    R.plurals.swipe_remaining,
                    state.stats.remainingCount,
                    format.format(state.stats.remainingCount),
                ),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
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
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ActionButtons(
    topState: SwipeCardState,
    top: MediaItem?,
    canUndo: Boolean,
    onDecide: (MediaItem, SwipeDecision) -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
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
    Row(
        modifier.padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundAction(R.drawable.ic_undo, R.string.swipe_action_undo, MaterialTheme.colorScheme.secondary, canUndo, small = true) { onUndo() }
        RoundAction(R.drawable.ic_delete, R.string.swipe_action_delete, SwipeDeleteColor, enabled) { act(SwipeDecision.DELETE) }
        RoundAction(R.drawable.ic_arrow_upward, R.string.swipe_action_later, SwipeLaterColor, enabled, small = true) { act(SwipeDecision.LATER) }
        RoundAction(R.drawable.ic_check, R.string.swipe_action_keep, SwipeKeepColor, enabled) { act(SwipeDecision.KEEP) }
    }
}

@Composable
private fun RoundAction(
    icon: Int,
    label: Int,
    color: Color,
    enabled: Boolean,
    small: Boolean = false,
    onClick: () -> Unit,
) {
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(if (small) 48.dp else 64.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = color, contentColor = Color.White),
    ) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

@Composable
private fun DeckFinished(state: SwipeUiState, onReview: () -> Unit, onRestartSession: () -> Unit) {
    val format = NumberFormat.getIntegerInstance()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
        Text(
            stringResource(if (state.stats.itemCount == 0) R.string.swipe_empty_title else R.string.swipe_done_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (state.stats.itemCount == 0) R.string.swipe_empty_body else R.string.swipe_done_body),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        if (state.staged.itemCount > 0) {
            Button(onClick = onReview) {
                Text(stringResource(R.string.review_cta, formatSize(state.staged.totalBytes)))
            }
            Spacer(Modifier.height(8.dp))
        }
        if (state.skippedCount > 0) {
            OutlinedButton(onClick = onRestartSession) {
                Text(pluralStringResource(R.plurals.swipe_bring_back_skipped, state.skippedCount, format.format(state.skippedCount)))
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}
