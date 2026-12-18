package app.slidetodelete.feature.compress

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.compress.Candidate
import app.slidetodelete.data.compress.FailReason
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
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.delete.MediaRequestEffect
import app.slidetodelete.util.DurationFormat
import coil3.compose.AsyncImage
import app.slidetodelete.ui.components.MediaThumbnail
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
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feature_compress_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        bottomBar = {
            if (state.selected.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                        Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(R.string.compress_start, formatItemCount(state.selectedCandidates.size), formatSize(state.selectedSaving)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (state.loading) {
            Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.needsOriginalAccess) item(key = "access") { WarningCard(stringResource(R.string.compress_needs_location)) }
            if (state.queueActive || state.queueMode == QueueMode.PAUSED || state.queueMode == QueueMode.LOW_SPACE) {
                item(key = "queue") { QueueCard(state, vm) }
            }
            if (state.awaitingTrash.isNotEmpty()) item(key = "originals") { OriginalsCard(state, vm) }
            if (state.finished.isNotEmpty()) results(state, vm)
            item(key = "presets") { PresetsCard(state, vm) }
            candidates(state, vm)
        }
    }
}

@Composable
private fun WarningCard(text: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun QueueCard(state: CompressUiState, vm: CompressViewModel) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.compress_queue_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val running = state.running
            when {
                running != null -> {
                    Text(running.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val fraction = state.progress.fraction.takeIf { state.progress.jobId == running.id }
                    if (fraction != null) {
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    }
                }
                state.queueMode == QueueMode.PAUSED -> Text(stringResource(R.string.compress_queue_paused), style = MaterialTheme.typography.bodyMedium)
                state.queueMode == QueueMode.LOW_SPACE -> Text(
                    stringResource(R.string.compress_queue_low_space),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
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
            Text(
                stringResource(R.string.compress_queue_safety),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = vm::cancel, enabled = state.queueActive) { Text(stringResource(R.string.action_cancel)) }
                val paused = state.queueMode == QueueMode.PAUSED || state.queueMode == QueueMode.LOW_SPACE
                if (paused) {
                    TextButton(onClick = vm::resume, enabled = state.queued > 0) { Text(stringResource(R.string.compress_action_resume)) }
                } else {
                    TextButton(onClick = vm::pause, enabled = state.queueActive) { Text(stringResource(R.string.compress_action_pause)) }
                }
            }
        }
    }
}

@Composable
private fun OriginalsCard(state: CompressUiState, vm: CompressViewModel) {
    val waiting = state.awaitingTrash
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(
                pluralStringResource(
                    R.plurals.compress_originals_waiting,
                    waiting.size,
                    NumberFormat.getIntegerInstance().format(waiting.size),
                    formatSize(waiting.sumOf { it.savedBytes ?: 0L }),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = vm::moveOriginalsToTrash, enabled = !state.trashing, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.compress_trash_originals))
            }
        }
    }
}

private fun LazyListScope.results(state: CompressUiState, vm: CompressViewModel) {
    item(key = "results-header") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.compress_results_title), style = MaterialTheme.typography.titleMedium)
                if (state.savedTotal > 0) {
                    Text(
                        stringResource(R.string.compress_results_saved, formatSize(state.savedTotal)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = vm::clearFinished) { Text(stringResource(R.string.compress_clear_finished)) }
        }
    }
    items(state.finished, key = { "job-${it.id}" }) { job -> ResultRow(job) }
}

