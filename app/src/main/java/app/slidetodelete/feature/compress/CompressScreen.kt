package app.slidetodelete.feature.compress

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.compress.Candidate
import app.slidetodelete.data.compress.FailReason
import app.slidetodelete.data.compress.JobKind
import app.slidetodelete.data.compress.JobState
import app.slidetodelete.data.compress.OriginalHandling
import app.slidetodelete.data.compress.OriginalState
import app.slidetodelete.data.compress.PhotoMaxDimension
import app.slidetodelete.data.compress.PhotoPreset
import app.slidetodelete.data.compress.QueueMode
import app.slidetodelete.data.compress.SkipReason
import app.slidetodelete.data.compress.VideoPreset
import app.slidetodelete.data.db.CompressJobEntity
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.ui.access.OriginalMediaAccessEffect
import app.slidetodelete.ui.components.AnimatedSizeText
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.CenteredMessage
import app.slidetodelete.ui.components.ChipRow
import app.slidetodelete.ui.components.ContentPhase
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.components.PhaseContent
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.StatCard
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.delete.MediaRequestEffect
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.numberLarge
import app.slidetodelete.util.DurationFormat
import coil3.compose.AsyncImage
import java.text.NumberFormat

@Composable
fun CompressRoute(onBack: () -> Unit, viewModel: CompressViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val context = LocalContext.current
    OriginalMediaAccessEffect(needed = viewModel.needsOriginalAccess(), onResult = {})
    MediaRequestEffect(state.trashRequest, onLaunched = viewModel::onTrashRequestLaunched, onResult = viewModel::onTrashResult)

    // The progress notification needs POST_NOTIFICATIONS on 13+; compression runs either way.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.start() }
    val start = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.start()
        }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val nf = NumberFormat.getIntegerInstance()
        snackbar.showSnackbar(
            when (message) {
                is CompressMessage.Queued -> resources.getQuantityString(R.plurals.compress_queued, message.count, nf.format(message.count))
                is CompressMessage.OriginalsTrashed -> resources.getQuantityString(
                    R.plurals.compress_originals_trashed,
                    message.count,
                    nf.format(message.count),
                    app.slidetodelete.ui.components.formatSize(resources, message.savedBytes),
                )
                CompressMessage.TrashCancelled -> resources.getString(R.string.compress_trash_cancelled)
                CompressMessage.NothingToTrash -> resources.getString(R.string.compress_nothing_to_trash)
            },
        )
        viewModel.onMessageShown()
    }
    CompressScreen(state, snackbar, onBack, viewModel, start)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompressScreen(
    state: CompressUiState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    vm: CompressViewModel,
    onStart: () -> Unit,
) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.feature_compress_title), onBack = onBack) },
        bottomBar = {
            AnimatedVisibility(
                visible = state.selected.isNotEmpty(),
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                BottomActionBar {
                    Text(
                        stringResource(
                            if (state.settings.originals == OriginalHandling.TRASH) R.string.compress_originals_note_trash else R.string.compress_originals_note_keep,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.compress_start, formatItemCount(state.selectedCandidates.size), formatSize(state.selectedSaving)),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        },
    ) { padding ->
        PhaseContent(
            phase = if (state.loading) ContentPhase.LOADING else ContentPhase.CONTENT,
            modifier = Modifier.fillMaxSize(),
            loading = { LoadingState(Modifier.padding(padding)) },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = listPadding(padding),
                verticalArrangement = Arrangement.spacedBy(Spacing.cardGap),
            ) {
                if (state.needsOriginalAccess) {
                    item(key = "access") { WarningCard(stringResource(R.string.compress_needs_location), Modifier.animateItem()) }
                }
                if (state.queueActive || state.queueMode == QueueMode.PAUSED || state.queueMode == QueueMode.LOW_SPACE) {
                    item(key = "queue") { QueueCard(state, vm, Modifier.animateItem()) }
                }
                if (state.awaitingDecision.isNotEmpty()) item(key = "decisions") { DecisionCard(state, vm, Modifier.animateItem()) }
                if (state.awaitingTrash.isNotEmpty()) item(key = "originals") { OriginalsCard(state, vm, Modifier.animateItem()) }
                if (state.finished.isNotEmpty()) results(state, vm)
                item(key = "presets") { PresetsCard(state, vm, Modifier.animateItem()) }
                candidates(state, vm)
            }
        }
    }
}

