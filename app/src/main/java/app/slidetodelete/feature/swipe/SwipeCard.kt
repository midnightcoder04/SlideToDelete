package app.slidetodelete.feature.swipe

import app.slidetodelete.ui.theme.OnPhoto
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.slidetodelete.R
import androidx.compose.material3.FilledIconButton
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.feature.audio.audioTitle
import app.slidetodelete.feature.audio.audioKindIcon
import app.slidetodelete.feature.audio.AudioSeekBar
import app.slidetodelete.feature.audio.AudioPlayerState
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.move.AlbumTarget
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.ui.theme.AudioCardGradient
import app.slidetodelete.ui.theme.PHOTO_BACKDROP_DIM_ALPHA
import app.slidetodelete.ui.theme.PhotoScrim
import app.slidetodelete.ui.theme.SwipeBlockedColor
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.transformations
import app.slidetodelete.ui.components.Bounce
import app.slidetodelete.ui.components.SoftBlur
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Position of the top card. One instance per card (keyed by item id), so a new card starts centred, or at [start] when
 * undo brings it back from the side it left by (then call [returnToCentre]).
 */
@Stable
class SwipeCardState(start: Offset = Offset.Zero) {
    val offsetX = Animatable(start.x)
    val offsetY = Animatable(start.y)

    /** On its way back in after an undo. */
    var returning by mutableStateOf(start != Offset.Zero)
        private set

    /** The video is held down and plays at double speed. */
    var fastForward by mutableStateOf(false)

    /** Card size in px, set by the stack once laid out. */
    var width by mutableFloatStateOf(0f)
    var height by mutableFloatStateOf(0f)

    /** Directions that have an action; others show no indicator and never commit. Set by the stack. */
    var active by mutableStateOf(SwipeThreshold.ALL)

    /** Set once the card has been committed so a second gesture or button press cannot decide it again. */
    var committed by mutableStateOf(false)
        private set

    /** Pinch zoom in full screen: held only while two fingers are down, so one finger always swipes. */
    var zoom by mutableFloatStateOf(1f)
        private set
    var zoomPan by mutableStateOf(Offset.Zero)
        private set

