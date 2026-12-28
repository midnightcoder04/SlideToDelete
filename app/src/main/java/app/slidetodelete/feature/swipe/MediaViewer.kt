package app.slidetodelete.feature.swipe

import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import app.slidetodelete.ui.theme.SwipeKeepColor
import app.slidetodelete.ui.theme.SwipeDeleteColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.composed
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.animation.core.AnimationVector1D
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import app.slidetodelete.ui.components.SelectionMark
import app.slidetodelete.ui.components.SelectionTone
import app.slidetodelete.ui.components.TileBounds
import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import app.slidetodelete.R
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.feature.audio.rememberAudioPlayerState
import app.slidetodelete.feature.audio.audioTitle
import app.slidetodelete.feature.audio.audioKindIcon
import app.slidetodelete.feature.audio.AudioSeekBar
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.util.DurationFormat
import coil3.compose.AsyncImage
import java.text.DateFormat
import kotlin.coroutines.cancellation.CancellationException
import java.util.Date
import androidx.media3.common.MediaItem as PlayerMediaItem

/**
 * Plays [uri] on a loop with its own ExoPlayer, which is released when this leaves composition and paused
 * while the app is in the background. Only compose one of these at a time (the top card, or the full-screen
 * viewer). A TextureView surface is used because the card is rotated and translated while dragging.
 * The video thumbnail stays visible until the first frame renders. [control] reports and changes where the video is.
 */
