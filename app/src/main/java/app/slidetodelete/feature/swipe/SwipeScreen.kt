package app.slidetodelete.feature.swipe

import app.slidetodelete.ui.theme.PhotoScrim
import app.slidetodelete.ui.theme.OnPhoto
import app.slidetodelete.data.swipe.SwipeDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
import app.slidetodelete.data.swipe.SwipeButtons
import app.slidetodelete.feature.browse.shareIntent
import app.slidetodelete.ui.delete.MediaRequestEffect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.emptyFlow
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.Bounce
import app.slidetodelete.ui.components.bounceScale
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.TopBarAction
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.semantics.semantics
import app.slidetodelete.data.swipe.SessionRecap
import app.slidetodelete.ui.components.Confetti
import java.text.NumberFormat

@Composable
fun SwipeRoute(
    onBack: () -> Unit,
    onReview: () -> Unit,
    onTrim: ((Long) -> Unit)? = null,
    onOpenDeck: (DeckId) -> Unit = {},
    viewModel: SwipeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tutorialSeen by viewModel.tutorialSeen.collectAsStateWithLifecycle()
    val buttons by viewModel.buttons.collectAsStateWithLifecycle()
    val autoplayAudio by viewModel.autoplayAudio.collectAsStateWithLifecycle()
    val actions by viewModel.actions.collectAsStateWithLifecycle()
    val album by viewModel.album.collectAsStateWithLifecycle()
    val albumChoices by viewModel.albumChoices.collectAsStateWithLifecycle()
    val leave by viewModel.leave.collectAsStateWithLifecycle()
    val applyRequest by viewModel.applyRequest.collectAsStateWithLifecycle()
    val soundOn by viewModel.soundOn.collectAsStateWithLifecycle()
    val nextDeck by viewModel.nextDeck.collectAsStateWithLifecycle()
    val recap by viewModel.recap.collectAsStateWithLifecycle()
    val anotherRound by viewModel.anotherRound.collectAsStateWithLifecycle()
    val celebrate by viewModel.celebrate.collectAsStateWithLifecycle()
    val returning by viewModel.returning.collectAsStateWithLifecycle()
    val fullScreen by viewModel.fullScreen.collectAsStateWithLifecycle()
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
            when (val target = go.target) {
                LeaveTarget.BACK -> onBack()
                LeaveTarget.REVIEW -> onReview()
                is LeaveTarget.Deck -> onOpenDeck(target.id)
                LeaveTarget.NEW_ROUND -> viewModel.startAnotherRound()
            }
        }
    }

    SwipeScreen(
        // Until the setting is read, so the card never opens in one layout and jumps to the other.
        state = if (fullScreen == null) state.copy(loading = true) else state,
        fullScreenSetting = fullScreen == true,
        onBrowseNext = viewModel::browseNext,
        onBrowsePrevious = viewModel::browsePrevious,
        actions = actions,
        album = album,
        albumChoices = albumChoices,
        autoplayAudio = autoplayAudio,
        tutorialSeen = tutorialSeen,
        onTutorialClosed = viewModel::onTutorialClosed,
        buttons = buttons,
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
        soundOn = soundOn,
        onSoundChange = viewModel::setSoundOn,
        nextDeck = nextDeck,
        onNextDeck = { viewModel.leave(LeaveTarget.Deck(it)) },
        returning = returning,
        onReturnShown = viewModel::onReturnShown,
        recap = recap,
        anotherRound = anotherRound,
        // Through "leave", so queued favourites and album moves are applied between rounds too.
        onAnotherRound = { viewModel.leave(LeaveTarget.NEW_ROUND) },
        celebrate = celebrate,
        onCelebrated = viewModel::onCelebrated,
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
    tutorialSeen: Boolean? = true,
    onTutorialClosed: () -> Unit = {},
    buttons: SwipeButtons? = SwipeButtons.DEFAULT,
    autoplayAudio: Boolean = false,
    onTrim: ((Long) -> Unit)? = null,
    actions: SwipeActionMap = SwipeActionMap.DEFAULT,
    album: AlbumTarget? = null,
    albumChoices: List<AlbumChoiceRow> = emptyList(),
    onBlocked: (SwipeAction, ActionBlock) -> Unit = { _, _ -> },
    onSetAlbum: (AlbumTarget, MediaItem?) -> Unit = { _, _ -> },
    messages: Flow<SwipeMessage> = emptyFlow(),
    applying: Boolean = false,
    soundOn: Boolean = false,
    onSoundChange: (Boolean) -> Unit = {},
    nextDeck: DeckEntry? = null,
    onNextDeck: (DeckId) -> Unit = {},
    returning: ReturningCard? = null,
    onReturnShown: () -> Unit = {},
    recap: SessionRecap? = null,
    anotherRound: Int? = null,
    onAnotherRound: () -> Unit = {},
    celebrate: Boolean = false,
    onCelebrated: () -> Unit = {},
    fullScreenSetting: Boolean = false,
    onBrowseNext: () -> Boolean = { false },
    onBrowsePrevious: () -> Boolean = { false },
) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.browse_share_title)
    // Album picker: open for the first "Move to an album" (then [pendingMove] gets moved once an album is picked) or
    // from "Change".
    var pickingAlbum by rememberSaveable { mutableStateOf(false) }
    var pendingMove by remember { mutableStateOf<MediaItem?>(null) }
    val haptics = LocalHapticFeedback.current
    val pulses = remember { ActionPulses() }
    val undo = {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        onUndo()
    }
    // The delete list in the top bar reacts when something lands on it (not to the count it opens with).
    val listBounce = remember { Bounce() }
    var listedBefore by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(state.staged.itemCount, state.loading) {
        if (state.loading) return@LaunchedEffect
        val before = listedBefore
        listedBefore = state.staged.itemCount
        if (before != null && state.staged.itemCount > before) listBounce.pop() else listBounce.reset()
    }

    /**
     * What the screen does when a direction's action runs on [item]. Advancing actions have already flown the card
     * out; the others leave it in place.
     */
    fun act(item: MediaItem, action: SwipeAction) {
        val block = blockOf(action, item, album)
        if (block == null) pulses.fire(action)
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
    val top = state.cards.firstOrNull()
    // Full screen (Settings > Swipe actions): the card alone, with a few small controls over it. The audio deck has
    // nothing to enlarge, and a finished deck shows the usual bars.
    val fullScreen = fullScreenSetting && top != null && !state.loading && state.deckId != DeckId.Audio
    if (fullScreen) HideSystemBars()
    // Videos start muted; pressing a volume key on one turns the sound on for it and the ones after it.
    if (top?.type == MediaType.VIDEO) VolumeKeyEffect { onSoundChange(true) }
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
    val scope = rememberCoroutineScope()
    val browse = state.browse?.let { position ->
        BrowseSwipes(
            previous = position.previous,
            hasNext = position.hasNext,
            onNext = onBrowseNext,
            onPrevious = onBrowsePrevious,
            onEnd = { first ->
                // Once, however often the last card is pushed.
                if (snackbar.currentSnackbarData == null) {
                    scope.launch { snackbar.showSnackbar(resources.getString(if (first) R.string.swipe_browse_first else R.string.swipe_browse_last)) }
                }
            },
        )
    }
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

    // The first-run tutorial: shown once, over the real top card, until finished or skipped.
    val tutorialSteps = remember(actions) { SwipeTutorial.steps(actions) }
    var tutorialIndex by rememberSaveable { mutableIntStateOf(0) }
    var tutorialClosed by rememberSaveable { mutableStateOf(false) }
    var lastStepTried by rememberSaveable { mutableStateOf(false) }
    fun closeTutorial() {
        tutorialClosed = true
        onTutorialClosed()
    }
    fun nextTutorialStep() {
        if (tutorialIndex >= tutorialSteps.lastIndex) closeTutorial() else tutorialIndex++
    }

    val menu = @Composable { anchor: @Composable (open: () -> Unit) -> Unit ->
        val video = top?.takeIf { it.type == MediaType.VIDEO }
        DeckMenu(
            onTrim = if (onTrim != null && video != null) ({ onTrim(video.id) }) else null,
            // Outside full screen the card has its own sound button.
            soundOn = soundOn.takeIf { fullScreen && video != null },
            onSoundChange = onSoundChange,
            onRestart = onRestartSession,
            onResetKeeps = { confirmResetKeeps = true },
            anchor = anchor,
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = if (fullScreen) WindowInsets(0) else AppInsets.content,
        topBar = {
            if (!fullScreen) Column {
                AppTopBar(
                    title = state.deckId?.let { deckTitle(it, state.label) } ?: stringResource(R.string.feature_swipe_title),
                    subtitle = if (state.deckId != null && !state.loading && !state.invalidDeck) progressLine(state) else null,
                    onBack = onBack,
                    actions = {
                        if (state.staged.itemCount > 0) ReviewAction(state, listBounce, onReview)
                        if (state.deckId != null) {
                            menu { open -> TopBarAction(R.drawable.ic_more_vert, stringResource(R.string.action_more), open) }
                        }
                    },
                )
                if (state.deckId != null && !state.invalidDeck) {
                    // A thin line right under the bar instead of a header above the card.
                    val progress by animateFloatAsState(state.progress, tween(400), label = "deck progress")
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(PROGRESS_HEIGHT),
                        strokeCap = StrokeCap.Butt,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }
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
        val window = LocalWindowInfo.current.containerSize
        val topState = remember(top?.id) {
            val side = returning?.takeIf { it.mediaId == top?.id && ValueAnimator.areAnimatorsEnabled() }?.direction
            SwipeCardState(start = side.offScreen(window.width.toFloat(), window.height.toFloat()))
        }
        LaunchedEffect(topState) {
            if (topState.returning) {
                onReturnShown()
                topState.returnToCentre()
            }
        }
        if (audioPlayer != null) {
            // A new top card stops the previous track; it starts by itself only with "Autoplay audio" on.
            LaunchedEffect(top?.id) {
                if (top != null && top.type == MediaType.AUDIO && autoplayAudio) audioPlayer.play(top.uri) else audioPlayer.stop()
            }
        }
        val tutorial = SwipeTutorial.visible(tutorialSeen, tutorialClosed, hasCard = top != null && !state.loading)
        // Part of the card under the overlay; the audio card keeps its own controls clear of it.
        var covered by remember { mutableStateOf(PaddingValues(0.dp)) }
        // The card takes everything between the bar and the bottom of the screen; the controls float over it.
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .then(if (fullScreen) Modifier.background(Color.Black) else Modifier)
                .padding(padding)
                .padding(if (fullScreen) 0.dp else Spacing.s),
        ) {
            val spec = buttons?.let { SwipeOverlayLayout.spec(it, actions, maxWidth.value, maxHeight.value) }
            when {
                state.loading -> LoadingState()
                top == null -> DeckFinished(
                    state,
                    onReview,
                    onRestartSession,
                    nextDeck,
                    onNextDeck,
                    recap,
                    anotherRound,
                    onAnotherRound,
                    celebrate,
                    onCelebrated,
                    // Leaves room for the Undo button under it.
                    Modifier.padding(bottom = if (state.canUndo) SwipeOverlayLayout.TOUCH_TARGET_DP.dp + Spacing.s else 0.dp),
                )
                else -> SwipeCardStack(
                    items = state.cards,
                    topState = topState,
                    playVideo = true,
                    actions = actions,
                    album = album,
                    onAct = ::act,
                    onChangeAlbum = { pickingAlbum = true },
                    onTapAudio = { item -> audioPlayer?.toggle(item.uri) },
                    fullScreen = fullScreen,
                    soundOn = soundOn,
                    browse = browse,
                    // Only in full screen: on the normal card a clumsy pinch must not undo anything.
                    onUndo = if (fullScreen && state.canUndo && !tutorial) undo else null,
                    modifier = Modifier.fillMaxSize(),
                    audioPlayer = audioPlayer,
                    contentPadding = if (tutorial || fullScreen) PaddingValues(0.dp) else covered,
                    onPracticeSwipe = if (tutorial) {
                        { direction ->
                            if (tutorialIndex >= tutorialSteps.lastIndex && SwipeTutorial.asksFor(tutorialSteps, tutorialIndex, direction)) {
                                lastStepTried = true
                            }
                            tutorialIndex = SwipeTutorial.afterSwipe(tutorialSteps, tutorialIndex, direction)
                        }
                    } else {
                        null
                    },
                )
            }
            if (tutorial) {
                SwipeTutorialOverlay(
                    steps = tutorialSteps,
                    index = tutorialIndex.coerceIn(0, tutorialSteps.lastIndex),
                    onNext = ::nextTutorialStep,
                    onSkip = ::closeTutorial,
                    modifier = if (fullScreen) Modifier.safeDrawingPadding() else Modifier,
                    album = album,
                    lastTried = lastStepTried,
                    browsing = browse != null,
                )
            } else if (spec != null && !state.loading && !fullScreen) {
                SwipeCardOverlay(
                    spec = spec,
                    top = top,
                    topState = topState,
                    canUndo = state.canUndo,
                    album = album,
                    onAct = ::act,
                    onUndo = {
                        pulses.fireUndo()
                        onUndo()
                    },
                    onChangeAlbum = { pickingAlbum = true },
                    onCovered = { covered = it },
                    soundOn = soundOn,
                    onSoundChange = onSoundChange,
                    pulses = pulses,
                )
            }
            if (fullScreen) {
                FullScreenControls(
                    state = state,
                    topState = topState,
                    isVideo = top.type == MediaType.VIDEO,
                    // The tutorial's panel takes the bottom, and its swipes decide nothing.
                    showBottom = !tutorial,
                    onBack = onBack,
                    onReview = onReview,
                    onUndo = undo,
                    listBounce = listBounce,
                    menu = menu,
                )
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

/** Hides the status and navigation bars while composed; a swipe from the screen edge shows them for a moment. */
@Composable
private fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** "120 left" ("12 of 340" while browsing), plus what is staged so far: the top bar's second line. */
@Composable
private fun progressLine(state: SwipeUiState): String {
    val format = NumberFormat.getIntegerInstance()
    val remaining = if (state.browse != null && state.browse.count > 0) {
        stringResource(R.string.swipe_browse_position, format.format(state.browse.index + 1), format.format(state.browse.count))
    } else {
        pluralStringResource(R.plurals.swipe_remaining, state.stats.remainingCount, format.format(state.stats.remainingCount))
    }
    if (state.staged.itemCount == 0) return remaining
    return stringResource(R.string.swipe_progress_with_staged, remaining, stagedText(state))
}

/** "3 items to delete, 12 MB". */
@Composable
private fun stagedText(state: SwipeUiState): String = pluralStringResource(
    R.plurals.swipe_staged_counter,
    state.staged.itemCount,
    NumberFormat.getIntegerInstance().format(state.staged.itemCount),
    formatSize(state.staged.totalBytes),
)

/**
 * The way to Review from the top bar while something is staged: the delete-list icon with the count on a badge. Both
 * swell for a moment with [bounce] when the count goes up.
 */
@Composable
private fun ReviewAction(state: SwipeUiState, bounce: Bounce, onReview: () -> Unit) {
    StagedBadge(state, bounce, Modifier.padding(end = Spacing.s)) {
        IconButton(onClick = onReview) {
            Icon(
                painterResource(R.drawable.ic_delete),
                contentDescription = stringResource(R.string.swipe_review_staged, stagedText(state)),
                modifier = Modifier.bounceScale(bounce),
            )
        }
    }
}

/**
 * [button] with the number of items on the delete list. The badge sits outside the button, which clips its content to a
 * circle: that cut the count off at large font sizes.
 */
@Composable
private fun StagedBadge(state: SwipeUiState, bounce: Bounce, modifier: Modifier = Modifier, button: @Composable () -> Unit) {
    BadgedBox(
        badge = {
            Badge(Modifier.bounceScale(bounce, strength = 1.5f)) {
                Text(NumberFormat.getIntegerInstance().format(state.staged.itemCount), maxLines = 1)
            }
        },
        modifier = modifier,
    ) { button() }
}

@Composable
private fun DeckFinished(
    state: SwipeUiState,
    onReview: () -> Unit,
    onRestartSession: () -> Unit,
    nextDeck: DeckEntry?,
    onNextDeck: (DeckId) -> Unit,
    recap: SessionRecap?,
    anotherRound: Int?,
    onAnotherRound: () -> Unit,
    celebrate: Boolean,
    onCelebrated: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val format = NumberFormat.getIntegerInstance()
    val empty = state.stats.itemCount == 0
    // Most useful first; the first one is the filled button.
    val actions: List<Pair<String, () -> Unit>> = buildList {
        if (state.staged.itemCount > 0) add(stringResource(R.string.review_cta, formatSize(state.staged.totalBytes)) to onReview)
        if (state.deckId == DeckId.Round) {
            if (anotherRound != null) {
                add(pluralStringResource(R.plurals.swipe_another_round, anotherRound, format.format(anotherRound)) to onAnotherRound)
            }
        } else if (nextDeck != null) {
            val left = pluralStringResource(R.plurals.swipe_remaining, nextDeck.undecidedCount, format.format(nextDeck.undecidedCount))
            add(stringResource(R.string.swipe_next_deck, deckTitle(nextDeck.id, nextDeck.label), left) to { onNextDeck(nextDeck.id) })
        }
        if (state.skippedCount > 0) {
            add(pluralStringResource(R.plurals.swipe_bring_back_skipped, state.skippedCount, format.format(state.skippedCount)) to onRestartSession)
        }
    }
    val summary = recap?.takeIf { it.sorted > 0 }
    Box(Modifier.fillMaxSize()) {
        EmptyState(
            title = stringResource(if (empty) R.string.swipe_empty_title else R.string.swipe_done_title),
            body = when {
                empty -> stringResource(R.string.swipe_empty_body)
                summary != null && summary.listed > 0 -> stringResource(R.string.swipe_recap_ready, formatSize(summary.listedBytes))
                else -> stringResource(R.string.swipe_done_body)
            },
            extra = summary?.let { { RecapFigures(it) } },
            icon = if (empty) R.drawable.ic_info else R.drawable.ic_check_circle,
            actionLabel = actions.getOrNull(0)?.first,
            onAction = actions.getOrNull(0)?.second,
            secondaryLabel = actions.getOrNull(1)?.first,
            onSecondary = actions.getOrNull(1)?.second,
            tertiaryLabel = actions.getOrNull(2)?.first,
            onTertiary = actions.getOrNull(2)?.second,
            modifier = modifier,
        )
        if (celebrate) Confetti(onFinished = onCelebrated, modifier = Modifier.matchParentSize())
    }
}

/** "12 sorted, 8 kept, 4 to delete" as figures that wrap when the text is large. */
@Composable
private fun RecapFigures(recap: SessionRecap) {
    val format = NumberFormat.getIntegerInstance()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.xl, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
        modifier = Modifier.fillMaxWidth(),
    ) {
        listOf(
            recap.sorted to R.string.swipe_recap_sorted,
            recap.kept to R.string.swipe_recap_kept,
            recap.listed to R.string.swipe_recap_listed,
        ).forEach { (count, label) ->
            Column(Modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(format.format(count), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Where a card that left this way starts from when undo brings it back; the centre for null. */
internal fun SwipeDirection?.offScreen(width: Float, height: Float): Offset = when (this) {
    SwipeDirection.LEFT -> Offset(-width, 0f)
    SwipeDirection.RIGHT -> Offset(width, 0f)
    SwipeDirection.UP -> Offset(0f, -height)
    SwipeDirection.DOWN -> Offset(0f, height)
    null -> Offset.Zero
}

/**
 * The few controls of full screen: back (leaves the deck), the delete list with its count, the menu and Undo, as small
 * dark circles clear of the camera, and a video's line. They fade while the picture is pinched.
 */
@Composable
private fun BoxScope.FullScreenControls(
    state: SwipeUiState,
    topState: SwipeCardState,
    isVideo: Boolean,
    showBottom: Boolean,
    onBack: () -> Unit,
    onReview: () -> Unit,
    onUndo: () -> Unit,
    listBounce: Bounce,
    menu: @Composable (anchor: @Composable (open: () -> Unit) -> Unit) -> Unit,
) {
    val fade = Modifier.graphicsLayer { alpha = topState.controlsAlpha }
    Row(
        Modifier.align(Alignment.TopCenter).then(fade).fillMaxWidth().safeDrawingPadding().padding(Spacing.m),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        FullScreenButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack)
        Spacer(Modifier.weight(1f))
        if (state.staged.itemCount > 0) {
            StagedBadge(state, listBounce) {
                FullScreenButton(
                    R.drawable.ic_delete,
                    stringResource(R.string.swipe_review_staged, stagedText(state)),
                    onReview,
                    iconModifier = Modifier.bounceScale(listBounce),
                )
            }
        }
        menu { open -> FullScreenButton(R.drawable.ic_more_vert, stringResource(R.string.action_more), open) }
    }
    if (showBottom) {
        Column(
            Modifier.align(Alignment.BottomCenter).then(fade).safeDrawingPadding().padding(horizontal = Spacing.xl, vertical = Spacing.l),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            if (state.canUndo) FullScreenButton(R.drawable.ic_undo, stringResource(R.string.swipe_action_undo), onUndo)
            if (isVideo) VideoLine(topState.video)
        }
    }
}

@Composable
private fun FullScreenButton(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, iconModifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = PhotoScrim.copy(alpha = 0.6f),
        contentColor = OnPhoto,
        modifier = modifier.size(48.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = label, modifier = iconModifier)
        }
    }
}

/** The deck's "more" menu under [anchor]. Trim and sound are only there for a video (null hides them). */
@Composable
private fun DeckMenu(
    onTrim: (() -> Unit)?,
    soundOn: Boolean?,
    onSoundChange: (Boolean) -> Unit,
    onRestart: () -> Unit,
    onResetKeeps: () -> Unit,
    anchor: @Composable (open: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        anchor { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val item = @Composable { label: Int, onClick: () -> Unit ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        onClick()
                    },
                )
            }
            if (soundOn != null) {
                item(if (soundOn) R.string.swipe_sound_mute else R.string.swipe_sound_unmute) { onSoundChange(!soundOn) }
            }
            if (onTrim != null) item(R.string.viewer_trim, onTrim)
            item(R.string.swipe_menu_restart, onRestart)
            item(R.string.swipe_menu_reset_keeps, onResetKeeps)
        }
    }
}

private val PROGRESS_HEIGHT = 3.dp
