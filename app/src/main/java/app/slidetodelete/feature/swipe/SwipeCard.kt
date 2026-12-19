package app.slidetodelete.feature.swipe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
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
import androidx.compose.material3.FilledIconButton
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.feature.audio.audioTitle
import app.slidetodelete.feature.audio.audioKindIcon
import app.slidetodelete.feature.audio.AudioSeekBar
import app.slidetodelete.feature.audio.AudioPlayerState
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
    audioPlayer: AudioPlayerState? = null,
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

    val labelDelete = stringResource(R.string.swipe_action_delete)
    val labelKeep = stringResource(R.string.swipe_action_keep)
    val labelLater = stringResource(R.string.swipe_action_later)
    val labelOpen = stringResource(R.string.swipe_action_open)
    fun decideFromAccessibility(decision: SwipeDecision): Boolean {
        val item = latestTop.value ?: return false
        scope.launch {
            if (topState.flyOut(decision)) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                latestOnCommit.value(item, decision)
            }
        }
        return true
    }

    BoxWithConstraints(
        modifier = modifier
            // TalkBack and Switch Access users decide with actions instead of drag gestures.
            .semantics {
                if (top != null) {
                    customActions = listOf(
                        CustomAccessibilityAction(labelDelete) { decideFromAccessibility(SwipeDecision.DELETE) },
                        CustomAccessibilityAction(labelKeep) { decideFromAccessibility(SwipeDecision.KEEP) },
                        CustomAccessibilityAction(labelLater) { decideFromAccessibility(SwipeDecision.LATER) },
                        CustomAccessibilityAction(labelOpen) {
                            latestTop.value?.let(onOpen)
                            true
                        },
                    )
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
                    TopCard(item, topState, playVideo, audioPlayer)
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
private fun TopCard(item: MediaItem, state: SwipeCardState, playVideo: Boolean, audioPlayer: AudioPlayerState?) {
    Box(
        Modifier.graphicsLayer {
            translationX = state.offsetX.value
            translationY = state.offsetY.value
            rotationZ = if (state.width > 0f) state.offsetX.value / state.width * MAX_ROTATION_DEGREES else 0f
        },
    ) {
        MediaCard(item = item, isTop = true, playVideo = playVideo, audioPlayer = audioPlayer)
        val indicator = state.indicator
        val decision = indicator.decision
        if (decision != null && indicator.progress > 0f) {
            val color = decisionColor(decision)
            // A wash of the decision colour over the photo, stronger as the drag nears the commit distance.
            Box(
                Modifier
                    .matchParentSize()
                    .clip(MaterialTheme.shapes.extraLarge)
                    .drawBehind { drawRect(color.copy(alpha = TINT_ALPHA * indicator.progress)) },
            )
            DecisionStamp(
                decision = decision,
                modifier = Modifier
                    .align(
                        when (decision) {
                            SwipeDecision.DELETE -> Alignment.TopEnd
                            SwipeDecision.KEEP -> Alignment.TopStart
                            SwipeDecision.LATER -> Alignment.Center
                        },
                    )
                    .padding(28.dp)
                    .graphicsLayer {
                        alpha = indicator.progress
                        val s = STAMP_MIN_SCALE + (1f - STAMP_MIN_SCALE) * indicator.progress
                        scaleX = s
                        scaleY = s
                    },
            )
        }
    }
}

private fun decisionColor(decision: SwipeDecision): Color = when (decision) {
    SwipeDecision.DELETE -> SwipeDeleteColor
    SwipeDecision.KEEP -> SwipeKeepColor
    SwipeDecision.LATER -> SwipeLaterColor
}

/** Solid label of the decision the drag would make: icon plus word, tilted like a stamp. */
@Composable
private fun DecisionStamp(decision: SwipeDecision, modifier: Modifier = Modifier) {
    val (label, icon) = when (decision) {
        SwipeDecision.DELETE -> stringResource(R.string.swipe_stamp_delete) to R.drawable.ic_delete
        SwipeDecision.KEEP -> stringResource(R.string.swipe_stamp_keep) to R.drawable.ic_check
        SwipeDecision.LATER -> stringResource(R.string.swipe_stamp_later) to R.drawable.ic_arrow_upward
    }
    Row(
        modifier
            .graphicsLayer { rotationZ = if (decision == SwipeDecision.KEEP) -10f else if (decision == SwipeDecision.DELETE) 10f else 0f }
            .shadow(8.dp, CircleShape)
            .background(decisionColor(decision), CircleShape)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(8.dp))
        Text(text = label, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
    }
}

/**
 * One card: the photo (or the playing video for the top card) with a metadata overlay. Audio gets its own card
 * (artwork or a large icon, title and artist, and play controls on the top card when [audioPlayer] is given).
 */
@Composable
fun MediaCard(item: MediaItem, isTop: Boolean, playVideo: Boolean, modifier: Modifier = Modifier, audioPlayer: AudioPlayerState? = null) {
    if (item.type == MediaType.AUDIO) {
        AudioCard(item, if (isTop) audioPlayer else null, modifier)
        return
    }
    Box(
        modifier
            .fillMaxSize()
            .clip(MaterialTheme.shapes.extraLarge)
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
        item.type != MediaType.IMAGE && item.durationMillis != null -> DurationFormat.format(item.durationMillis)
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

/**
 * An audio file as a card: artwork (MediaStore's album-art thumbnail) over a large kind icon, title and artist, and
 * on the top card a play/pause button with a seek bar. Nothing plays until the user taps play (or the card), unless
 * "Autoplay audio" is on in Settings.
 */
@Composable
private fun AudioCard(item: MediaItem, player: AudioPlayerState?, modifier: Modifier = Modifier) {
    val playing = player != null && player.currentUri == item.uri && player.isPlaying
    val loaded = player != null && player.currentUri == item.uri
    Column(
        modifier
            .fillMaxSize()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.verticalGradient(listOf(Color(0xFF2B2140), Color(0xFF101014)))),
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
        MetadataOverlay(item)
    }
}

private const val STACK_DEPTH = 3
private const val BEHIND_SCALE_STEP = 0.05f
private const val BEHIND_OFFSET_DP = 10
private const val MAX_ROTATION_DEGREES = 15f
private const val MIN_FLING_DP = 600
private const val TINT_ALPHA = 0.28f
private const val STAMP_MIN_SCALE = 0.7f