@OptIn(UnstableApi::class)
@Composable
fun LoopingVideo(uri: String, muted: Boolean, modifier: Modifier = Modifier, playing: Boolean = true, control: VideoControl? = null) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            keepScreenSmooth()
            setMediaItem(PlayerMediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    // Applied separately so sound can go on or off without restarting the video.
    DisposableEffect(player, muted) {
        player.volume = if (muted) 0f else 1f
        // Only take audio focus when sound is on, so muted cards never interrupt music.
        player.setAudioAttributes(AudioAttributes.DEFAULT, !muted)
        onDispose {}
    }
    DisposableEffect(player) { onDispose { player.release() } }
    if (control != null) VideoControlEffect(control, player)
    val plays = playing && control?.holdsPlayer != true
    LifecycleStartEffect(player, plays) {
        player.playWhenReady = plays
        onStopOrDispose { player.playWhenReady = false }
    }
    ContentFrame(
        player = player,
        modifier = modifier,
        surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
        contentScale = ContentScale.Fit,
        shutter = {
            AsyncImage(model = uri, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        },
    )
}

/**
 * By default the player asks the phone to match the video's frame rate. The video is drawn inside the app's own window, so
 * a 25 or 30 fps video could slow the whole screen, gestures and buttons included, to that rate.
 */
@OptIn(UnstableApi::class)
internal fun ExoPlayer.keepScreenSmooth() {
    videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
}

/** What was decided about an item so far, as the viewer's Delete and Keep buttons show it. */
data class ViewerMark(val onDeleteList: Boolean = false, val kept: Boolean = false, val isProtected: Boolean = false)

/** The viewer's Delete and Keep buttons. Both callbacks also take the decision back when it was already made. */
class ViewerDecisions(
    val markOf: (MediaItem) -> ViewerMark,
    /** Put the item on the delete list (nothing is deleted before Review), or take it off again. */
    val onDelete: (MediaItem) -> Unit,
    val onKeep: (MediaItem) -> Unit,
)

/** The viewer's select button, for lists where photos are picked for an action. */
class ViewerSelection(
    val isSelected: (MediaItem) -> Boolean,
    /** False hides the button, for items that have to stay as they are. */
    val canSelect: (MediaItem) -> Boolean = { true },
    val onToggle: (MediaItem) -> Unit,
    val selectedLabel: Int = R.string.viewer_marked_delete,
    val unselectedLabel: Int = R.string.viewer_mark_delete,
    val tone: SelectionTone = SelectionTone.DESTRUCTIVE,
)

/**
 * Full-screen view of [items], opened on [startId]: swipe sideways for the previous or next one, drag down to close.
 * Photos zoom with a pinch or a double tap; while zoomed, one finger moves the photo instead. Videos play with sound, have a
 * line at the bottom to move around in them, and play fast while held (backward on the left half).
 * An info button toggles a panel with the file's name, size, date, resolution and folder; with [onTrim] videos get a trim
 * button, with [decisions] there are Delete and Keep buttons, which move on to the next item. [onShown] is told which
 * item is showing, so a paged list can load more around it. With [selection] there is a button to select the item. With
 * [bounds] a photo grows out of its tile in the grid and shrinks back into it when the viewer closes.
 *
 * The predictive back gesture shrinks and rounds the viewer as the user drags, then closes it; cancelling the
 * gesture springs it back. The handler is registered on the dialog's own back dispatcher (a Compose Dialog is a
 * ComponentDialog), after the dialog's default back callback, so it takes precedence.
 */
@Composable
fun FullScreenViewer(
    items: List<MediaItem>,
    startId: Long,
    onDismiss: () -> Unit,
    onTrim: ((MediaItem) -> Unit)? = null,
    decisions: ViewerDecisions? = null,
    onShown: (MediaItem) -> Unit = {},
    selection: ViewerSelection? = null,
    bounds: TileBounds? = null,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    if (items.isEmpty()) {
        // The last one left the list, e.g. a filter hides what was just decided.
        LaunchedEffect(Unit) { dismiss() }
        return
    }
    var detailsOpen by rememberSaveable { mutableStateOf(true) }
    val latestItems by rememberUpdatedState(items)
    val shown by rememberUpdatedState(onShown)
    val pager = rememberPagerState(initialPage = items.indexOfFirst { it.id == startId }.coerceAtLeast(0)) { latestItems.size }
    val item = items[pager.currentPage.coerceIn(items.indices)]
    LaunchedEffect(item.id) { shown(item) }
    // Of the page that has settled, the only one with a player.
    val video = remember(items.getOrNull(pager.settledPage)?.id) { VideoControl() }
    // Not again after the screen is turned or the app comes back.
    var opened by rememberSaveable { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val scope = rememberCoroutineScope()
        val backProgress = remember { Animatable(0f) }
        val pull = remember { Animatable(0f) }
        val flight = rememberPhotoFlight(bounds, item.uri, startOpen = opened)
        if (bounds != null) PlainDialogWindow()
        LaunchedEffect(Unit) {
            flight.open(item.id)
            opened = true
        }
        val close: () -> Unit = {
            if (!flight.closing) {
                scope.launch {
                    // From wherever a pull or the back gesture has left the photo.
                    flight.close(item.id) { full ->
                        val center = flight.root?.size?.let { Offset(it.width / 2f, it.height / 2f) } ?: full.center
                        val s = viewerScale(backProgress.value, pull.value, center.y * 2)
                        Rect(center + (full.topLeft - center) * s, full.size * s).translate(0f, pull.value)
                    }
                    dismiss()
                }
            }
        }
        PredictiveBackHandler { events ->
            try {
                events.collect { backProgress.snapTo(it.progress) }
                close()
            } catch (e: CancellationException) {
                backProgress.animateTo(0f)
                throw e
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = viewerProgress(backProgress.value, pull.value, size.height)
                    val s = viewerScale(backProgress.value, pull.value, size.height)
                    scaleX = s
                    scaleY = s
                    translationY = pull.value
                    alpha = (1f - BACK_FADE * p) * flight.backdropAlpha
                    shape = RoundedCornerShape(BACK_CORNER * p)
                    clip = p > 0f
                }
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = pager,
                key = { latestItems.getOrNull(it)?.id ?: it },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (flight.flying) 0f else 1f }
                    .pullDownToClose(pull, onClose = close),
            ) { page ->
                val pageItem = items.getOrNull(page) ?: return@HorizontalPager
                val current = page == pager.settledPage
                when (pageItem.type) {
                    MediaType.IMAGE -> ZoomableImage(pageItem.uri, active = current, modifier = Modifier.fillMaxSize())
                    // Only the page that is showing has a player.
                    MediaType.VIDEO -> if (current) {
                        Box(Modifier.fillMaxSize().holdToSkim(video)) {
                            LoopingVideo(pageItem.uri, muted = false, modifier = Modifier.fillMaxSize(), control = video)
                            SkimLabel(video, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 72.dp))
                        }
                    } else {
                        AsyncImage(model = pageItem.uri, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    }
                    MediaType.AUDIO -> AudioViewer(pageItem, Modifier.fillMaxSize().safeDrawingPadding())
                }
            }
            Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp)) {
                if (onTrim != null && item.type == MediaType.VIDEO) {
                    FilledTonalIconButton(onClick = { onTrim(item) }) {
                        Icon(painterResource(R.drawable.ic_content_cut), contentDescription = stringResource(R.string.viewer_trim))
                    }
                    Spacer(Modifier.width(8.dp))
                }
                FilledTonalIconButton(onClick = { detailsOpen = !detailsOpen }) {
                    Icon(painterResource(R.drawable.ic_info), contentDescription = stringResource(R.string.viewer_details))
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalIconButton(onClick = close) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close))
                }
            }
            val selectable = selection?.canSelect?.invoke(item) == true
            val playsVideo = item.type == MediaType.VIDEO && pager.settledPage == pager.currentPage
            if (detailsOpen || decisions != null || selectable || playsVideo) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.7f))
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (playsVideo) VideoLine(video)
                    if (detailsOpen) MediaDetails(item)
                    if (decisions != null) {
                        DecisionButtons(
                            mark = decisions.markOf(item),
                            enabled = !pager.isScrollInProgress,
                            onDelete = { made -> decide(scope, pager, made) { decisions.onDelete(item) } },
                            onKeep = { made -> decide(scope, pager, made) { decisions.onKeep(item) } },
                        )
                    }
                    if (selection != null && selectable) SelectButton(selection, item)
                }
            }
        }
        // Over everything, and outside the layer a pull moves.
        Box(Modifier.fillMaxSize().photoFlight(flight))
    }
}

