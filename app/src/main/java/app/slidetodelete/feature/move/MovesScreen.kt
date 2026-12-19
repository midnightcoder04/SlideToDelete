package app.slidetodelete.feature.move

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.access.MediaPermissions
import app.slidetodelete.data.db.MoveItemEntity
import app.slidetodelete.data.db.MoveKind
import app.slidetodelete.data.db.MoveResult
import app.slidetodelete.data.db.MoveState
import app.slidetodelete.data.delete.RemovalMode
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.move.DestinationInfo
import app.slidetodelete.data.move.DestinationVerdict
import app.slidetodelete.data.move.MoveDestinations
import app.slidetodelete.data.move.MovePauseReason
import app.slidetodelete.data.move.MoveQueueMode
import app.slidetodelete.ui.components.AccessPrompt
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.MessageSnackbarEffect
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.ThumbnailRow
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.delete.MediaRequestEffect
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import java.text.NumberFormat

/** The system folder picker, showing local storage only (EXTRA_LOCAL_ONLY hides cloud drives). */
private class OpenLocalTree : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: Uri?): Intent = MoveDestinations.pickerIntent(super.createIntent(context, input))
}

/** Opens the destination picker; [onPicked] gets the tree URI (nothing when the user backs out). */
@Composable
fun rememberDestinationPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val latest by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(OpenLocalTree()) { uri -> if (uri != null) latest(uri) }
    return remember(launcher) {
        {
            try {
                launcher.launch(null)
            } catch (_: ActivityNotFoundException) {
                // No documents UI: nothing to pick.
            }
        }
    }
}