@Composable
private fun ResultRow(job: CompressJobEntity) {
    Column(Modifier.fillMaxWidth()) {
        Text(job.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val detail = when (job.state) {
            JobState.DONE -> stringResource(
                R.string.compress_result_done,
                formatSize(job.originalSizeBytes),
                formatSize(job.outputSizeBytes ?: 0L),
                formatSize(job.savedBytes ?: 0L),
            ) + " · " + stringResource(
                when (job.originalState) {
                    OriginalState.AWAITING_TRASH -> R.string.compress_original_waiting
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
            color = if (job.state == JobState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PresetsCard(state: CompressUiState, vm: CompressViewModel) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.compress_presets_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.compress_video_quality), style = MaterialTheme.typography.labelLarge)
            ChipRow(VideoPreset.entries, { it == state.settings.videoPreset }, { stringResource(videoPresetLabel(it)) }, vm::setVideoPreset)
            Text(stringResource(videoPresetBody(state.settings.videoPreset)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.compress_photo_quality), style = MaterialTheme.typography.labelLarge)
            ChipRow(PhotoPreset.entries, { it == state.settings.photoPreset }, { stringResource(photoPresetLabel(it)) }, vm::setPhotoPreset)
            Text(stringResource(R.string.compress_photo_max), style = MaterialTheme.typography.labelLarge)
            ChipRow(PhotoMaxDimension.entries, { it == state.settings.photoMaxDimension }, { photoMaxLabel(it) }, vm::setPhotoMax)
            Text(
                stringResource(if (state.settings.originals == OriginalHandling.TRASH) R.string.compress_originals_note_trash else R.string.compress_originals_note_keep),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: (T) -> Boolean, label: @Composable (T) -> String, onClick: (T) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { option -> FilterChip(selected = selected(option), onClick = { onClick(option) }, label = { Text(label(option)) }) }
    }
}

private fun LazyListScope.candidates(state: CompressUiState, vm: CompressViewModel) {
    item(key = "tabs") {
        Column {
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
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            PrimaryTabRow(selectedTabIndex = state.tab.ordinal) {
                Tab(selected = state.tab == CompressTab.VIDEOS, onClick = { vm.setTab(CompressTab.VIDEOS) }, text = {
                    Text(stringResource(R.string.compress_tab_videos, NumberFormat.getIntegerInstance().format(state.videos.size)))
                })
                Tab(selected = state.tab == CompressTab.PHOTOS, onClick = { vm.setTab(CompressTab.PHOTOS) }, text = {
                    Text(stringResource(R.string.compress_tab_photos, NumberFormat.getIntegerInstance().format(state.photos.size)))
                })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (state.selected.isNotEmpty()) TextButton(onClick = vm::clearSelection) { Text(stringResource(R.string.review_select_none)) }
                TextButton(onClick = vm::selectAllInTab, enabled = state.candidates.isNotEmpty()) { Text(stringResource(R.string.review_select_all)) }
            }
        }
    }
    if (state.candidates.isEmpty()) {
        item(key = "empty") {
            Text(
                stringResource(R.string.compress_no_candidates),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
    }
    items(state.candidates, key = { "c-${it.item.id}" }) { candidate ->
        CandidateRow(candidate, selected = candidate.item.id in state.selected, onToggle = { vm.toggle(candidate.item.id) })
    }
}

@Composable
private fun CandidateRow(candidate: Candidate, selected: Boolean, onToggle: () -> Unit) {
    val item = candidate.item
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggle).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        AsyncImage(
            model = MediaThumbnail(item.uri),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        Text(
            stringResource(R.string.compress_saving, formatSize(candidate.savingBytes)),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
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
    PhotoPreset.HIGH -> R.string.compress_photo_high
    PhotoPreset.MEDIUM -> R.string.compress_photo_medium
    PhotoPreset.LOW -> R.string.compress_photo_low
}

@Composable
fun photoMaxLabel(max: PhotoMaxDimension): String =
    max.pixels?.let { stringResource(R.string.compress_photo_max_px, NumberFormat.getIntegerInstance().format(it)) }
        ?: stringResource(R.string.compress_photo_max_original)

@StringRes
private fun skipLabel(reason: String?): Int = when (SkipReason.entries.firstOrNull { it.name == reason }) {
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
    null -> R.string.compress_fail_unexpected
}

@StringRes
private fun failLabel(reason: String?): Int = when (FailReason.entries.firstOrNull { it.name == reason }) {
    FailReason.ENCODER_ERROR -> R.string.compress_fail_encoder
    FailReason.VERIFICATION_FAILED -> R.string.compress_fail_verify
    FailReason.WRITE_FAILED -> R.string.compress_fail_write
    FailReason.INTERRUPTED -> R.string.compress_fail_interrupted
    FailReason.UNEXPECTED, null -> R.string.compress_fail_unexpected
}