/** How far a pull or the back gesture has taken the viewer towards closing, 0 to 1. */
private fun viewerProgress(back: Float, pull: Float, height: Float): Float =
    maxOf(back, if (height > 0f) (pull / (height * PULL_FULL_FRACTION)).coerceIn(0f, 1f) else 0f)

private fun viewerScale(back: Float, pull: Float, height: Float): Float = 1f - BACK_SCALE * viewerProgress(back, pull, height)

/** The viewer brings its own way in and out, so the window's animation and the dimming behind it would only show twice. */
@Composable
internal fun PlainDialogWindow() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        window.setWindowAnimations(0)
        window.setDimAmount(0f)
    }
}

@Composable
private fun SelectButton(selection: ViewerSelection, item: MediaItem) {
    val selected = selection.isSelected(item)
    val haptics = LocalHapticFeedback.current
    val accent = if (selection.tone == SelectionTone.DESTRUCTIVE) SwipeDeleteColor else MaterialTheme.colorScheme.primary
    Button(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            selection.onToggle(item)
        },
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected && selection.tone == SelectionTone.DESTRUCTIVE) accent else Color.White.copy(alpha = 0.16f),
            contentColor = Color.White,
        ),
        modifier = Modifier.fillMaxWidth().semantics { this.selected = selected },
    ) {
        SelectionMark(selected, accent, described = false)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (selected) selection.selectedLabel else selection.unselectedLabel), textAlign = TextAlign.Center)
    }
}

/**
 * Runs [action]; when it makes a decision ([made]; false takes one back) the pager moves on first. In that order, because
 * the decided item may leave the list, and the pager keeps its place by the item it is showing.
 */
private fun decide(scope: CoroutineScope, pager: PagerState, made: Boolean, action: () -> Unit) {
    if (!made || !pager.canScrollForward) {
        action()
        return
    }
    scope.launch {
        try {
            pager.animateScrollToPage(pager.currentPage + 1)
        } finally {
            action()
        }
    }
}

/** Delete and Keep; the one that applies now is filled and says so. The callbacks get false when tapping takes it back. */
@Composable
private fun DecisionButtons(mark: ViewerMark, enabled: Boolean, onDelete: (Boolean) -> Unit, onKeep: (Boolean) -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        DecisionButton(
            label = stringResource(if (mark.onDeleteList) R.string.viewer_on_delete_list else R.string.swipe_action_delete),
            icon = if (mark.isProtected) R.drawable.ic_shield else R.drawable.ic_delete,
            color = SwipeDeleteColor,
            on = mark.onDeleteList,
            enabled = enabled,
            onClick = {
                if (mark.isProtected && !mark.onDeleteList) {
                    Toast.makeText(context, R.string.protected_item_message, Toast.LENGTH_LONG).show()
                } else {
                    onDelete(!mark.onDeleteList)
                }
            },
            modifier = Modifier.weight(1f),
        )
        DecisionButton(
            label = stringResource(if (mark.kept) R.string.review_kept_badge else R.string.swipe_action_keep),
            icon = R.drawable.ic_check,
            color = SwipeKeepColor,
            on = mark.kept,
            enabled = enabled,
            onClick = { onKeep(!mark.kept) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DecisionButton(label: String, icon: Int, color: Color, on: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val container = if (on) color else Color.White.copy(alpha = 0.16f)
    val haptics = LocalHapticFeedback.current
    Button(
        // Ignored rather than greyed out while the pager moves, which would flicker.
        onClick = {
            if (enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onClick()
            }
        },
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = Color.White),
        modifier = modifier.semantics { selected = on },
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, textAlign = TextAlign.Center)
    }
}

/** Dragging down moves [pull]; far or fast enough closes, otherwise it springs back. Leaves sideways drags to the pager. */
private fun Modifier.pullDownToClose(pull: Animatable<Float, AnimationVector1D>, onClose: () -> Unit): Modifier = composed {
    val scope = rememberCoroutineScope()
    val close by rememberUpdatedState(onClose)
    pointerInput(pull) {
        val tracker = VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = { tracker.resetTracking() },
            onDragEnd = {
                val closes = pull.value > PULL_CLOSE.toPx() || (pull.value > 0f && tracker.calculateVelocity().y > PULL_FLING.toPx())
                if (closes) close() else scope.launch { pull.animateTo(0f) }
            },
            onDragCancel = { scope.launch { pull.animateTo(0f) } },
        ) { change, amount ->
            change.consume()
            // The dragged content moves too, so measure in the window, not in the moving box.
            tracker.addPosition(change.uptimeMillis, Offset(0f, pull.value + amount))
            scope.launch { pull.snapTo((pull.value + amount).coerceAtLeast(0f)) }
        }
    }
}

