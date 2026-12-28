package app.slidetodelete.feature.swipe

import kotlinx.coroutines.delay
import app.slidetodelete.ui.theme.PhotoScrim
import app.slidetodelete.ui.theme.OnPhoto
import app.slidetodelete.data.swipe.SwipeDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
        state = state,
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
) {
    var menuOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.browse_share_title)
    // Album picker: open for the first "Move to an album" (then [pendingMove] gets moved once an album is picked) or
    // from "Change".
    var pickingAlbum by rememberSaveable { mutableStateOf(false) }
    var pendingMove by remember { mutableStateOf<MediaItem?>(null) }
    // Counts decisions, to show Undo for a moment after each one in full screen; 0 hides it.
    var undoOffer by remember { mutableIntStateOf(0) }
    val haptics = LocalHapticFeedback.current
    val pulses = remember { ActionPulses() }
    val undo = {
        undoOffer = 0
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
            else -> {
                undoOffer++
                onDecide(item, action)
            }
        }
    }
    // One player for the audio deck's top card; photo and video decks never create it.
    val audioPlayer = if (state.deckId == DeckId.Audio) rememberAudioPlayerState() else null
    var confirmResetKeeps by rememberSaveable { mutableStateOf(false) }
    val top = state.cards.firstOrNull()
    // Full screen: only the card, no bars or buttons, with every swipe still working. Stays on from card to card until
    // a double tap or back, or the deck runs out.
    var fullScreenOn by rememberSaveable { mutableStateOf(false) }
    val fullScreen = fullScreenOn && top != null
    LaunchedEffect(top == null, state.loading) { if (top == null && !state.loading) fullScreenOn = false }
    BackHandler(enabled = fullScreen) { fullScreenOn = false }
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
                            Box {
                                TopBarAction(R.drawable.ic_more_vert, stringResource(R.string.action_more), { menuOpen = true })
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    if (onTrim != null && top?.type == MediaType.VIDEO) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.viewer_trim)) },
                                            onClick = {
                                                menuOpen = false
                                                onTrim(top.id)
                                            },
                                        )
                                    }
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
                    // Tapping an audio card plays or pauses it; other cards go full screen (not under the tutorial).
                    onOpen = { item ->
                        if (item.type == MediaType.AUDIO) {
                            audioPlayer?.toggle(item.uri)
                        } else if (!tutorial) {
                            fullScreenOn = true
                            val hint = if (item.type == MediaType.VIDEO) R.string.swipe_full_screen_hint_video else R.string.swipe_full_screen_hint
                            Toast.makeText(context, hint, Toast.LENGTH_SHORT).show()
                        }
                    },
                    fullScreen = fullScreen,
                    soundOn = soundOn,
                    onExitFullScreen = { fullScreenOn = false },
                    onUndo = if (fullScreen && state.canUndo) undo else null,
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
                    album = album,
                    lastTried = lastStepTried,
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
                Surface(
                    onClick = { fullScreenOn = false },
                    shape = CircleShape,
                    color = PhotoScrim.copy(alpha = 0.6f),
                    contentColor = OnPhoto,
                    modifier = Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(Spacing.m).size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                }
                val isVideo = top.type == MediaType.VIDEO
                if (isVideo) {
                    VideoLine(
                        topState.video,
                        Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(horizontal = Spacing.xl).padding(bottom = Spacing.xl),
                    )
                }
                FullScreenUndo(
                    offer = undoOffer,
                    enabled = state.canUndo,
                    onUndo = undo,
                    onTimeout = { undoOffer = 0 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .safeDrawingPadding()
                        .padding(Spacing.l)
                        // Above the line of a video.
                        .padding(bottom = if (isVideo) LINE_TOUCH_HEIGHT + Spacing.s else 0.dp),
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

/** "120 left", plus what is staged so far: the top bar's second line. */
@Composable
private fun progressLine(state: SwipeUiState): String {
    val format = NumberFormat.getIntegerInstance()
    val remaining = pluralStringResource(R.plurals.swipe_remaining, state.stats.remainingCount, format.format(state.stats.remainingCount))
    if (state.staged.itemCount == 0) return remaining
    val staged = pluralStringResource(
        R.plurals.swipe_staged_counter,
        state.staged.itemCount,
        format.format(state.staged.itemCount),
        formatSize(state.staged.totalBytes),
    )
    return stringResource(R.string.swipe_progress_with_staged, remaining, staged)
}

/**
 * The way to Review from the top bar while something is staged: the delete-list icon with the count on a badge. Both
 * swell for a moment with [bounce] when the count goes up.
 */
@Composable
private fun ReviewAction(state: SwipeUiState, bounce: Bounce, onReview: () -> Unit) {
    val format = NumberFormat.getIntegerInstance()
    val staged = pluralStringResource(
        R.plurals.swipe_staged_counter,
        state.staged.itemCount,
        format.format(state.staged.itemCount),
        formatSize(state.staged.totalBytes),
    )
    // The badge sits outside the button: an IconButton clips its content to a circle, which cut the count off at
    // large font sizes.
    BadgedBox(
        badge = { Badge(Modifier.bounceScale(bounce, strength = 1.5f)) { Text(format.format(state.staged.itemCount), maxLines = 1) } },
        modifier = Modifier.padding(end = Spacing.s),
    ) {
        IconButton(onClick = onReview) {
            Icon(
                painterResource(R.drawable.ic_delete),
                contentDescription = stringResource(R.string.swipe_review_staged, staged),
                modifier = Modifier.bounceScale(bounce),
            )
        }
    }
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

/** "Undo" over the full-screen card for a moment after each decision ([offer] counts them; 0 hides it). */
@Composable
private fun FullScreenUndo(offer: Int, enabled: Boolean, onUndo: () -> Unit, onTimeout: () -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(offer) {
        if (offer > 0) {
            delay(UNDO_OFFER_MILLIS)
            onTimeout()
        }
    }
    AnimatedVisibility(offer > 0 && enabled, modifier, enter = fadeIn(), exit = fadeOut()) {
        Surface(onClick = onUndo, shape = MaterialTheme.shapes.medium, color = PhotoScrim.copy(alpha = 0.6f), contentColor = OnPhoto) {
            Row(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_undo), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(Spacing.s))
                Text(stringResource(R.string.swipe_action_undo), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private const val UNDO_OFFER_MILLIS = 3_000L
private val PROGRESS_HEIGHT = 3.dp
