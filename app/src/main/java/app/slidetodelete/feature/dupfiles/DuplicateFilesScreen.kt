package app.slidetodelete.feature.dupfiles

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.dupfiles.DupMember
import app.slidetodelete.data.dupfiles.DupPhase
import app.slidetodelete.data.dupfiles.DuplicateFileGroup
import app.slidetodelete.data.dupfiles.DuplicateFileRules
import app.slidetodelete.data.files.FileAccessMode
import app.slidetodelete.flavor.FlavorUi
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.access.rememberFolderPicker
import app.slidetodelete.ui.components.AccessPrompt
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.CenteredMessage
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
fun DuplicateFilesRoute(onBack: () -> Unit, onNavigate: (Any) -> Unit, viewModel: DuplicateFilesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onResume()
        onPauseOrDispose { }
    }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val navigate by rememberUpdatedState(onNavigate)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is DupFilesEvent.Staged -> {
                    val nf = NumberFormat.getIntegerInstance()
                    val result = snackbar.showSnackbar(
                        resources.getQuantityString(R.plurals.smart_staged_done, event.count, nf.format(event.count)),
                        actionLabel = resources.getString(R.string.smart_go_review),
                    )
                    if (result == SnackbarResult.ActionPerformed) navigate(AppRoute.Review)
                }
                DupFilesEvent.OpenMoves -> navigate(AppRoute.Moves())
            }
        }
    }
    val pickFolder = rememberFolderPicker(viewModel::onFolderPicked)
    DuplicateFilesScreen(state, snackbar, onBack, viewModel, pickFolder) { FlavorUi.allFilesRoute?.let(onNavigate) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DuplicateFilesScreen(
    state: DuplicateFilesUiState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    vm: DuplicateFilesViewModel,
    onPickFolder: () -> Unit,
    onAllFiles: () -> Unit,
) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.smart_duplicate_files_title),
                onBack = onBack,
                actions = {
                    if (state.extraCount > 0) {
                        val all = state.selected.size == state.extraCount
                        TextButton(onClick = if (all) vm::clearSelection else vm::selectAllExtras, enabled = !state.busy) {
                            Text(stringResource(if (all) R.string.review_select_none else R.string.dupfiles_select_all_extras))
                        }
                    }
                },
            )
        },
        bottomBar = {
            AnimatedVisibility(visible = state.selected.isNotEmpty(), enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                BottomActionBar {
                    Text(
                        stringResource(R.string.smart_selected_summary, formatItemCount(state.selected.size), formatSize(state.selectedBytes)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        stringResource(R.string.smart_review_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = vm::moveSelected, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.move_action_move_instead))
                    }
                    DestructiveButton(
                        text = stringResource(R.string.smart_stage_selected),
                        onClick = vm::stageSelected,
                        enabled = !state.busy,
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            item(key = "header") { Header(state, vm, onPickFolder, onAllFiles) }
            items(state.groups, key = { it.hash + ":" + it.sizeBytes }) { group ->
                GroupCard(group, state, vm, Modifier.animateItem())
            }
            if (state.scanned && !state.scan.running && state.groups.isEmpty()) {
                item(key = "empty") { CenteredMessage(stringResource(R.string.dupfiles_none), Modifier.animateItem()) }
            }
        }
    }
}

@Composable
private fun Header(state: DuplicateFilesUiState, vm: DuplicateFilesViewModel, onPickFolder: () -> Unit, onAllFiles: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        if (state.mode == FileAccessMode.NONE) {
            AccessPrompt(
                title = stringResource(R.string.dupfiles_access_title),
                body = stringResource(R.string.dupfiles_access_body) + "\n\n" + stringResource(R.string.files_picker_limits),
                actionLabel = stringResource(R.string.smart_choose_folder),
                onAction = onPickFolder,
                icon = R.drawable.ic_folder,
            )
            if (state.allFilesSupported) FlavorUi.AllFilesPrompt(onAllFiles)
            return@Column
        }
        Text(
            stringResource(
                if (state.mode == FileAccessMode.ALL_FILES) R.string.dupfiles_scope_all else R.string.dupfiles_scope_folders,
                formatSize(DuplicateFileRules.MIN_BYTES),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val scan = state.scan
        if (scan.running) {
            Text(
                when (scan.phase) {
                    DupPhase.LISTING -> stringResource(R.string.dupfiles_listing, formatItemCount(scan.done))
                    DupPhase.HASHING -> stringResource(R.string.dupfiles_hashing, formatItemCount(scan.done), formatItemCount(scan.total))
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (scan.phase == DupPhase.HASHING && scan.total > 0) {
                LinearProgressIndicator(progress = { scan.done.toFloat() / scan.total }, modifier = Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
            }
            OutlinedButton(onClick = vm::cancelScan) { Text(stringResource(R.string.action_cancel)) }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                OutlinedButton(onClick = vm::scan) { Text(stringResource(R.string.files_scan_again)) }
                if (state.mode == FileAccessMode.FOLDERS) OutlinedButton(onClick = onPickFolder) { Text(stringResource(R.string.settings_folders_add)) }
            }
        }
        val result = scan.result?.takeIf { it.mode == state.mode }
        if (result != null && state.groups.isNotEmpty()) {
            Text(
                stringResource(R.string.dupfiles_reclaimable, formatItemCount(state.extraCount), formatSize(state.reclaimable)),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (result?.truncated == true) Text(stringResource(R.string.files_truncated), style = MaterialTheme.typography.bodySmall)
        if (result != null && result.mediaUnchecked > 0) {
            Text(
                pluralStringResource(R.plurals.dupfiles_media_unchecked, result.mediaUnchecked, NumberFormat.getIntegerInstance().format(result.mediaUnchecked)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(R.string.dupfiles_keeper_rule),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GroupCard(group: DuplicateFileGroup, state: DuplicateFilesUiState, vm: DuplicateFilesViewModel, modifier: Modifier = Modifier) {
    val keeper = state.keeperOf(group)
    AppCard(modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = Spacing.s)) {
        SectionHeader(
            text = pluralStringResource(R.plurals.dupfiles_group_title, group.members.size, NumberFormat.getIntegerInstance().format(group.members.size), formatSize(group.sizeBytes)),
            supporting = stringResource(R.string.dupfiles_group_reclaim, formatSize(group.reclaimable(keeper))),
            modifier = Modifier.padding(horizontal = Spacing.l),
            action = {
                if (group.extras(keeper).isNotEmpty()) TextButton(onClick = { vm.selectExtras(group) }) { Text(stringResource(R.string.dupfiles_select_extras)) }
            },
        )
        group.members.forEach { member ->
            MemberRow(member, isKeeper = member.key == keeper && !group.hasLibraryCopy, selected = member.key in state.selected, enabled = !state.busy, onToggle = { vm.toggle(member.key) }, onKeep = { vm.setKeeper(group, member.key) })
        }
    }
}

@Composable
private fun MemberRow(member: DupMember, isKeeper: Boolean, selected: Boolean, enabled: Boolean, onToggle: () -> Unit, onKeep: () -> Unit) {
    val date = member.modifiedMillis.takeIf { it > 0 }?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) }
    val selectable = !member.inLibrary && !isKeeper
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (selectable) Modifier.toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() }) else Modifier)
            .background(if (selected) MaterialTheme.appColors.destructiveContainer.copy(alpha = 0.35f) else Color.Transparent)
            .padding(horizontal = Spacing.l, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(member.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(member.folder.ifEmpty { null }, date).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                member.inLibrary -> Text(stringResource(R.string.dupfiles_in_library), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                isKeeper -> Text(stringResource(R.string.dupfiles_kept), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                else -> TextButton(onClick = onKeep, enabled = enabled) { Text(stringResource(R.string.dupfiles_keep_this)) }
            }
        }
        Spacer(Modifier.width(Spacing.s))
        if (selectable) {
            Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
        } else {
            RadioButton(selected = true, onClick = null, enabled = false, modifier = Modifier.padding(end = 0.dp))
        }
    }
}
