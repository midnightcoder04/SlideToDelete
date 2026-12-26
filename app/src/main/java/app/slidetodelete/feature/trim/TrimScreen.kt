package app.slidetodelete.feature.trim

import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import app.slidetodelete.feature.swipe.keepScreenSmooth
import app.slidetodelete.R
import app.slidetodelete.data.compress.FailReason
import app.slidetodelete.data.compress.JobState
import app.slidetodelete.data.compress.OriginalHandling
import app.slidetodelete.data.compress.OriginalState
import app.slidetodelete.data.compress.OutputNaming
import app.slidetodelete.data.compress.SkipReason
import app.slidetodelete.data.compress.TrimHandle
import app.slidetodelete.data.compress.TrimMath
import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.feature.compress.CompressMessage
import app.slidetodelete.feature.compress.TrimDecisionButtons
import app.slidetodelete.feature.compress.failLabel
import app.slidetodelete.feature.compress.skipLabel
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.ContentPhase
import app.slidetodelete.ui.components.EmptyState
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.PhaseContent
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.delete.MediaRequestEffect
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.util.DurationFormat
import java.text.NumberFormat
import kotlinx.coroutines.delay
import androidx.media3.common.MediaItem as PlayerMediaItem

@Composable
fun TrimRoute(onBack: () -> Unit, onNavigate: (Any) -> Unit, viewModel: TrimViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    MediaRequestEffect(state.trashRequest, onLaunched = viewModel::onTrashRequestLaunched, onResult = viewModel::onTrashResult)
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val nf = NumberFormat.getIntegerInstance()
        snackbar.showSnackbar(
            when (message) {
                is CompressMessage.OriginalsTrashed -> resources.getQuantityString(
                    R.plurals.compress_originals_trashed,
                    message.count,
                    nf.format(message.count),
                    formatSize(resources, message.savedBytes),
                )
                CompressMessage.TrashCancelled -> resources.getString(R.string.compress_trash_cancelled)
                CompressMessage.NothingToTrash -> resources.getString(R.string.compress_nothing_to_trash)
                is CompressMessage.Queued -> ""
            },
        )
        viewModel.onMessageShown()
    }
    TrimScreen(state, snackbar, onBack, onOpenCompress = { onNavigate(AppRoute.Compress()) }, vm = viewModel)
}

