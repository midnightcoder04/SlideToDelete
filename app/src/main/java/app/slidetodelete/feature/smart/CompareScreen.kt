package app.slidetodelete.feature.smart

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.slidetodelete.R
import app.slidetodelete.data.smart.CleanupGroup
import app.slidetodelete.data.smart.CompareRun
import app.slidetodelete.data.smart.SmartItem
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.SwipeKeepColor
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlin.math.roundToInt

/**
 * Two photos of a group at a time, zooming and moving together. The one that is kept meets the next. [onDone] gets the ones
 * that lost; nothing is on the delete list yet. Full screen shows one at a time and flips between them at the same spot.
 */
@Composable
fun CompareScreen(group: CleanupGroup, onDone: (losers: Set<Long>) -> Unit, onDismiss: () -> Unit) {
    var run by remember(group.key) { mutableStateOf(CompareRun.of(group)) }
    val now = run ?: return
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val zoom = remember { SharedZoom() }
        val haptics = LocalHapticFeedback.current
        var single by rememberSaveable { mutableStateOf(false) }
        var showRight by rememberSaveable { mutableStateOf(false) }
        // Learned from the photo as it is shown: the size in the index ignores that a phone photo is stored sideways.
        var landscapePhotos by remember { mutableStateOf(false) }
        val window = LocalWindowInfo.current.containerSize
        val stacked = !single && landscapePhotos && window.height > window.width

        fun apply(outcome: CompareRun.Outcome) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            when (outcome) {
                is CompareRun.Outcome.Done -> onDone(outcome.losers)
                is CompareRun.Outcome.Next -> {
                    // Full screen goes on to the newcomer, which is what there is to look at.
                    showRight = outcome.run.left.id == now.left.id
                    run = outcome.run
                    zoom.reset()
                }
            }
        }

        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            CompareBar(
                run = now,
                single = single,
                onSingle = { single = !single },
                onUndo = {
                    run = now.undone()
                    zoom.reset()
                },
                onDismiss = onDismiss,
            )
            val panes = remember { arrayOfNulls<LayoutCoordinates>(2) }
            var area by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val paneAt: (Offset) -> Rect = { position ->
                val root = area?.takeIf { it.isAttached }
                val rects = if (root == null) emptyList() else panes.mapNotNull { pane -> pane?.takeIf { it.isAttached }?.let { root.localBoundingBoxOf(it) } }
                rects.firstOrNull { it.contains(position) } ?: rects.minByOrNull { (it.center - position).getDistance() } ?: Rect.Zero
            }
            val flip by rememberUpdatedState { if (single) showRight = !showRight }
            val gestures = Modifier
                .onPlaced { area = it }
                .pointerInput(zoom) {
                    detectTapGestures(
                        onTap = { flip() },
                        onDoubleTap = { zoom.toggle(SharedZoom.focal(it, paneAt(it))) },
                    )
                }
                .pointerInput(zoom) { zoomTogether(zoom, paneAt) }
            val side: @Composable (Boolean, Modifier) -> Unit = { right, modifier ->
                val item = if (right) now.right else now.left
                Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    ComparePane(item, right, group, zoom, onAspect = { landscapePhotos = it > 1f }, Modifier.weight(1f).fillMaxWidth().onPlaced { panes[if (right) 1 else 0] = it })
                    CompareFacts(item, group, Modifier.padding(horizontal = Spacing.s))
                    KeepButton(right, onClick = { apply(now.choose(item.id)) }, Modifier.fillMaxWidth().padding(horizontal = Spacing.xs))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().then(gestures)) {
                when {
                    single -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            // Both stay loaded, so flipping shows the other one in the same frame.
                            listOf(false, true).forEach { right ->
                                ComparePane(
                                    if (right) now.right else now.left, right, group, zoom, onAspect = {},
                                    Modifier.fillMaxSize().onPlaced { panes[if (right) 1 else 0] = it }.graphicsLayer { alpha = if (right == showRight) 1f else 0f },
                                )
                            }
                        }
                        val item = if (showRight) now.right else now.left
                        CompareFacts(item, group, Modifier.padding(horizontal = Spacing.s))
                        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.s), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            OutlinedButton(
                                onClick = { flip() },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.compare_flip, sideName(!showRight)), textAlign = TextAlign.Center) }
                            KeepButton(showRight, onClick = { apply(now.choose(item.id)) }, Modifier.weight(1f))
                        }
                    }
                    stacked -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        side(false, Modifier.weight(1f))
                        side(true, Modifier.weight(1f))
                    }
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        side(false, Modifier.weight(1f))
                        side(true, Modifier.weight(1f))
                    }
                }
            }
            TextButton(
                onClick = { apply(now.keepBoth()) },
                colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) { Text(stringResource(R.string.compare_keep_both)) }
        }
    }
}