@Composable
internal fun MediaDetails(item: MediaItem, modifier: Modifier = Modifier) {
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.effectiveDateMillis))
    val lines = buildList {
        add(formatSize(item.sizeBytes))
        add(date)
        if (item.width != null && item.height != null && item.width > 0 && item.height > 0) {
            add(stringResource(R.string.swipe_resolution, item.width, item.height))
        }
        item.durationMillis?.let { add(DurationFormat.format(it)) }
        item.mimeType?.let { add(it) }
    }
    Column(modifier.fillMaxWidth()) {
        Text(item.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium)
        Text(lines.joinToString(" · "), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
        val folder = item.relativePath ?: item.bucketName
        if (!folder.isNullOrBlank()) {
            Text(folder, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Audio full screen: artwork or a large icon, the title, and play controls (nothing plays until play is tapped). */
@Composable
private fun AudioViewer(item: MediaItem, modifier: Modifier = Modifier) {
    val player = rememberAudioPlayerState()
    val playing = player.currentUri == item.uri && player.isPlaying
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(audioKindIcon(item.audioKind)), contentDescription = null, tint = Color.White, modifier = Modifier.size(96.dp))
            AsyncImage(model = MediaThumbnail(item.uri), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(16.dp))
        Text(item.audioTitle(), color = Color.White, style = MaterialTheme.typography.titleLarge)
        item.artist?.let { Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium) }
        Spacer(Modifier.height(16.dp))
        FilledTonalIconButton(onClick = { player.toggle(item.uri) }, modifier = Modifier.size(64.dp)) {
            Icon(
                painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = stringResource(if (playing) R.string.audio_pause else R.string.audio_play, item.audioTitle()),
            )
        }
        if (player.currentUri == item.uri) AudioSeekBar(player, item.durationMillis, contentColor = Color.White)
    }
}

/**
 * A photo that zooms with two fingers or a double tap. One finger moves it only while it is zoomed in; otherwise the drag
 * is left to the viewer (next photo, or pull down to close). Goes back to its normal size when no longer [active].
 */
@Composable
private fun ZoomableImage(uri: String, active: Boolean, modifier: Modifier = Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(active) {
        if (!active) {
            scale = 1f
            offset = Offset.Zero
        }
    }
    AsyncImage(
        model = uri,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = DOUBLE_TAP_SCALE
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var dragged = Offset.Zero
                    var moving = false
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers < 2 && scale <= 1f) continue
                        val pan = event.calculatePan()
                        dragged += pan
                        // A still finger may be a tap: take the gesture over only once it moves, or a second finger joins.
                        if (fingers > 1 || dragged.getDistance() > viewConfiguration.touchSlop) moving = true
                        if (!moving) continue
                        scale = (scale * event.calculateZoom()).coerceIn(1f, MAX_SCALE)
                        // Keep the image edge within the screen at the current zoom.
                        val maxX = size.width * (scale - 1f) / 2f
                        val maxY = size.height * (scale - 1f) / 2f
                        offset = Offset((offset.x + pan.x).coerceIn(-maxX, maxX), (offset.y + pan.y).coerceIn(-maxY, maxY))
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

private const val MAX_SCALE = 6f
private const val BACK_SCALE = 0.12f
private const val BACK_FADE = 0.25f
private const val PULL_FULL_FRACTION = 0.5f
private val PULL_CLOSE = 96.dp
private val PULL_FLING = 900.dp
private val BACK_CORNER = 32.dp
private const val DOUBLE_TAP_SCALE = 2.5f