@Composable
fun MovesRoute(onBack: () -> Unit, viewModel: MovesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    MediaRequestEffect(state.removal.request, viewModel::onRequestLaunched, viewModel::onRequestResult)
    val pick = rememberDestinationPicker(viewModel::onDestinationPicked)
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.onOriginalAccessResult() }
    MovesScreen(
        state = state,
        onBack = onBack,
        onPickDestination = pick,
        onAllowLocation = { locationLauncher.launch(MediaPermissions.ACCESS_MEDIA_LOCATION) },
        vm = viewModel,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MovesScreen(
    state: MovesUiState,
    onBack: () -> Unit,
    onPickDestination: () -> Unit,
    onAllowLocation: () -> Unit,
    vm: MovesViewModel,
) {
    val snackbar = remember { SnackbarHostState() }
    val nf = NumberFormat.getIntegerInstance()
    val verdictText = state.destinationVerdict?.let { verdictText(it) }
    MessageSnackbarEffect(verdictText, snackbar, vm::onVerdictShown)
    val protectedText = state.protectedSkipped.takeIf { it > 0 }?.let {
        pluralStringResource(R.plurals.move_protected_skipped, it, nf.format(it))
    }
    MessageSnackbarEffect(protectedText, snackbar, vm::onProtectedShown)
    val removalText = state.removal.message?.let { removalMessageText(it) }
    MessageSnackbarEffect(removalText, snackbar, vm::onRemovalMessageShown)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.move_title), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            item(key = "destination") { DestinationCard(state.destination, state.loaded, onPickDestination, Modifier.animateItem()) }
            if (state.drafts.isNotEmpty()) {
                item(key = "draft") { DraftCard(state, onAllowLocation, vm, Modifier.animateItem()) }
            }
            if (state.awaiting.count > 0) {
                item(key = "awaiting") { AwaitingCard(state, vm, Modifier.animateItem()) }
            }
            if (state.queue.isNotEmpty()) {
                item(key = "queue") { QueueCard(state, vm, Modifier.animateItem()) }
                items(state.queue, key = { it.id }) { item -> MoveRow(item, state, Modifier.animateItem()) }
            }
            if (state.loaded && state.drafts.isEmpty() && state.queue.isEmpty()) {
                item(key = "hint") {
                    Text(
                        stringResource(R.string.move_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun DestinationCard(destination: DestinationInfo?, loaded: Boolean, onPick: () -> Unit, modifier: Modifier = Modifier) {
    AppCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(stringResource(R.string.move_destination_title), style = MaterialTheme.typography.titleMedium)
            if (destination == null) {
                if (loaded) {
                    Text(stringResource(R.string.move_destination_none), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onPick, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.move_destination_choose), textAlign = TextAlign.Center)
                    }
                }
            } else {
                Text(
                    if (destination.folder.isEmpty()) destination.volumeName else "${destination.volumeName} › ${destination.folder}",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    destination.freeBytes?.let { stringResource(R.string.move_destination_free, formatSize(it)) }
                        ?: stringResource(R.string.move_destination_free_unknown),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!destination.available) {
                    Text(
                        stringResource(R.string.move_destination_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    stringResource(R.string.move_destination_layout),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onPick) { Text(stringResource(R.string.move_destination_change)) }
            }
        }
    }
}

@Composable
private fun DraftCard(state: MovesUiState, onAllowLocation: () -> Unit, vm: MovesViewModel, modifier: Modifier = Modifier) {
    val total = state.draftTotal
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionHeader(
            stringResource(R.string.move_draft_title),
            supporting = stringResource(R.string.home_folder_details, formatItemCount(total.count), formatSize(total.bytes)),
        )
        if (state.draftHasPhotosOrVideos && !state.originalAccess) {
            AccessPrompt(
                title = stringResource(R.string.move_location_title),
                body = stringResource(R.string.move_location_body),
                actionLabel = stringResource(R.string.move_location_allow),
                onAction = onAllowLocation,
                icon = R.drawable.ic_info,
            )
        }
        AppCard {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Text(stringResource(R.string.move_draft_steps), style = MaterialTheme.typography.bodyMedium)
                val hasMedia = state.drafts.any { it.kind == MoveKind.MEDIA }
                val hasFiles = state.drafts.any { it.kind == MoveKind.FILE }
                Text(
                    phoneCopyText(state.removalMode, hasMedia, hasFiles),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.removalMode == RemovalMode.DELETE_PERMANENTLY) MaterialTheme.appColors.destructive else MaterialTheme.colorScheme.onSurface,
                )
                if (!state.draftFits) {
                    Text(stringResource(R.string.move_draft_too_big), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                state.drafts.take(PREVIEW).forEach { item ->
                    Text(
                        "${item.displayName} · ${formatSize(item.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.drafts.size > PREVIEW) {
                    val more = state.drafts.size - PREVIEW
                    Text(
                        pluralStringResource(R.plurals.move_draft_more, more, NumberFormat.getIntegerInstance().format(more)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val ready = state.destination?.available == true
        Button(onClick = vm::confirm, enabled = ready, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.move_draft_start, formatItemCount(total.count), formatSize(total.bytes)), textAlign = TextAlign.Center)
        }
        TextButton(onClick = vm::discardDrafts) { Text(stringResource(R.string.move_draft_discard)) }
    }
}

@Composable
private fun phoneCopyText(mode: RemovalMode, hasMedia: Boolean, hasFiles: Boolean): String = when {
    mode == RemovalMode.DELETE_PERMANENTLY -> stringResource(R.string.move_phone_copy_delete)
    hasMedia && hasFiles -> stringResource(R.string.move_phone_copy_trash_mixed)
    hasFiles -> stringResource(R.string.move_phone_copy_trash_files)
    else -> stringResource(R.string.move_phone_copy_trash_media)
}

@Composable
private fun AwaitingCard(state: MovesUiState, vm: MovesViewModel, modifier: Modifier = Modifier) {
    val awaiting = state.awaiting
    val nf = NumberFormat.getIntegerInstance()
    AppCard(modifier, containerColor = MaterialTheme.colorScheme.secondaryContainer) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(
                pluralStringResource(R.plurals.move_awaiting_title, awaiting.count, nf.format(awaiting.count), formatSize(awaiting.bytes)),
                style = MaterialTheme.typography.titleMedium,
            )
            val permanent = state.queue.any { it.state == MoveState.AWAITING_REMOVAL && it.removal == RemovalMode.DELETE_PERMANENTLY }
            Text(
                stringResource(if (permanent) R.string.move_awaiting_body_delete else R.string.move_awaiting_body_trash),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (state.removal.working) LinearProgressIndicator(Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
            DestructiveButton(
                text = stringResource(R.string.move_awaiting_remove, formatSize(awaiting.bytes)),
                onClick = vm::removePhoneCopies,
                enabled = !state.removal.working,
            )
            TextButton(onClick = vm::keepPhoneCopies, enabled = !state.removal.working) { Text(stringResource(R.string.move_awaiting_keep)) }
        }
    }
}

@Composable
private fun QueueCard(state: MovesUiState, vm: MovesViewModel, modifier: Modifier = Modifier) {
    val running = state.progress.running
    val waiting = state.waiting
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionHeader(stringResource(R.string.move_queue_title))
        val statusText = when {
            running -> stringResource(R.string.move_status_running)
            waiting.count == 0 -> stringResource(R.string.move_status_idle)
            state.status.mode == MoveQueueMode.CANCELLING -> stringResource(R.string.move_status_cancelling)
            else -> when (state.status.pauseReason) {
                MovePauseReason.NO_SPACE -> stringResource(R.string.move_paused_no_space)
                MovePauseReason.DESTINATION_UNAVAILABLE -> stringResource(R.string.move_paused_unavailable)
                MovePauseReason.NO_DESTINATION -> stringResource(R.string.move_paused_no_destination)
                MovePauseReason.USER, null -> stringResource(R.string.move_paused_user)
            }
        }
        Text(statusText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (running) {
            val fraction = state.progress.fraction
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
            }
        }
        Text(
            stringResource(
                R.string.move_totals,
                formatItemCount(state.moved.count),
                formatSize(state.moved.bytes),
                formatItemCount(waiting.count),
                formatSize(waiting.bytes),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (running) {
                OutlinedButton(onClick = vm::pause) { Text(stringResource(R.string.compress_action_pause)) }
            } else if (waiting.count > 0) {
                Button(onClick = vm::resume, enabled = state.destination?.available == true) { Text(stringResource(R.string.move_action_resume)) }
            }
            if (waiting.count > 0) OutlinedButton(onClick = vm::cancel) { Text(stringResource(R.string.action_cancel)) }
            if (state.failed.count > 0 && !running) OutlinedButton(onClick = vm::retryFailed) { Text(stringResource(R.string.move_action_retry)) }
            if (state.finished > 0) TextButton(onClick = vm::clearFinished) { Text(stringResource(R.string.move_action_clear)) }
        }
    }
}

@Composable
private fun MoveRow(item: MoveItemEntity, state: MovesUiState, modifier: Modifier = Modifier) {
    val copying = item.state == MoveState.COPYING && state.progress.itemId == item.id
    ThumbnailRow(
        title = item.displayName,
        modifier = modifier,
        model = if (item.kind == MoveKind.MEDIA && item.mediaType != MediaType.AUDIO) app.slidetodelete.ui.components.MediaThumbnail(item.sourceLocation) else null,
        placeholderIcon = if (item.kind == MoveKind.MEDIA && item.mediaType == MediaType.AUDIO) R.drawable.ic_music_note else R.drawable.ic_drive_file_move,
        placeholderUnderModel = true,
        subtitle = formatSize(item.sizeBytes) + " · " + stateText(item),
        supporting = if (copying) state.progress.fraction?.let { "${(it * 100).toInt()} %" } else null,
    )
}

@Composable
private fun stateText(item: MoveItemEntity): String = when (item.state) {
    MoveState.DRAFT -> stringResource(R.string.move_state_draft)
    MoveState.QUEUED -> stringResource(R.string.move_state_queued)
    MoveState.COPYING -> stringResource(R.string.move_state_copying)
    MoveState.AWAITING_REMOVAL -> stringResource(R.string.move_state_awaiting)
    MoveState.DONE -> stringResource(if (item.result == MoveResult.ALREADY_THERE) R.string.move_state_done_existing else R.string.move_state_done)
    MoveState.COPIED_KEPT -> stringResource(R.string.move_state_kept) + resultSuffix(item.result)
    MoveState.FAILED -> stringResource(R.string.move_state_failed) + resultSuffix(item.result)
    MoveState.CANCELLED -> stringResource(R.string.move_state_cancelled)
}

@Composable
private fun resultSuffix(result: MoveResult?): String {
    val res = when (result) {
        MoveResult.SAME_VOLUME -> R.string.move_result_same_volume
        MoveResult.SOURCE_CHANGED -> R.string.move_result_source_changed
        MoveResult.SOURCE_UNREADABLE -> R.string.move_result_unreadable
        MoveResult.HASH_MISMATCH -> R.string.move_result_hash_mismatch
        MoveResult.SHORT_WRITE -> R.string.move_result_short_write
        MoveResult.COPY_FAILED -> R.string.move_result_copy_failed
        MoveResult.PROTECTED -> R.string.move_result_protected
        MoveResult.COPY_MISSING -> R.string.move_result_copy_missing
        MoveResult.REMOVE_FAILED -> R.string.move_result_remove_failed
        MoveResult.COPIED, MoveResult.ALREADY_THERE, MoveResult.RENAMED, null -> return ""
    }
    return " · " + stringResource(res)
}

@Composable
private fun verdictText(verdict: DestinationVerdict): String = stringResource(
    when (verdict) {
        DestinationVerdict.OK -> R.string.move_destination_ok
        DestinationVerdict.NOT_LOCAL_STORAGE -> R.string.move_destination_not_local
        DestinationVerdict.PHONE_STORAGE -> R.string.move_destination_phone
        DestinationVerdict.NOT_MOUNTED -> R.string.move_destination_not_mounted
    },
)

@Composable
private fun removalMessageText(message: RemovalMessage): String = when (message) {
    is RemovalMessage.Removed -> pluralStringResource(
        if (message.mode == RemovalMode.TRASH) R.plurals.move_removed_trash else R.plurals.move_removed_delete,
        message.count,
        NumberFormat.getIntegerInstance().format(message.count),
        formatSize(message.bytes),
    )
    RemovalMessage.Cancelled -> stringResource(R.string.move_removal_cancelled)
    RemovalMessage.Nothing -> stringResource(R.string.move_removal_nothing)
    RemovalMessage.DestinationUnavailable -> stringResource(R.string.move_removal_unavailable)
}

private const val PREVIEW = 5
