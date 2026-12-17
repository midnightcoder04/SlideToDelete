package app.slidetodelete.feature.smart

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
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
        topBar = {
            TopAppBar(
                title = { Text(stringResource(state.card.titleRes())) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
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
            if (state.visibleKeys.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                        Text(
                            stringResource(R.string.smart_selected_summary, formatItemCount(state.selected.size), formatSize(state.selectedBytes)),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = if (folders) vm::requestRemoveFolders else vm::stageSelected,
                            enabled = !state.busy && state.selected.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(if (folders) R.string.files_remove_folders else R.string.smart_stage_selected))
                        }
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 12.dp),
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
                    )
                }
            }
            if (state.scanned && !state.scanning && state.visibleKeys.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.smart_empty_result),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(24.dp),
                    )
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
                    Text(stringResource(R.string.files_remove_folders_action), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = vm::dismissRemove) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Header(state: FilesCleanupUiState, vm: FilesCleanupViewModel, onPickFolder: () -> Unit, onAllFiles: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val folders = state.card == SmartCard.EMPTY_FOLDERS
        if (folders && state.mode != FileAccessMode.ALL_FILES) {
            FlavorUi.AllFilesPrompt(onAllFiles)
            return@Column
        }
        if (!folders && state.mode == FileAccessMode.NONE) {
            Text(stringResource(R.string.files_no_access_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.files_no_access_body), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.files_picker_limits),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPickFolder) { Text(stringResource(R.string.smart_choose_folder)) }
                if (state.allFilesSupported) FlavorUi.AllFilesPrompt(onAllFiles)
            }
            return@Column
        }
        if (state.scanning) {
            Text(stringResource(R.string.smart_card_scanning), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!folders && state.scannedCount > 0) {
                Text(formatItemCount(state.scannedCount), style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::scan) { Text(stringResource(R.string.files_scan_again)) }
                if (!folders && state.mode == FileAccessMode.FOLDERS) {
                    OutlinedButton(onClick = onPickFolder) { Text(stringResource(R.string.settings_folders_add)) }
                }
            }
        }
        if (folders) {
            Text(stringResource(R.string.files_empty_folders_hint), style = MaterialTheme.typography.bodySmall)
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
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(DOWNLOAD_TABS) { tab ->
                val count = state.tabCounts[tab]
                FilterChip(
                    selected = tab == state.tab,
                    onClick = { vm.setTab(tab) },
                    label = { Text(stringResource(tab.labelRes()) + (count?.let { " ($it)" } ?: "")) },
                )
            }
        }
        if (state.tab == DownloadCategory.OLD) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AgePreset.entries) { preset ->
                    FilterChip(selected = preset == state.agePreset, onClick = { vm.setAgePreset(preset) }, label = { Text(stringResource(preset.labelRes())) })
                }
            }
        }
        Text(
            stringResource(state.tab.hintRes()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.smart_review_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SelectRow(title: String, subtitle: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Checkbox(checked = selected, onCheckedChange = { onClick() }, enabled = enabled)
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
