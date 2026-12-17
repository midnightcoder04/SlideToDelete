package app.slidetodelete.feature.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.LaunchedEffect
import app.slidetodelete.MainActivity
import app.slidetodelete.navigation.AppRoute
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.FolderGrant
import app.slidetodelete.data.compress.CompressionSettings
import app.slidetodelete.data.compress.OriginalHandling
import app.slidetodelete.data.compress.PhotoMaxDimension
import app.slidetodelete.data.compress.PhotoPreset
import app.slidetodelete.data.compress.VideoPreset
import app.slidetodelete.feature.compress.photoMaxLabel
import app.slidetodelete.feature.compress.photoPresetLabel
import app.slidetodelete.feature.compress.videoPresetLabel
import app.slidetodelete.flavor.FlavorUi
import app.slidetodelete.ui.access.rememberFolderPicker
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import java.text.NumberFormat

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onNavigate: (Any) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val resetResult by viewModel.resetResult.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pickFolder = rememberFolderPicker(viewModel::addFolder)
    LifecycleResumeEffect(Unit) {
        viewModel.refreshNotificationPermission()
        onPauseOrDispose { }
    }
    when (resetResult) {
        ResetResult.DONE -> LaunchedEffect(Unit) {
            viewModel.onResetResultShown()
            // A fresh task: every screen state from before the reset is dropped.
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
        ResetResult.BLOCKED_BY_COMPRESSION -> AlertDialog(
            onDismissRequest = viewModel::onResetResultShown,
            title = { Text(stringResource(R.string.settings_reset_all)) },
            text = { Text(stringResource(R.string.settings_reset_blocked)) },
            confirmButton = { TextButton(onClick = viewModel::onResetResultShown) { Text(stringResource(R.string.action_close)) } },
        )
        null -> Unit
    }
    SettingsScreen(
        folders = {
            FolderAccessSection(
                state = state,
                onAdd = pickFolder,
                onRevoke = viewModel::revokeFolder,
                onAllFiles = { FlavorUi.allFilesRoute?.let(onNavigate) },
                onMessageShown = viewModel::onFolderMessageShown,
            )
        },
        state = state,
        onBack = onBack,
        onSkipTrashChange = viewModel::setSkipTrash,
        onConfirmBeforeCommitChange = viewModel::setConfirmBeforeCommit,
        onOpenManageMedia = {
            viewModel.manageMediaIntent()?.let {
                try {
                    context.startActivity(it)
                } catch (_: ActivityNotFoundException) {
                    // Some OEM builds lack the page; the row keeps showing the current state.
                }
            }
        },
        onResetKeeps = viewModel::resetAllKeeps,
        compression = { CompressionSection(state.compression, viewModel::setCompression) },
        extras = {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            AppearanceSection(state.appearance, viewModel::setTheme, viewModel::setDynamicColor)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            RemindersSection(
                settings = state.reminders,
                notificationsAllowed = state.notificationsAllowed,
                onUpdate = viewModel::updateReminders,
                onPermissionResult = viewModel::refreshNotificationPermission,
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            AboutSection(
                onNavigateLicenses = { onNavigate(AppRoute.Licenses) },
                onShowIntro = { onNavigate(AppRoute.Intro) },
                onStats = { onNavigate(AppRoute.Stats) },
            )
            ResetSection(onReset = viewModel::resetAllData)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    folders: @Composable () -> Unit,
    state: SettingsUiState,
    onBack: () -> Unit,
    onSkipTrashChange: (Boolean) -> Unit,
    onConfirmBeforeCommitChange: (Boolean) -> Unit,
    onOpenManageMedia: () -> Unit,
    onResetKeeps: () -> Unit,
    compression: @Composable () -> Unit = {},
    extras: @Composable () -> Unit = {},
) {
    var confirmSkipTrash by rememberSaveable { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.action_settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            SectionTitle(stringResource(R.string.settings_section_deleting))
            SwitchRow(
                title = stringResource(R.string.settings_skip_trash),
                body = stringResource(R.string.settings_skip_trash_body),
                checked = state.deletion.skipTrash,
                warning = state.deletion.skipTrash,
                onCheckedChange = { enabled -> if (enabled) confirmSkipTrash = true else onSkipTrashChange(false) },
            )
            SwitchRow(
                title = stringResource(R.string.settings_confirm_commit),
                body = stringResource(R.string.settings_confirm_commit_body),
                checked = state.deletion.confirmBeforeCommit,
                onCheckedChange = onConfirmBeforeCommitChange,
            )
            if (state.manageMedia != AccessStatus.UNAVAILABLE) {
                val granted = state.manageMedia == AccessStatus.GRANTED
                SettingRow(
                    title = stringResource(R.string.settings_manage_media),
                    body = stringResource(R.string.settings_manage_media_body),
                    trailing = stringResource(if (granted) R.string.settings_manage_media_on else R.string.settings_manage_media_off),
                    onClick = onOpenManageMedia,
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            folders()

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            compression()

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle(stringResource(R.string.settings_section_swipe))
            SettingRow(
                title = stringResource(R.string.settings_reset_keeps),
                body = pluralStringResource(
                    R.plurals.settings_reset_keeps_body,
                    state.keptCount,
                    NumberFormat.getIntegerInstance().format(state.keptCount),
                ),
                trailing = null,
                enabled = state.keptCount > 0,
                onClick = { confirmReset = true },
            )

            extras()

            if (state.totals.itemsRemoved > 0) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    stringResource(
                        R.string.settings_totals,
                        formatItemCount(state.totals.itemsRemoved.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
                        formatSize(state.totals.bytesFreed),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    if (confirmSkipTrash) {
        AlertDialog(
            onDismissRequest = { confirmSkipTrash = false },
            title = { Text(stringResource(R.string.settings_skip_trash_confirm_title)) },
            text = { Text(stringResource(R.string.settings_skip_trash_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSkipTrash = false
                    onSkipTrashChange(true)
                }) { Text(stringResource(R.string.settings_skip_trash_confirm_action), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmSkipTrash = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.settings_reset_keeps_confirm_title)) },
            text = { Text(stringResource(R.string.settings_reset_keeps_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    onResetKeeps()
                }) { Text(stringResource(R.string.action_reset)) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    body: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    warning: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingRow(
    title: String,
    body: String,
    trailing: String?,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            Text(trailing, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Tier 2 folders (list, add, revoke) and, in the `full` flavor only, the Tier 3 row. */
@Composable
private fun FolderAccessSection(
    state: SettingsUiState,
    onAdd: () -> Unit,
    onRevoke: (FolderGrant) -> Unit,
    onAllFiles: () -> Unit,
    onMessageShown: () -> Unit,
) {
    SectionTitle(stringResource(R.string.settings_section_folders))
    Text(
        stringResource(R.string.settings_folders_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    if (state.folders.isEmpty()) {
        Text(
            stringResource(R.string.settings_folders_none),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    state.folders.forEach { grant ->
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(grant.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            val description = stringResource(R.string.settings_folders_revoke_description, grant.label)
            TextButton(onClick = { onRevoke(grant) }, modifier = Modifier.semantics { contentDescription = description }) {
                Text(stringResource(R.string.settings_folders_revoke))
            }
        }
    }
    if (state.folderAddFailed) {
        Text(
            stringResource(R.string.settings_folders_failed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp).clickable(onClick = onMessageShown),
        )
    }
    TextButton(onClick = onAdd, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.settings_folders_add)) }
    Text(
        stringResource(R.string.files_picker_limits),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    if (state.allFiles != AccessStatus.UNAVAILABLE) {
        FlavorUi.AllFilesSettingsRow(state.allFiles, onAllFiles)
    }
}

/** Defaults for new compression batches and what happens to originals. */
@Composable
private fun CompressionSection(settings: CompressionSettings, onChange: ((CompressionSettings) -> CompressionSettings) -> Unit) {
    SectionTitle(stringResource(R.string.settings_section_compression))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.compress_video_quality), style = MaterialTheme.typography.labelLarge)
        SettingsChips(VideoPreset.entries, settings.videoPreset, { stringResource(videoPresetLabel(it)) }) { p -> onChange { it.copy(videoPreset = p) } }
        Text(stringResource(R.string.compress_photo_quality), style = MaterialTheme.typography.labelLarge)
        SettingsChips(PhotoPreset.entries, settings.photoPreset, { stringResource(photoPresetLabel(it)) }) { p -> onChange { it.copy(photoPreset = p) } }
        Text(stringResource(R.string.compress_photo_max), style = MaterialTheme.typography.labelLarge)
        SettingsChips(PhotoMaxDimension.entries, settings.photoMaxDimension, { photoMaxLabel(it) }) { p -> onChange { it.copy(photoMaxDimension = p) } }
    }
    SwitchRow(
        title = stringResource(R.string.settings_compress_trash_originals),
        body = stringResource(R.string.settings_compress_trash_originals_body),
        checked = settings.originals == OriginalHandling.TRASH,
        onCheckedChange = { trash -> onChange { it.copy(originals = if (trash) OriginalHandling.TRASH else OriginalHandling.KEEP_BOTH) } },
    )
}

@Composable
private fun <T> SettingsChips(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { option -> FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) }) }
    }
}