@OptIn(UnstableApi::class)
@Composable
private fun TrimScreen(state: TrimUiState, snackbar: SnackbarHostState, onBack: () -> Unit, onOpenCompress: () -> Unit, vm: TrimViewModel) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.trim_title), onBack = onBack) },
        bottomBar = {
            if (state.item != null && !state.saved) {
                BottomActionBar {
                    Button(onClick = vm::save, enabled = state.valid, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.trim_save), textAlign = TextAlign.Center)
                    }
                }
            }
        },
    ) { padding ->
        PhaseContent(
            phase = when {
                state.loading -> ContentPhase.LOADING
                else -> ContentPhase.CONTENT
            },
            modifier = Modifier.fillMaxSize(),
            loading = { LoadingState(Modifier.padding(padding), text = stringResource(R.string.trim_loading)) },
        ) {
            val item = state.item
            if (item == null) {
                EmptyState(
                    icon = R.drawable.ic_content_cut,
                    title = stringResource(R.string.trim_unavailable),
                    modifier = Modifier.padding(padding),
                )
                return@PhaseContent
            }
            val context = LocalContext.current
            val player = remember(item.uri) {
                ExoPlayer.Builder(context).build().apply {
                    keepScreenSmooth()
                    setMediaItem(PlayerMediaItem.fromUri(item.uri))
                    prepare()
                }
            }
            DisposableEffect(player) { onDispose { player.release() } }
            LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
            var playingSelection by remember { mutableStateOf(false) }
            val selection by rememberUpdatedState(state.selection)
            // Plays the kept part once: from the start handle, paused at the end handle.
            LaunchedEffect(playingSelection) {
                if (!playingSelection) return@LaunchedEffect
                player.seekTo(selection.startMillis)
                player.play()
                while (playingSelection) {
                    if (player.currentPosition >= selection.endMillis || !player.isPlaying && player.playbackState == Player.STATE_ENDED) {
                        player.pause()
                        playingSelection = false
                    }
                    delay(50)
                }
                player.pause()
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(horizontal = Spacing.m, vertical = Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                val ratio = item.width?.let { w -> item.height?.let { h -> if (w > 0 && h > 0) w.toFloat() / h else null } } ?: (16f / 9f)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .aspectRatio(ratio.coerceIn(0.4f, 2.5f), matchHeightConstraintsFirst = true)
                        .align(Alignment.CenterHorizontally)
                        .clip(MaterialTheme.shapes.medium)
                        .background(Color.Black),
                ) {
                    ContentFrame(player = player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW, contentScale = ContentScale.Fit)
                }

                Timeline(
                    state = state,
                    enabled = !state.saved,
                    onMove = { handle, millis ->
                        vm.move(handle, millis)
                        playingSelection = false
                        player.seekTo(millis.coerceIn(0L, state.durationMillis))
                    },
                )

                Text(
                    stringResource(R.string.trim_selection, DurationFormat.formatPrecise(state.selection.lengthMillis), DurationFormat.format(state.durationMillis)),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.trim_saves, formatSize(state.savingBytes)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (!state.saved) {
                    HandleNudges(TrimHandle.START, state.selection.startMillis, vm)
                    HandleNudges(TrimHandle.END, state.selection.endMillis, vm)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    OutlinedButton(onClick = { playingSelection = !playingSelection }) {
                        Icon(painterResource(if (playingSelection) R.drawable.ic_pause else R.drawable.ic_play), contentDescription = null)
                        Spacer(Modifier.width(Spacing.xs))
                        Text(stringResource(if (playingSelection) R.string.trim_pause else R.string.trim_play_selection))
                    }
                }
                if (!state.valid && !state.saved) {
                    Text(stringResource(R.string.trim_whole), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(R.string.trim_quality_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.alreadyBusy) {
                    AppCard {
                        Text(stringResource(R.string.trim_busy), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = onOpenCompress) { Text(stringResource(R.string.trim_open_compress)) }
                    }
                }
                state.job?.let { JobCard(it, state, vm, onOpenCompress) }
            }
        }
    }
}

/** Thumbnails strip with the kept range between two draggable handles (also adjustable with TalkBack). */
@Composable
private fun Timeline(state: TrimUiState, enabled: Boolean, onMove: (TrimHandle, Long) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val duration = state.durationMillis.coerceAtLeast(1L)
    val shape = RoundedCornerShape(8.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().height(72.dp)) {
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        fun xFor(millis: Long) = widthPx * millis / duration
        Row(Modifier.fillMaxWidth().height(56.dp).align(Alignment.Center).clip(shape)) {
            if (state.thumbnails.isEmpty()) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
            } else {
                state.thumbnails.forEach { frame ->
                    Image(frame, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
        val dim = Color.Black.copy(alpha = 0.55f)
        val startX = xFor(state.selection.startMillis)
        val endX = xFor(state.selection.endMillis)
        // Cut parts are dimmed; the kept part is framed.
        Box(Modifier.align(Alignment.CenterStart).width(with(density) { startX.toDp() }).height(56.dp).background(dim))
        Box(Modifier.align(Alignment.CenterEnd).width(with(density) { (widthPx - endX).coerceAtLeast(0f).toDp() }).height(56.dp).background(dim))
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset(startX.toInt(), 0) }
                .width(with(density) { (endX - startX).coerceAtLeast(0f).toDp() })
                .height(56.dp)
                .border(2.dp, MaterialTheme.colorScheme.primary, shape),
        )
        for (handle in TrimHandle.entries) {
            val value = if (handle == TrimHandle.START) state.selection.startMillis else state.selection.endMillis
            val label = stringResource(if (handle == TrimHandle.START) R.string.trim_start_handle else R.string.trim_end_handle)
            var dragMillis by remember(handle) { mutableLongStateOf(value) }
            var lastSnap by remember(handle) { mutableLongStateOf(-1L) }
            val current by rememberUpdatedState(value)
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset((xFor(value) - with(density) { 24.dp.toPx() }).toInt(), 0) }
                    .width(48.dp)
                    .fillMaxHeight()
                    .semantics {
                        contentDescription = label
                        stateDescription = DurationFormat.formatPrecise(value)
                        progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..duration.toFloat())
                        if (enabled) {
                            setProgress { target ->
                                onMove(handle, target.toLong())
                                true
                            }
                        }
                    }
                    .pointerInput(handle, enabled, widthPx, duration) {
                        if (!enabled) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = { dragMillis = current },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                dragMillis = (dragMillis + (amount / widthPx * duration).toLong()).coerceIn(0L, duration)
                                val snapped = TrimMath.snap(dragMillis)
                                if (snapped != dragMillis && snapped != lastSnap) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                    lastSnap = snapped
                                } else if (snapped == dragMillis) {
                                    lastSnap = -1L
                                }
                                onMove(handle, snapped)
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(12.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                )
            }
        }
    }
}