@Composable
private fun WarningCard(text: String, modifier: Modifier = Modifier) {
    AppCard(modifier, containerColor = MaterialTheme.appColors.destructiveContainer) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                painterResource(R.drawable.ic_info),
                contentDescription = null,
                tint = MaterialTheme.appColors.onDestructiveContainer,
            )
            Spacer(Modifier.width(Spacing.m))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.appColors.onDestructiveContainer)
        }
    }
}

@Composable
private fun QueueCard(state: CompressUiState, vm: CompressViewModel, modifier: Modifier = Modifier) {
    AppCard(modifier.animateContentSize()) {
        Text(stringResource(R.string.compress_queue_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Spacing.s))
        val running = state.running
        when {
            running != null -> {
                Text(running.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val fraction = state.progress.fraction.takeIf { state.progress.jobId == running.id }
                if (fraction != null) {
                    val shown by animateFloatAsState(fraction, label = "compress progress")
                    LinearProgressIndicator(
                        progress = { shown },
                        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.s),
                        strokeCap = StrokeCap.Round,
                    )
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = Spacing.s), strokeCap = StrokeCap.Round)
                }
            }
            state.queueMode == QueueMode.PAUSED -> Text(stringResource(R.string.compress_queue_paused), style = MaterialTheme.typography.bodyMedium)
            state.queueMode == QueueMode.LOW_SPACE -> Text(
                stringResource(R.string.compress_queue_low_space),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.appColors.destructive,
            )
            else -> Text(stringResource(R.string.compress_queue_waiting), style = MaterialTheme.typography.bodyMedium)
        }
        if (state.queued > 0) {
            Text(
                pluralStringResource(R.plurals.compress_queue_waiting_count, state.queued, NumberFormat.getIntegerInstance().format(state.queued)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.queuedAutomatic > 0) {
            Text(
                pluralStringResource(R.plurals.compress_queue_auto_waiting, state.queuedAutomatic, NumberFormat.getIntegerInstance().format(state.queuedAutomatic)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(R.string.compress_queue_safety),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(top = Spacing.s),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End),
        ) {
            TextButton(onClick = vm::cancel, enabled = state.queueActive) { Text(stringResource(R.string.action_cancel)) }
            val paused = state.queueMode == QueueMode.PAUSED || state.queueMode == QueueMode.LOW_SPACE
            if (paused) {
                FilledTonalButton(onClick = vm::resume, enabled = state.queued > 0) { Text(stringResource(R.string.compress_action_resume)) }
            } else {
                FilledTonalButton(onClick = vm::pause, enabled = state.queueActive) { Text(stringResource(R.string.compress_action_pause)) }
            }
        }
    }
}

/** Compressed copies are verified; the originals wait for one confirmation to go to the system trash. */
@Composable
private fun OriginalsCard(state: CompressUiState, vm: CompressViewModel, modifier: Modifier = Modifier) {
    val waiting = state.awaitingTrash
    AppCard(modifier, containerColor = MaterialTheme.colorScheme.primaryContainer) {
        AnimatedSizeText(
            waiting.sumOf { it.savedBytes ?: 0L },
            style = MaterialTheme.typography.numberLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            pluralStringResource(
                R.plurals.compress_originals_waiting,
                waiting.size,
                NumberFormat.getIntegerInstance().format(waiting.size),
                formatSize(waiting.sumOf { it.savedBytes ?: 0L }),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Spacer(Modifier.height(Spacing.m))
        DestructiveButton(
            text = stringResource(R.string.compress_trash_originals),
            onClick = vm::moveOriginalsToTrash,
            enabled = !state.trashing,
        )
    }
}

/**
 * Trimmed copies: whether the original goes to the trash is asked once per item, because the cut parts go with it.
 * The emphasised answer follows the "originals" setting.
 */
@Composable
private fun DecisionCard(state: CompressUiState, vm: CompressViewModel, modifier: Modifier = Modifier) {
    AppCard(modifier) {
        Text(stringResource(R.string.compress_decision_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(
            stringResource(R.string.compress_decision_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        state.awaitingDecision.forEach { job ->
            Column(Modifier.fillMaxWidth().padding(top = Spacing.m)) {
                Text(job.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.compress_result_done, formatSize(job.originalSizeBytes), formatSize(job.outputSizeBytes ?: 0L), formatSize((job.savedBytes ?: 0L).coerceAtLeast(0L))),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TrimDecisionButtons(
                    trashIsDefault = state.settings.originals == OriginalHandling.TRASH,
                    enabled = !state.trashing,
                    onTrash = { vm.decide(job, moveToTrash = true) },
                    onKeep = { vm.decide(job, moveToTrash = false) },
                )
            }
        }
    }
}

/** "Move original to trash" / "Keep both", the default answer as the filled button. */
@Composable
fun TrimDecisionButtons(trashIsDefault: Boolean, enabled: Boolean, onTrash: () -> Unit, onKeep: () -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth().padding(top = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.End)) {
        if (trashIsDefault) {
            TextButton(onClick = onKeep, enabled = enabled) { Text(stringResource(R.string.trim_decision_keep)) }
            FilledTonalButton(onClick = onTrash, enabled = enabled) { Text(stringResource(R.string.trim_decision_trash)) }
        } else {
            TextButton(onClick = onTrash, enabled = enabled) { Text(stringResource(R.string.trim_decision_trash)) }
            FilledTonalButton(onClick = onKeep, enabled = enabled) { Text(stringResource(R.string.trim_decision_keep)) }
        }
    }
}

private fun LazyListScope.results(state: CompressUiState, vm: CompressViewModel) {
    if (state.savedTotal > 0) {
        item(key = "results-saved") {
            StatCard(
                label = stringResource(R.string.compress_saved_label),
                value = formatSize(state.savedTotal),
                supporting = stringResource(R.string.compress_results_saved, formatSize(state.savedTotal)),
                valueColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().animateItem(),
            )
        }
    }
    item(key = "results-header") {
        SectionHeader(
            stringResource(R.string.compress_results_title),
            action = { TextButton(onClick = vm::clearFinished) { Text(stringResource(R.string.compress_clear_finished)) } },
            modifier = Modifier.animateItem(),
        )
    }
    items(state.finished, key = { "job-${it.id}" }) { job -> ResultRow(job, Modifier.animateItem()) }
}

@Composable
private fun ResultRow(job: CompressJobEntity, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = Spacing.xs)) {
        Text(job.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val tags = listOfNotNull(
            if (job.automatic) stringResource(R.string.compress_auto_label) else null,
            when (job.kind) {
                JobKind.MOTION_STILL -> stringResource(R.string.compress_kind_still)
                JobKind.TRIM -> stringResource(R.string.compress_kind_trim)
                JobKind.COMPRESS -> null
            },
        )
        if (tags.isNotEmpty()) {
            Text(
                tags.joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        val detail = when (job.state) {
            JobState.DONE -> listOfNotNull(
                stringResource(
                    R.string.compress_result_done,
                    formatSize(job.originalSizeBytes),
                    formatSize(job.outputSizeBytes ?: 0L),
                    formatSize((job.savedBytes ?: 0L).coerceAtLeast(0L)),
                ),
                // Only a copy that passed the similarity gate is ever published for this preset.
                if (job.kind == JobKind.COMPRESS && job.mediaType == MediaType.IMAGE && PhotoPreset.fromKey(job.preset).checkedAgainstOriginal) {
                    stringResource(R.string.compress_result_checked)
                } else {
                    null
                },
                if (job.kind == JobKind.TRIM && job.reason == CompressJobEntity.TRIM_REENCODED) stringResource(R.string.compress_result_reencoded) else null,
            ).joinToString(" · ") + " · " + stringResource(
                when (job.originalState) {
                    OriginalState.AWAITING_TRASH -> R.string.compress_original_waiting
                    OriginalState.AWAITING_DECISION -> R.string.compress_original_deciding
                    OriginalState.TRASHED -> R.string.compress_original_trashed
                    else -> R.string.compress_original_kept
                },
            )
            JobState.SKIPPED -> stringResource(R.string.compress_result_skipped, stringResource(skipLabel(job.reason)))
            JobState.FAILED -> stringResource(R.string.compress_result_failed, stringResource(failLabel(job.reason)))
            JobState.CANCELLED -> stringResource(R.string.compress_result_cancelled)
            else -> ""
        }
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = if (job.state == JobState.FAILED) MaterialTheme.appColors.destructive else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PresetsCard(state: CompressUiState, vm: CompressViewModel, modifier: Modifier = Modifier) {
    AppCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(
                stringResource(R.string.compress_presets_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.compress_video_quality), style = MaterialTheme.typography.labelLarge)
            ChipRow(VideoPreset.entries, state.settings.videoPreset, vm::setVideoPreset, { stringResource(videoPresetLabel(it)) })
            Text(stringResource(videoPresetBody(state.settings.videoPreset)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.compress_photo_quality), style = MaterialTheme.typography.labelLarge)
            ChipRow(PhotoPreset.entries, state.settings.photoPreset, vm::setPhotoPreset, { stringResource(photoPresetLabel(it)) })
            Text(stringResource(photoPresetBody(state.settings.photoPreset)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.compress_photo_max), style = MaterialTheme.typography.labelLarge)
            ChipRow(PhotoMaxDimension.entries, state.settings.photoMaxDimension, vm::setPhotoMax, { photoMaxLabel(it) })
            Text(
                stringResource(if (state.settings.originals == OriginalHandling.TRASH) R.string.compress_originals_note_trash else R.string.compress_originals_note_keep),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun LazyListScope.candidates(state: CompressUiState, vm: CompressViewModel) {
    item(key = "tabs") {
        Column(Modifier.animateItem()) {
            state.handedOver?.let { count ->
                Text(
                    pluralStringResource(R.plurals.compress_handed_over, count, NumberFormat.getIntegerInstance().format(count)) +
                        if (state.handedOverDropped > 0) {
                            " " + pluralStringResource(R.plurals.compress_handed_over_dropped, state.handedOverDropped, NumberFormat.getIntegerInstance().format(state.handedOverDropped))
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = Spacing.s),
                )
            }
            PrimaryTabRow(selectedTabIndex = state.tab.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
                Tab(selected = state.tab == CompressTab.VIDEOS, onClick = { vm.setTab(CompressTab.VIDEOS) }, text = {
                    Text(stringResource(R.string.compress_tab_videos, NumberFormat.getIntegerInstance().format(state.videos.size)))
                })
                Tab(selected = state.tab == CompressTab.PHOTOS, onClick = { vm.setTab(CompressTab.PHOTOS) }, text = {
                    Text(stringResource(R.string.compress_tab_photos, NumberFormat.getIntegerInstance().format(state.photos.size)))
                })
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End)) {
                if (state.selected.isNotEmpty()) TextButton(onClick = vm::clearSelection) { Text(stringResource(R.string.review_select_none)) }
                TextButton(onClick = vm::selectAllInTab, enabled = state.candidates.isNotEmpty()) { Text(stringResource(R.string.review_select_all)) }
            }
        }
    }
    if (state.candidates.isEmpty()) {
        item(key = "empty") {
            CenteredMessage(stringResource(R.string.compress_no_candidates), Modifier.animateItem())
        }
    }
    items(state.candidates, key = { "c-${it.item.id}" }) { candidate ->
        CandidateRow(
            candidate,
            selected = candidate.item.id in state.selected,
            onToggle = { vm.toggle(candidate.item.id) },
            modifier = Modifier.animateItem(),
        )
    }
}

/** A candidate: the saving is the headline, size before and after below it. The whole row toggles. */
@Composable
private fun CandidateRow(candidate: Candidate, selected: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val item = candidate.item
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = null, modifier = Modifier.padding(horizontal = Spacing.m))
        AsyncImage(
            model = MediaThumbnail(item.uri),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(56.dp).clip(MaterialTheme.shapes.small),
        )
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f).padding(end = Spacing.s)) {
            Text(item.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.compress_saving, formatSize(candidate.savingBytes)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            val extra = if (item.type == MediaType.VIDEO) {
                listOfNotNull(item.durationMillis?.let { DurationFormat.format(it) }, item.height?.let { h -> item.width?.let { w -> "${minOf(w, h)}p" } })
            } else {
                listOfNotNull(item.width?.let { w -> item.height?.let { h -> "$w×$h" } })
            }
            Text(
                (extra + stringResource(R.string.compress_estimate, formatSize(item.sizeBytes), formatSize(candidate.estimatedBytes))).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@StringRes
fun videoPresetLabel(preset: VideoPreset): Int = when (preset) {
    VideoPreset.BALANCED -> R.string.compress_preset_balanced
    VideoPreset.SMALLER -> R.string.compress_preset_smaller
    VideoPreset.SMALLEST -> R.string.compress_preset_smallest
}

@StringRes
fun videoPresetBody(preset: VideoPreset): Int = when (preset) {
    VideoPreset.BALANCED -> R.string.compress_preset_balanced_body
    VideoPreset.SMALLER -> R.string.compress_preset_smaller_body
    VideoPreset.SMALLEST -> R.string.compress_preset_smallest_body
}

@StringRes
fun photoPresetLabel(preset: PhotoPreset): Int = when (preset) {
    PhotoPreset.LOOKS_IDENTICAL -> R.string.compress_photo_identical
    PhotoPreset.HIGH -> R.string.compress_photo_high
    PhotoPreset.MEDIUM -> R.string.compress_photo_medium
    PhotoPreset.LOW -> R.string.compress_photo_low
}

@StringRes
fun photoPresetBody(preset: PhotoPreset): Int =
    if (preset.checkedAgainstOriginal) R.string.compress_photo_identical_body else R.string.compress_photo_lossy_body

@Composable
fun photoMaxLabel(max: PhotoMaxDimension): String =
    max.pixels?.let { stringResource(R.string.compress_photo_max_px, NumberFormat.getIntegerInstance().format(it)) }
        ?: stringResource(R.string.compress_photo_max_original)

@StringRes
fun skipLabel(reason: String?): Int = when (SkipReason.entries.firstOrNull { it.name == reason }) {
    SkipReason.GONE -> R.string.compress_skip_gone
    SkipReason.CHANGED -> R.string.compress_skip_changed
    SkipReason.UNSUPPORTED_FORMAT -> R.string.compress_skip_format
    SkipReason.ANIMATED -> R.string.compress_skip_animated
    SkipReason.MOTION_PHOTO -> R.string.compress_skip_motion
    SkipReason.HAS_TRANSPARENCY -> R.string.compress_skip_transparency
    SkipReason.ALREADY_SMALL -> R.string.compress_skip_small
    SkipReason.NOT_WORTH_IT -> R.string.compress_skip_not_worth
    SkipReason.RESULT_NOT_SMALLER -> R.string.compress_skip_not_smaller
    SkipReason.UNREADABLE -> R.string.compress_skip_unreadable
    SkipReason.HDR_UNSUPPORTED -> R.string.compress_skip_hdr
    SkipReason.NEEDS_LOCATION_ACCESS -> R.string.compress_skip_location
    SkipReason.FOLDER_NOT_WRITABLE -> R.string.compress_skip_folder
    SkipReason.NOT_IDENTICAL -> R.string.compress_skip_not_identical
    SkipReason.GAIN_MAP -> R.string.compress_skip_gain_map
    SkipReason.COLOR_PROFILE -> R.string.compress_skip_color_profile
    SkipReason.NOT_MOTION_PHOTO -> R.string.compress_skip_not_motion
    SkipReason.MOTION_UNSUPPORTED -> R.string.compress_skip_motion_unsupported
    SkipReason.TRIM_RANGE -> R.string.compress_skip_trim_range
    null -> R.string.compress_fail_unexpected
}

@StringRes
fun failLabel(reason: String?): Int = when (FailReason.entries.firstOrNull { it.name == reason }) {
    FailReason.ENCODER_ERROR -> R.string.compress_fail_encoder
    FailReason.VERIFICATION_FAILED -> R.string.compress_fail_verify
    FailReason.WRITE_FAILED -> R.string.compress_fail_write
    FailReason.INTERRUPTED -> R.string.compress_fail_interrupted
    FailReason.UNEXPECTED, null -> R.string.compress_fail_unexpected
}
