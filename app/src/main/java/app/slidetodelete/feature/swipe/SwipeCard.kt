package app.slidetodelete.feature.swipe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.swipe.SwipeDecision
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.SwipeDeleteColor
import app.slidetodelete.ui.theme.SwipeKeepColor
import app.slidetodelete.ui.theme.SwipeLaterColor
import app.slidetodelete.util.DurationFormat
import coil3.compose.AsyncImage
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Position of the top card. One instance per card (keyed by item id), so a new card always starts centred. */
@Stable
class SwipeCardState {
    val offsetX = Animatable(0f)
    val offsetY = Animatable(0f)

    /** Card size in px, set by the stack once laid out. */
    var width by mutableFloatStateOf(0f)
    var height by mutableFloatStateOf(0f)

    /** Set once the card has been committed so a second gesture or button press cannot decide it again. */
    var committed by mutableStateOf(false)
        private set

    val indicator: SwipeIndicator
        get() = SwipeThreshold.indicator(offsetX.value, offsetY.value, width, height)

    suspend fun dragBy(dx: Float, dy: Float) {
        offsetX.snapTo(offsetX.value + dx)
        offsetY.snapTo(offsetY.value + dy)
    }

    suspend fun springBack() = coroutineScope {
        launch { offsetX.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
        launch { offsetY.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
    }

    /** Marks the card committed and animates it off screen. Returns false if it was already committed. */
    suspend fun flyOut(decision: SwipeDecision): Boolean {
        if (committed) return false
        committed = true
        val (tx, ty) = when (decision) {
            SwipeDecision.DELETE -> -width * FLY_DISTANCE to offsetY.value
            SwipeDecision.KEEP -> width * FLY_DISTANCE to offsetY.value
            SwipeDecision.LATER -> offsetX.value to -height * FLY_DISTANCE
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
    }
}

/**
 * The card stack: up to three cards drawn back to front. The cards behind the top one are composed (and so
 * their images loaded) ahead of time, which is what makes the next swipe instant. Only the top card reacts to
 * gestures and only it plays video.
 */
@Composable
fun SwipeCardStack(
    items: List<MediaItem>,
    topState: SwipeCardState,
    playVideo: Boolean,
    onCommit: (MediaItem, SwipeDecision) -> Unit,
    onOpen: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val minFling = with(LocalDensity.current) { MIN_FLING_DP.dp.toPx() }
    val top = items.firstOrNull()
    val latestTop = rememberUpdatedState(top)
    val latestOnCommit = rememberUpdatedState(onCommit)

    // Haptic tick when a drag crosses the commit distance.
    LaunchedEffect(topState) {
        snapshotFlow { topState.indicator.progress >= 1f }
            .distinctUntilChanged()
            .collect { armed -> if (armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    }

    BoxWithConstraints(
        modifier = modifier
            // Gestures are read on this fixed box, not the moving card, so positions and velocity stay in
            // one coordinate space.
            .pointerInput(topState) {
                val tracker = VelocityTracker()
                detectDragGestures(
                    onDragStart = { tracker.resetTracking() },
                    onDragEnd = {
                        val velocity = tracker.calculateVelocity()
                        val decision = SwipeThreshold.decide(
                            dx = topState.offsetX.value,
                            dy = topState.offsetY.value,
                            velocityX = velocity.x,
                            velocityY = velocity.y,
                            width = topState.width,
                            height = topState.height,
                            minFlingVelocity = minFling,
                        )
                        scope.launch {
                            val item = latestTop.value
                            if (decision != null && item != null && topState.flyOut(decision)) {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                latestOnCommit.value(item, decision)
                            } else {
                                topState.springBack()
                            }
                        }
                    },
                    onDragCancel = { scope.launch { topState.springBack() } },
                ) { change, amount ->
                    if (topState.committed || latestTop.value == null) return@detectDragGestures
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    scope.launch { topState.dragBy(amount.x, amount.y) }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { latestTop.value?.let(onOpen) })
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
                    TopCard(item, topState, playVideo)
                } else {
                    val lift by remember(topState) { derivedStateOf { topState.indicator.progress } }
                    val depth = index - if (index == 1) lift else 0f
                    MediaCard(
                        item = item,
                        isTop = false,
                        playVideo = false,
                        modifier = Modifier.graphicsLayer {
                            val s = 1f - BEHIND_SCALE_STEP * depth
                            scaleX = s
                            scaleY = s
                            translationY = BEHIND_OFFSET_DP.dp.toPx() * depth
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TopCard(item: MediaItem, state: SwipeCardState, playVideo: Boolean) {
    Box(
        Modifier.graphicsLayer {
            translationX = state.offsetX.value
            translationY = state.offsetY.value
            rotationZ = if (state.width > 0f) state.offsetX.value / state.width * MAX_ROTATION_DEGREES else 0f
        },
    ) {
        MediaCard(item = item, isTop = true, playVideo = playVideo)
        val indicator = state.indicator
        if (indicator.decision != null && indicator.progress > 0f) {
            DecisionStamp(
                decision = indicator.decision,
                modifier = Modifier
                    .align(
                        when (indicator.decision) {
                            SwipeDecision.DELETE -> Alignment.TopEnd
                            SwipeDecision.KEEP -> Alignment.TopStart
                            SwipeDecision.LATER -> Alignment.Center
                        },
                    )
                    .padding(24.dp)
                    .graphicsLayer { alpha = indicator.progress },
            )
        }
    }
}

@Composable
private fun DecisionStamp(decision: SwipeDecision, modifier: Modifier = Modifier) {
    val (label, color) = when (decision) {
        SwipeDecision.DELETE -> stringResource(R.string.swipe_stamp_delete) to SwipeDeleteColor
        SwipeDecision.KEEP -> stringResource(R.string.swipe_stamp_keep) to SwipeKeepColor
        SwipeDecision.LATER -> stringResource(R.string.swipe_stamp_later) to SwipeLaterColor
    }
    Text(
        text = label,
        color = color,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Black,
        modifier = modifier
            .graphicsLayer { rotationZ = if (decision == SwipeDecision.KEEP) -12f else if (decision == SwipeDecision.DELETE) 12f else 0f }
            .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .border(3.dp, color, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

/** One card: the photo (or the playing video for the top card) with a metadata overlay. */
@Composable
fun MediaCard(item: MediaItem, isTop: Boolean, playVideo: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
            .background(Color.Black),
    ) {
        if (item.type == MediaType.VIDEO && isTop) {
            LoopingVideo(item.uri, muted = true, playing = playVideo, modifier = Modifier.fillMaxSize())
        } else {
            AsyncImage(
                model = item.uri,
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        MetadataOverlay(item, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun MetadataOverlay(item: MediaItem, modifier: Modifier = Modifier) {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.effectiveDateMillis))
    val detail = when {
        item.type == MediaType.VIDEO && item.durationMillis != null -> DurationFormat.format(item.durationMillis)
        item.width != null && item.height != null -> stringResource(R.string.swipe_resolution, item.width, item.height)
        else -> null
    }
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
            .padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            Text(formatSize(item.sizeBytes), color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (detail != null) {
                Text(detail, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(
            listOfNotNull(date, item.bucketName?.takeIf { it.isNotBlank() }).joinToString(" · "),
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val STACK_DEPTH = 3
private const val BEHIND_SCALE_STEP = 0.05f
private const val BEHIND_OFFSET_DP = 10
private const val MAX_ROTATION_DEGREES = 15f
private const val MIN_FLING_DP = 600