/** "Start 0:01.2" with buttons that move the handle by a tenth of a second. */
@Composable
private fun HandleNudges(handle: TrimHandle, valueMillis: Long, vm: TrimViewModel) {
    val name = stringResource(if (handle == TrimHandle.START) R.string.trim_start else R.string.trim_end)
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "$name  ${DurationFormat.formatPrecise(valueMillis)}",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.align(Alignment.CenterVertically).padding(end = Spacing.s),
        )
        val earlier = stringResource(R.string.trim_nudge_earlier, name)
        val later = stringResource(R.string.trim_nudge_later, name)
        OutlinedButton(onClick = { vm.nudge(handle, -1) }, modifier = Modifier.semantics { contentDescription = earlier }) { Text("−0.1 s") }
        OutlinedButton(onClick = { vm.nudge(handle, 1) }, modifier = Modifier.semantics { contentDescription = later }) { Text("+0.1 s") }
    }
}

/** Progress of the queued trim, then its result and the one question about the original. */
@Composable
private fun JobCard(job: CompressJobEntity, state: TrimUiState, vm: TrimViewModel, onOpenCompress: () -> Unit) {
    var askedOnce by rememberSaveable(job.id) { mutableStateOf(false) }
    AppCard {
        when (job.state) {
            JobState.QUEUED, JobState.RUNNING -> {
                Text(
                    stringResource(if (job.state == JobState.QUEUED) R.string.trim_queued else R.string.trim_running),
                    style = MaterialTheme.typography.titleMedium,
                )
                val fraction = state.progress.fraction.takeIf { state.progress.jobId == job.id }
                if (fraction != null) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.s), strokeCap = StrokeCap.Round)
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = Spacing.s), strokeCap = StrokeCap.Round)
                }
            }
            JobState.DONE -> {
                Text(stringResource(R.string.trim_done_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.compress_result_done, formatSize(job.originalSizeBytes), formatSize(job.outputSizeBytes ?: 0L), formatSize((job.savedBytes ?: 0L).coerceAtLeast(0L))),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (job.reason == CompressJobEntity.TRIM_REENCODED) {
                    Text(stringResource(R.string.trim_reencoded_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when (job.originalState) {
                    OriginalState.AWAITING_DECISION -> {
                        Text(
                            stringResource(R.string.trim_decision_body, OutputNaming.displayName(job.displayName, "mp4", OutputNaming.TRIM_SUFFIX)),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = Spacing.s),
                        )
                        TrimDecisionButtons(
                            trashIsDefault = state.originals == OriginalHandling.TRASH,
                            enabled = !state.trashing,
                            onTrash = { vm.decide(true) },
                            onKeep = { vm.decide(false) },
                        )
                    }
                    OriginalState.AWAITING_TRASH -> TextButton(onClick = onOpenCompress) { Text(stringResource(R.string.trim_open_compress)) }
                    OriginalState.TRASHED -> Text(stringResource(R.string.compress_original_trashed), style = MaterialTheme.typography.bodyMedium)
                    else -> Text(stringResource(R.string.trim_original_kept), style = MaterialTheme.typography.bodyMedium)
                }
            }
            JobState.SKIPPED, JobState.FAILED -> Text(
                stringResource(
                    R.string.trim_failed,
                    stringResource(if (job.state == JobState.SKIPPED) skipLabel(job.reason) else failLabel(job.reason)),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            JobState.CANCELLED -> Text(stringResource(R.string.compress_result_cancelled), style = MaterialTheme.typography.bodyMedium)
        }
    }
    // The question also comes up once as a dialog the moment the copy is ready.
    if (job.state == JobState.DONE && job.originalState == OriginalState.AWAITING_DECISION && !askedOnce) {
        val trashDefault = state.originals == OriginalHandling.TRASH
        AlertDialog(
            onDismissRequest = { askedOnce = true },
            title = { Text(stringResource(R.string.trim_done_title)) },
            text = { Text(stringResource(R.string.trim_decision_body, OutputNaming.displayName(job.displayName, "mp4", OutputNaming.TRIM_SUFFIX))) },
            confirmButton = {
                FilledTonalButton(onClick = { askedOnce = true; vm.decide(trashDefault) }) {
                    Text(stringResource(if (trashDefault) R.string.trim_decision_trash else R.string.trim_decision_keep))
                }
            },
            dismissButton = {
                TextButton(onClick = { askedOnce = true; vm.decide(!trashDefault) }) {
                    Text(stringResource(if (trashDefault) R.string.trim_decision_keep else R.string.trim_decision_trash))
                }
            },
        )
    }
}