@Composable
private fun CompareBar(run: CompareRun, single: Boolean, onSingle: () -> Unit, onUndo: () -> Unit, onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        val colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.3f))
        IconButton(onClick = onDismiss, colors = colors) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close))
        }
        Text(
            stringResource(R.string.compare_round, run.round, run.rounds),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onUndo, enabled = run.canUndo, colors = colors) {
            Icon(painterResource(R.drawable.ic_undo), contentDescription = stringResource(R.string.compare_undo))
        }
        TextButton(onClick = onSingle, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
            Text(stringResource(if (single) R.string.compare_side_by_side else R.string.compare_full_screen))
        }
    }
}

@Composable
private fun KeepButton(right: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.compare_keep_named, sideName(right))
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = SwipeKeepColor, contentColor = Color.White),
        modifier = modifier.semantics { contentDescription = label },
    ) {
        Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Spacing.s))
        Text(stringResource(R.string.compare_keep_this), textAlign = TextAlign.Center)
    }
}

@Composable
private fun sideName(right: Boolean): String = stringResource(if (right) R.string.compare_b else R.string.compare_a)

/** Size and resolution, then what tells the two apart: the sharpness, or for identical copies the folder. */
@Composable
private fun CompareFacts(item: SmartItem, group: CleanupGroup, modifier: Modifier = Modifier) {
    val media = item.item
    val resolution = if ((media.width ?: 0) > 0 && (media.height ?: 0) > 0) stringResource(R.string.swipe_resolution, media.width!!, media.height!!) else null
    val second = if (group.exact) {
        media.relativePath ?: media.bucketName
    } else {
        group.sharpness[item.id]?.let { stringResource(R.string.smart_sharpness, it.roundToInt().toString()) }
    }
    Column(modifier) {
        Text(
            listOfNotNull(formatSize(media.sizeBytes), resolution).joinToString(" · "),
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (second != null) {
            Text(second, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One photo: its thumbnail at once, the screen-sized photo over it, and more detail once zoomed in. */
@Composable
private fun ComparePane(item: SmartItem, right: Boolean, group: CleanupGroup, zoom: SharedZoom, onAspect: (Float) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.clipToBounds()) {
        AnimatedContent(
            targetState = item,
            contentKey = { it.id },
            transitionSpec = { (fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.92f)) togetherWith fadeOut(tween(120)) },
            label = "contender",
        ) { shown ->
            val uri = shown.item.uri
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x * size.width
                    translationY = zoom.offset.y * size.height
                },
            ) {
                AsyncImage(
                    model = MediaThumbnail(uri),
                    contentDescription = shown.item.displayName,
                    contentScale = ContentScale.Fit,
                    onSuccess = { result ->
                        val size = result.painter.intrinsicSize
                        if (size.isSpecified && size.height > 0f) onAspect(size.width / size.height)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                AsyncImage(model = uri, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                if (zoom.needsDetail) {
                    val context = LocalContext.current
                    val detail = remember(uri) { ImageRequest.Builder(context).data(uri).size(DETAIL_PX).build() }
                    AsyncImage(model = detail, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
            }
        }
        val tag = listOfNotNull(
            sideName(right),
            when {
                item.isProtected -> stringResource(R.string.protected_badge)
                item.isKept -> stringResource(R.string.smart_badge_kept)
                item.id == group.suggestedId -> stringResource(R.string.compare_suggested)
                else -> null
            },
        ).joinToString(" · ")
        Text(
            tag,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(Spacing.s).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = Spacing.s, vertical = 2.dp),
        )
    }
}

/** Two fingers zoom both photos; once zoomed in, one finger moves them. */
private suspend fun PointerInputScope.zoomTogether(zoom: SharedZoom, paneAt: (Offset) -> Rect) = awaitEachGesture {
    awaitFirstDown()
    var dragged = Offset.Zero
    var moving = false
    do {
        val event = awaitPointerEvent()
        val fingers = event.changes.count { it.pressed }
        if (fingers == 0 || (fingers < 2 && !zoom.zoomed)) continue
        val pan = event.calculatePan()
        dragged += pan
        if (fingers > 1 || dragged.getDistance() > viewConfiguration.touchSlop) moving = true
        if (!moving) continue
        val centroid = event.calculateCentroid(useCurrent = true)
        if (centroid.isSpecified) {
            val pane = paneAt(centroid)
            if (!pane.isEmpty) {
                zoom.transform(SharedZoom.focal(centroid, pane), Offset(pan.x / pane.width, pan.y / pane.height), event.calculateZoom())
            }
        }
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}

/** The longer side a photo is loaded at once zoomed in: enough for a 12 megapixel photo, without loading a 50 one whole. */
private const val DETAIL_PX = 4096