    /** Zooms by [change] around [focus] (relative to the card's centre), keeping the card's edges off the screen. */
    fun zoomBy(change: Float, focus: Offset, pan: Offset) {
        val next = (zoom * change).coerceIn(1f, MAX_ZOOM)
        val moved = focus - (focus - zoomPan) * (next / zoom) + pan
        val maxX = width * (next - 1f) / 2f
        val maxY = height * (next - 1f) / 2f
        zoom = next
        zoomPan = Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY))
    }

    suspend fun resetZoom() {
        val fromZoom = zoom
        val fromPan = zoomPan
        animate(1f, 0f, animationSpec = tween(ZOOM_RESET_MILLIS)) { left, _ ->
            zoom = 1f + (fromZoom - 1f) * left
            zoomPan = fromPan * left
        }
    }

    /** Pops the stamp when a drag reaches the distance that commits it. */
    val armed = Bounce()

    /** Exactly in the middle, so it covers the cards behind it. */
    val atRest: Boolean get() = offsetX.value == 0f && offsetY.value == 0f

    val indicator: SwipeIndicator
        get() = SwipeThreshold.indicator(offsetX.value, offsetY.value, width, height, active)

    suspend fun dragBy(dx: Float, dy: Float) {
        offsetX.snapTo(offsetX.value + dx)
        offsetY.snapTo(offsetY.value + dy)
    }

    suspend fun springBack() = coroutineScope {
        launch { offsetX.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
        launch { offsetY.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
    }

    /** Slides in from the start position after an undo; a drag that grabs the card on its way takes over. */
    suspend fun returnToCentre() {
        try {
            coroutineScope {
                launch { offsetX.animateTo(0f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) }
                launch { offsetY.animateTo(0f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) }
            }
        } finally {
            returning = false
        }
    }

    /** Marks the card committed and animates it off screen. Returns false if it was already committed. */
    suspend fun flyOut(direction: SwipeDirection): Boolean {
        if (committed) return false
        committed = true
        val (tx, ty) = when (direction) {
            SwipeDirection.LEFT -> -width * FLY_DISTANCE to offsetY.value
            SwipeDirection.RIGHT -> width * FLY_DISTANCE to offsetY.value
            SwipeDirection.UP -> offsetX.value to -height * FLY_DISTANCE
            SwipeDirection.DOWN -> offsetX.value to height * FLY_DISTANCE
        }
        coroutineScope {
            launch { offsetX.animateTo(tx, tween(FLY_MILLIS)) }
            launch { offsetY.animateTo(ty, tween(FLY_MILLIS)) }
        }
        return true
    }

    private companion object {
        const val FLY_DISTANCE = 1.5f
        const val FLY_MILLIS = 220
        const val MAX_ZOOM = 6f
        const val ZOOM_RESET_MILLIS = 180
    }
}

/**
 * The card stack: up to three cards drawn back to front. The cards behind the top one are composed (and so
 * their images loaded) ahead of time, which is what makes the next swipe instant. Only the top card reacts to
 * gestures and only it plays video.
 *
 * What each direction does comes from [actions]. On release (or an accessibility action) [onAct] is called with the
 * item and action; when [advancesCard] says the action sends the card away it flies out first, otherwise it springs
 * back and stays (share, a blocked direction, or the album picker for the first "Move to an album").
 *
 * While [onPracticeSwipe] is set (the first-run tutorial), every swipe and accessibility action springs back and goes
 * there instead: nothing is decided. [contentPadding] is the part of the card covered by the overlay (info line and
 * buttons); only the audio card, whose own controls sit at the bottom, keeps clear of it. Photos and videos fill the
 * whole card.
 *
 * In [fullScreen] the cards are edge to edge on plain black. Swipes work the same, a double tap
 * (instead of a tap) calls [onExitFullScreen], a pinch zooms until the fingers lift and a two-finger tap calls [onUndo]
 * (null when there is nothing to undo). Videos are silent unless [soundOn], and play at double speed while held down.
 */
@Composable
fun SwipeCardStack(
    items: List<MediaItem>,
    topState: SwipeCardState,
    playVideo: Boolean,
    actions: SwipeActionMap,
    album: AlbumTarget?,
    onAct: (MediaItem, SwipeAction) -> Unit,
    onOpen: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    audioPlayer: AudioPlayerState? = null,
    onChangeAlbum: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onPracticeSwipe: ((SwipeDirection) -> Unit)? = null,
    fullScreen: Boolean = false,
    onExitFullScreen: () -> Unit = {},
    soundOn: Boolean = false,
    onUndo: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val minFling = with(LocalDensity.current) { MIN_FLING_DP.dp.toPx() }
    val top = items.firstOrNull()
    val latestTop = rememberUpdatedState(top)
    val latestOnAct = rememberUpdatedState(onAct)
    val latestActions = rememberUpdatedState(actions)
    val latestAlbum = rememberUpdatedState(album)
    val latestOnOpen = rememberUpdatedState(onOpen)
    val latestOnExit = rememberUpdatedState(onExitFullScreen)
    val latestPractice = rememberUpdatedState(onPracticeSwipe)
    val latestUndo = rememberUpdatedState(onUndo)
    topState.active = actions.assigned.mapTo(HashSet()) { it.first }

    // Haptic tick when a drag crosses the commit distance.
    LaunchedEffect(topState) {
        snapshotFlow { !topState.returning && topState.indicator.progress >= 1f }
            .distinctUntilChanged()
            .collectLatest { armed ->
                if (armed) {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    topState.armed.pop(STAMP_POP)
                } else {
                    topState.armed.reset()
                }
            }
    }

    /** Runs [direction]'s action on the top card: fly out and decide, or spring back and let the screen handle it. */
    suspend fun act(direction: SwipeDirection) {
        // The tutorial is running: a practice swipe springs back and records nothing.
        latestPractice.value?.let { practice ->
            topState.springBack()
            practice(direction)
            return
        }
        val item = latestTop.value
        val action = latestActions.value.actionFor(direction)
        if (item == null || action == null) {
            topState.springBack()
            return
        }
        if (advancesCard(action, item, latestAlbum.value)) {
            if (topState.flyOut(direction)) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                latestOnAct.value(item, action)
            }
        } else {
            topState.springBack()
            latestOnAct.value(item, action)
        }
    }

    // TalkBack and Switch Access users decide with actions instead of drag gestures. Directions that cannot be used
    // for this card are left out.
    val accessibilityActions: List<Pair<String, () -> Boolean>> = buildList {
        if (top != null) {
            actions.assigned.forEach { (direction, action) ->
                if (blockOf(action, top, album) == null) {
                    add(actionName(action, album) to { scope.launch { act(direction) }; true })
                }
            }
            if (onChangeAlbum != null && actions.directionOf(SwipeAction.MOVE_TO_ALBUM) != null) {
                add(stringResource(R.string.swipe_action_change_album) to { onChangeAlbum(); true })
            }
            if (fullScreen) {
                add(stringResource(R.string.swipe_action_exit_full_screen) to { onExitFullScreen(); true })
                if (onUndo != null) add(stringResource(R.string.swipe_action_undo) to { onUndo(); true })
            } else {
                add(stringResource(R.string.swipe_action_open) to { latestTop.value?.let(onOpen); true })
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .semantics {
                if (top != null) customActions = accessibilityActions.map { (label, run) -> CustomAccessibilityAction(label) { run() } }
            }
            .pointerInput(topState, fullScreen) {
                if (!fullScreen) return@pointerInput
                var reset: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var pinching = false
                    // For telling a two-finger tap from a pinch or a swipe.
                    val starts = hashMapOf(down.id to down.position)
                    var moved = 0f
                    var upMillis = down.uptimeMillis
                    do {
                        // Initial pass: a pinch is consumed before the swipe and tap detectors see it, which cancels them.
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach {
                            moved = maxOf(moved, (it.position - starts.getOrPut(it.id) { it.position }).getDistance())
                            upMillis = maxOf(upMillis, it.uptimeMillis)
                        }
                        if (!pinching && !topState.committed && event.changes.count { it.pressed } > 1) {
                            pinching = true
                            reset?.cancel()
                        }
                        if (pinching) {
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (centroid != Offset.Unspecified && event.changes.count { it.pressed } > 1) {
                                val centre = Offset(size.width / 2f, size.height / 2f)
                                topState.zoomBy(event.calculateZoom(), centroid - centre, event.calculatePan())
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (pinching) {
                        reset = scope.launch { topState.resetZoom() }
                        if (TwoFingerTap.isTap(starts.size, upMillis - down.uptimeMillis, moved, viewConfiguration.touchSlop)) {
                            latestUndo.value?.invoke()
                        }
                    }
                }
            }
            // Holding a video plays it fast until the finger lifts or starts a swipe. Watches only, so swipes still work,
            // except that the release after a hold is consumed: it must not count as a tap.
            .pointerInput(topState) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (latestTop.value?.type != MediaType.VIDEO || latestPractice.value != null) return@awaitEachGesture

                    /** Waits for the finger to lift (true) or to move or be joined by another one (false). */
                    suspend fun AwaitPointerEventScope.awaitLift(): Boolean {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: return false
                            if (event.changes.size > 1) return false
                            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return false
                            if (!change.pressed) {
                                if (topState.fastForward) change.consume()
                                return true
                            }
                        }
                    }
                    val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitLift() }
                    if (ended == null && !topState.committed) {
                        topState.fastForward = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        try {
                            awaitLift()
                        } finally {
                            topState.fastForward = false
                        }
                    }
                }
            }
            // Gestures are read on this fixed box, not the moving card, so positions and velocity stay in
            // one coordinate space.
            .pointerInput(topState) {
                val tracker = VelocityTracker()
                detectDragGestures(
                    onDragStart = { tracker.resetTracking() },
                    onDragEnd = {
                        val velocity = tracker.calculateVelocity()
                        val direction = SwipeThreshold.decide(
                            dx = topState.offsetX.value,
                            dy = topState.offsetY.value,
                            velocityX = velocity.x,
                            velocityY = velocity.y,
                            width = topState.width,
                            height = topState.height,
                            minFlingVelocity = minFling,
                            active = topState.active,
                        )
                        scope.launch { if (direction != null) act(direction) else topState.springBack() }
                    },
                    onDragCancel = { scope.launch { topState.springBack() } },
                ) { change, amount ->
                    if (topState.committed || latestTop.value == null) return@detectDragGestures
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    scope.launch { topState.dragBy(amount.x, amount.y) }
                }
            }
            // Keyed on the mode, so outside full screen a tap opens at once instead of waiting for a second one.
            .pointerInput(fullScreen) {
                if (fullScreen) {
                    detectTapGestures(onDoubleTap = { latestOnExit.value() })
                } else {
                    detectTapGestures(onTap = { latestTop.value?.let(latestOnOpen.value) })
                }
            },
    ) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        topState.width = w
        topState.height = h

        val visible = items.take(STACK_DEPTH)
        // Draw back to front so the top card is last (on top).
        for (index in visible.indices.reversed()) {
            val item = visible[index]
            key(item.id) {
                if (index == 0) {
                    TopCard(item, topState, playVideo, audioPlayer, actions, album, contentPadding, fullScreen, soundOn)
                } else {
                    MediaCard(
                        item = item,
                        isTop = false,
                        playVideo = false,
                        contentPadding = contentPadding,
                        fullScreen = fullScreen,
                        modifier = Modifier.graphicsLayer {
                            // Read here, not in composition, so a drag only redraws.
                            val next = index == 1
                            // Hidden cards are loaded but not drawn: nothing shows behind a resting top card, and the
                            // third one is always covered by the second.
                            alpha = if (next && !topState.atRest) 1f else 0f
                            val depth = index - if (next) topState.indicator.progress else 0f
                            val s = 1f - BEHIND_SCALE_STEP * depth
                            scaleX = s
                            scaleY = s
                            // No downward offset: the card fills the screen, so a shifted card behind would only
                            // show as a stray strip under the top card (visible in landscape).
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TopCard(
    item: MediaItem,
    state: SwipeCardState,
    playVideo: Boolean,
    audioPlayer: AudioPlayerState?,
    actions: SwipeActionMap,
    album: AlbumTarget?,
    contentPadding: PaddingValues,
    fullScreen: Boolean,
    soundOn: Boolean,
) {
    Box(
        Modifier.graphicsLayer {
            translationX = state.offsetX.value + state.zoomPan.x
            translationY = state.offsetY.value + state.zoomPan.y
            scaleX = state.zoom
            scaleY = state.zoom
            rotationZ = if (state.width > 0f) state.offsetX.value / state.width * MAX_ROTATION_DEGREES else 0f
        },
    ) {
        MediaCard(item = item, isTop = true, playVideo = playVideo, audioPlayer = audioPlayer, contentPadding = contentPadding, fullScreen = fullScreen, soundOn = soundOn, videoSpeed = if (state.fastForward) FAST_SPEED else 1f)
        if (state.fastForward) {
            Text(
                stringResource(R.string.swipe_video_fast),
                color = OnPhoto,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 48.dp)
                    .background(PhotoScrim.copy(alpha = 0.6f), CircleShape)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        // Recomposes only when the direction changes; how far the drag is only matters for drawing.
        val direction by remember(state) { derivedStateOf { state.indicator.takeIf { it.progress > 0f }?.direction } }
        SwipeFeedback(direction, item, state, actions, album, fullScreen)
    }
}

/** The colour wash and stamp of the action a drag towards [direction] would run. */
@Composable
private fun BoxScope.SwipeFeedback(
    direction: SwipeDirection?,
    item: MediaItem,
    state: SwipeCardState,
    actions: SwipeActionMap,
    album: AlbumTarget?,
    fullScreen: Boolean,
) {
    val action = direction?.let(actions::actionFor)
    if (direction != null && action != null) {
        val block = blockOf(action, item, album)
        val color = if (block != null) SwipeBlockedColor else action.color
        // A wash of the action colour over the photo, stronger as the drag nears the commit distance.
        Box(
            Modifier
                .matchParentSize()
                .clip(if (fullScreen) RectangleShape else MaterialTheme.shapes.extraLarge)
                .drawBehind { drawRect(color.copy(alpha = TINT_ALPHA * state.indicator.progress)) },
        )
        ActionStamp(
            action = action,
            direction = direction,
            color = color,
            label = when {
                block != null -> stringResource(block.shortLabel)
                action == SwipeAction.MOVE_TO_ALBUM && album != null -> album.name
                else -> stringResource(action.stampLabel)
            },
            modifier = Modifier
                .align(
                    when (direction) {
                        SwipeDirection.LEFT -> Alignment.TopEnd
                        SwipeDirection.RIGHT -> Alignment.TopStart
                        SwipeDirection.UP -> Alignment.Center
                        SwipeDirection.DOWN -> Alignment.Center
                    },
                )
                .padding(28.dp)
                .graphicsLayer {
                    val progress = state.indicator.progress
                    alpha = progress
                    val s = (STAMP_MIN_SCALE + (1f - STAMP_MIN_SCALE) * progress) * state.armed.scale
                    scaleX = s
                    scaleY = s
                },
        )
    }
}

/** Solid label of the action the drag would run: icon plus word (or why not), tilted like a stamp. */
@Composable
private fun ActionStamp(action: SwipeAction, direction: SwipeDirection, color: Color, label: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .graphicsLayer {
                rotationZ = when (direction) {
                    SwipeDirection.RIGHT -> -10f
                    SwipeDirection.LEFT -> 10f
                    else -> 0f
                }
            }
            .shadow(8.dp, CircleShape)
            .background(color, CircleShape)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(action.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Black,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * One card: the photo (or the playing video for the top card), whole and never cropped. Around a picture that does not
 * fill the card, a blurred, darkened enlargement of it fills the rest. Audio gets its own card (artwork or a large icon, title and artist, and play controls on the top card
 * when [audioPlayer] is given), kept clear of [contentPadding]. In [fullScreen] the photo or video is alone on black,
 * with square corners. A video is silent unless [soundOn].
 */
@Composable
fun MediaCard(
    item: MediaItem,
    isTop: Boolean,
    playVideo: Boolean,
    modifier: Modifier = Modifier,
    audioPlayer: AudioPlayerState? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    fullScreen: Boolean = false,
    soundOn: Boolean = false,
    videoSpeed: Float = 1f,
) {
    if (item.type == MediaType.AUDIO) {
        AudioCard(item, if (isTop) audioPlayer else null, contentPadding, modifier)
        return
    }
    Box(
        modifier
            .fillMaxSize()
            .clip(if (fullScreen) RectangleShape else MaterialTheme.shapes.extraLarge)
            .background(if (fullScreen) Color.Black else PhotoScrim),
    ) {
        if (!fullScreen) BlurredBackdrop(item.uri)
        if (item.type == MediaType.VIDEO && isTop) {
            LoopingVideo(item.uri, muted = !soundOn, playing = playVideo, modifier = Modifier.fillMaxSize(), speed = videoSpeed)
        } else {
            AsyncImage(
                model = item.uri,
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * The picture enlarged to fill the card, blurred and darkened, behind the fitted picture. Loaded from MediaStore's
 * small thumbnail: it is blurred anyway, and a thumbnail costs a few milliseconds where a second full decode would not. The blur and the darkening are part of the loaded picture (see [SoftBlur]).
 */
@Composable
private fun BlurredBackdrop(uri: String) {
    val context = LocalPlatformContext.current
    val request = remember(uri) { ImageRequest.Builder(context).data(MediaThumbnail(uri)).size(BACKDROP_PX).transformations(BackdropBlur).build() }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * An audio file as a card: artwork (MediaStore's album-art thumbnail) over a large kind icon, title and artist, and
 * on the top card a play/pause button with a seek bar. Nothing plays until the user taps play (or the card), unless
 * "Autoplay audio" is on in Settings.
 */
@Composable
private fun AudioCard(item: MediaItem, player: AudioPlayerState?, contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val playing = player != null && player.currentUri == item.uri && player.isPlaying
    val loaded = player != null && player.currentUri == item.uri
    Column(
        modifier
            .fillMaxSize()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.verticalGradient(AudioCardGradient))
            .padding(contentPadding),
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth * 0.7f, maxHeight)
            Box(
                Modifier.size(side).clip(MaterialTheme.shapes.large).background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(audioKindIcon(item.audioKind)),
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(side * 0.4f),
                )
                AsyncImage(
                    model = MediaThumbnail(item.uri),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                item.audioTitle(),
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            item.artist?.let {
                Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (player != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledIconButton(
                        onClick = { player.toggle(item.uri) },
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                            contentDescription = stringResource(if (playing) R.string.audio_pause else R.string.audio_play, item.audioTitle()),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    if (loaded) {
                        AudioSeekBar(player, item.durationMillis, Modifier.weight(1f), contentColor = Color.White)
                    } else {
                        Text(
                            stringResource(R.string.audio_tap_to_play),
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

private const val FAST_SPEED = 2f
private const val STACK_DEPTH = 3
private const val BEHIND_SCALE_STEP = 0.05f
private const val MAX_ROTATION_DEGREES = 15f
private const val MIN_FLING_DP = 600
private const val TINT_ALPHA = 0.28f
private const val STAMP_MIN_SCALE = 0.7f
private const val STAMP_POP = 1.16f
private const val BACKDROP_PX = 96
private val BackdropBlur = SoftBlur(dim = PHOTO_BACKDROP_DIM_ALPHA)
