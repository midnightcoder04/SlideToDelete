package app.slidetodelete.feature.smart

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import app.slidetodelete.data.files.DownloadCategory
import app.slidetodelete.data.files.FileAccessMode
import app.slidetodelete.data.smart.AgePreset
import app.slidetodelete.data.smart.SmartCard
import app.slidetodelete.flavor.FlavorUi
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.access.rememberFolderPicker
import app.slidetodelete.ui.components.AccessPrompt
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.CenteredMessage
import app.slidetodelete.ui.components.ChipRow
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import java.text.NumberFormat

@Composable
fun FilesCleanupRoute(
    onBack: () -> Unit,
    onNavigate: (Any) -> Unit,
    viewModel: FilesCleanupViewModel = hiltViewModel(),
) {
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
            val nf = NumberFormat.getIntegerInstance()
            when (event) {
                is FilesEvent.Staged -> {
                    val result = snackbar.showSnackbar(
                        resources.getQuantityString(R.plurals.smart_staged_done, event.count, nf.format(event.count)),
                        actionLabel = resources.getString(R.string.smart_go_review),
                    )
                    if (result == SnackbarResult.ActionPerformed) navigate(AppRoute.Review)
                }
                FilesEvent.OpenMoves -> navigate(AppRoute.Moves())
                is FilesEvent.FoldersRemoved ->
                    snackbar.showSnackbar(resources.getQuantityString(R.plurals.files_removed_folders, event.count, nf.format(event.count)))
            }
        }
    }
    val pickFolder = rememberFolderPicker(viewModel::onFolderPicked)
    FilesCleanupScreen(
        state = state,
        snackbar = snackbar,
        onBack = onBack,
        vm = viewModel,
        onPickFolder = pickFolder,
        onAllFiles = { FlavorUi.allFilesRoute?.let(onNavigate) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilesCleanupScreen(
    state: FilesCleanupUiState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    vm: FilesCleanupViewModel,
    onPickFolder: () -> Unit,
    onAllFiles: () -> Unit,
) {
    val folders = state.card == SmartCard.EMPTY_FOLDERS
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                title = stringResource(state.card.titleRes()),
                onBack = onBack,
                actions = {
                    if (state.visibleKeys.isNotEmpty()) {
                        val all = state.selected.size == state.visibleKeys.size
                        TextButton(onClick = if (all) vm::clearSelection else vm::selectAll, enabled = !state.busy) {
                            Text(stringResource(if (all) R.string.review_select_none else R.string.review_select_all))
                        }
                    }
                },
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = state.visibleKeys.isNotEmpty(),
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                BottomActionBar {
                    Text(
                        stringResource(R.string.smart_selected_summary, formatItemCount(state.selected.size), formatSize(state.selectedBytes)),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        stringResource(if (folders) R.string.files_remove_folders_note else R.string.smart_review_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!folders) {
                        OutlinedButton(onClick = vm::moveSelected, enabled = !state.busy && state.selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.move_action_move_instead))
                        }
                    }
                    DestructiveButton(
                        text = stringResource(if (folders) R.string.files_remove_folders else R.string.smart_stage_selected),
                        onClick = if (folders) vm::requestRemoveFolders else vm::stageSelected,
                        enabled = !state.busy && state.selected.isNotEmpty(),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = listPadding(padding, horizontal = 0.dp, top = 0.dp, bottom = Spacing.m),
        ) {
            item(key = "header") { Header(state, vm, onPickFolder, onAllFiles) }
            if (folders) {
                items(state.folders, key = { it.path }) { dir ->
                    SelectRow(
                        title = dir.name,
                        subtitle = dir.parent.orEmpty(),
                        selected = dir.path in state.selected,
                        enabled = !state.busy,
                        onClick = { vm.toggle(dir.path) },
                        modifier = Modifier.animateItem(),
                    )
                }
            } else {
                items(state.rows, key = { it.entry.location }) { row ->
                    SelectRow(
                        title = row.entry.name,
                        subtitle = listOfNotNull(
                            formatSize(row.entry.sizeBytes),
                            row.copyOf?.let { stringResource(R.string.files_copy_of, it) },
                            row.entry.folder,
                        ).joinToString(" · "),
                        selected = row.entry.location in state.selected,
                        enabled = !state.busy,
                        onClick = { vm.toggle(row.entry.location) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            if (state.scanned && !state.scanning && state.visibleKeys.isEmpty()) {
                item(key = "empty") {
                    CenteredMessage(stringResource(R.string.smart_empty_result), Modifier.animateItem())
                }
            }
        }
    }

    if (state.confirmRemove) {
        val count = state.selected.size
        AlertDialog(
            onDismissRequest = vm::dismissRemove,
            title = { Text(pluralStringResource(R.plurals.files_remove_folders_title, count, NumberFormat.getIntegerInstance().format(count))) },
            text = { Text(stringResource(R.string.files_remove_folders_body)) },
            confirmButton = {
                TextButton(onClick = vm::confirmRemoveFolders) {
                    Text(stringResource(R.string.files_remove_folders_action), color = MaterialTheme.appColors.destructive)
                }
            },
            dismissButton = { TextButton(onClick = vm::dismissRemove) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Header(state: FilesCleanupUiState, vm: FilesCleanupViewModel, onPickFolder: () -> Unit, onAllFiles: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        val folders = state.card == SmartCard.EMPTY_FOLDERS
        if (folders && state.mode != FileAccessMode.ALL_FILES) {
            FlavorUi.AllFilesPrompt(onAllFiles)
            return@Column
        }
        if (!folders && state.mode == FileAccessMode.NONE) {
            AccessPrompt(
                title = stringResource(R.string.files_no_access_title),
                body = stringResource(R.string.files_no_access_body) + "\n\n" + stringResource(R.string.files_picker_limits),
                actionLabel = stringResource(R.string.smart_choose_folder),
                onAction = onPickFolder,
                icon = R.drawable.ic_folder,
            )
            if (state.allFilesSupported) FlavorUi.AllFilesPrompt(onAllFiles)
            return@Column
        }
        if (state.scanning) {
            Text(
                stringResource(R.string.smart_card_scanning),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            LinearProgressIndicator(Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
            if (!folders && state.scannedCount > 0) {
                Text(formatItemCount(state.scannedCount), style = MaterialTheme.typography.bodySmall)
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                OutlinedButton(onClick = vm::scan) { Text(stringResource(R.string.files_scan_again)) }
                if (!folders && state.mode == FileAccessMode.FOLDERS) {
                    OutlinedButton(onClick = onPickFolder) { Text(stringResource(R.string.settings_folders_add)) }
                }
            }
        }
        if (folders) {
            Text(
                stringResource(R.string.files_empty_folders_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        if (state.mode == FileAccessMode.FOLDERS) {
            Text(
                stringResource(R.string.files_picker_limits),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.truncated) Text(stringResource(R.string.files_truncated), style = MaterialTheme.typography.bodySmall)
        ChipRow(
            options = DOWNLOAD_TABS,
            selected = state.tab,
            onSelect = vm::setTab,
            label = { tab ->
                val count = state.tabCounts[tab]
                stringResource(tab.labelRes()) + (count?.let { " ($it)" } ?: "")
            },
        )
        if (state.tab == DownloadCategory.OLD) {
            ChipRow(
                options = AgePreset.entries,
                selected = state.agePreset,
                onSelect = vm::setAgePreset,
                label = { stringResource(it.labelRes()) },
            )
        }
        Text(
            stringResource(state.tab.hintRes()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A file or folder with a checkbox; the whole row toggles and reads as one checkbox to TalkBack. */
@Composable
private fun SelectRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() })
            .background(if (selected) MaterialTheme.appColors.destructiveContainer.copy(alpha = 0.35f) else Color.Transparent)
            .padding(horizontal = Spacing.screen, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Spacing.s))
        Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
    }
}

private fun DownloadCategory.labelRes(): Int = when (this) {
    DownloadCategory.APK -> R.string.files_tab_apks
    DownloadCategory.COPY -> R.string.files_tab_copies
    DownloadCategory.LARGE -> R.string.files_tab_large
    DownloadCategory.OLD -> R.string.files_tab_old
}

private fun DownloadCategory.hintRes(): Int = when (this) {
    DownloadCategory.APK -> R.string.files_apk_hint
    DownloadCategory.COPY -> R.string.files_copies_hint
    DownloadCategory.LARGE -> R.string.files_large_hint
    DownloadCategory.OLD -> R.string.files_old_hint
}
