package app.slidetodelete.feature.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.MainActivity
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.FolderGrant
import app.slidetodelete.data.compress.CompressionSettings
import app.slidetodelete.data.compress.OriginalHandling
import app.slidetodelete.data.compress.PhotoMaxDimension
import app.slidetodelete.data.compress.PhotoPreset
import app.slidetodelete.data.compress.VideoPreset
import app.slidetodelete.feature.compress.photoMaxLabel
import app.slidetodelete.feature.compress.photoPresetBody
import app.slidetodelete.feature.compress.photoPresetLabel
import app.slidetodelete.feature.compress.videoPresetLabel
import app.slidetodelete.flavor.FlavorUi
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.access.rememberFolderPicker
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.ChipRow
import app.slidetodelete.ui.components.NavigationRow
import app.slidetodelete.ui.components.SwitchRow
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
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
            item(key = "swipe-actions") { SwipeActionsSection(Modifier.animateItem()) }
            item(key = "auto-shrink") { AutoShrinkSection(Modifier.animateItem()) }
            item(key = "protection") { ProtectionSection(Modifier.animateItem()) }
            item(key = "audio") { AudioSettingsSection(Modifier.animateItem()) }
            item(key = "appearance") {
                AppearanceSection(state.appearance, viewModel::setTheme, viewModel::setDynamicColor, Modifier.animateItem())
            }
            item(key = "reminders") {
                RemindersSection(
                    settings = state.reminders,
                    notificationsAllowed = state.notificationsAllowed,
                    onUpdate = viewModel::updateReminders,
                    onPermissionResult = viewModel::refreshNotificationPermission,
                    modifier = Modifier.animateItem(),
                )
            }
            item(key = "about") {
                AboutSection(
                    onNavigateLicenses = { onNavigate(AppRoute.Licenses) },
                    onNavigatePrivacyPolicy = { onNavigate(AppRoute.PrivacyPolicy) },
                    onShowIntro = { onNavigate(AppRoute.Intro) },
                    onStats = { onNavigate(AppRoute.Stats) },
                    modifier = Modifier.animateItem(),
                    swipeTutorial = { SwipeTutorialRow() },
                )
            }
            item(key = "reset") { ResetSection(onReset = viewModel::resetAllData, modifier = Modifier.animateItem()) }
        },
    )
}

/**
 * Settings as one lazy list of grouped sections (a heading over a tonal card of rows). [folders] and
 * [compression] are whole sections; [extras] adds further section items (appearance, reminders, about, reset).
 */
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
    extras: LazyListScope.() -> Unit = {},
) {
    var confirmSkipTrash by rememberSaveable { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.action_settings), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            item(key = "deleting") {
                SettingsGroup(stringResource(R.string.settings_section_deleting), Modifier.animateItem()) {
                    SwitchRow(
                        title = stringResource(R.string.settings_skip_trash),
                        body = stringResource(R.string.settings_skip_trash_body),
                        checked = state.deletion.skipTrash,
                        onCheckedChange = { enabled -> if (enabled) confirmSkipTrash = true else onSkipTrashChange(false) },
                    )
                    if (state.deletion.skipTrash) {
                        Text(
                            stringResource(R.string.settings_skip_trash_on_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.appColors.destructive,
                            modifier = Modifier.padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.s),
                        )
                    }
                    SwitchRow(
                        title = stringResource(R.string.settings_confirm_commit),
                        body = stringResource(R.string.settings_confirm_commit_body),
                        checked = state.deletion.confirmBeforeCommit,
                        onCheckedChange = onConfirmBeforeCommitChange,
                    )
                    if (state.manageMedia != AccessStatus.UNAVAILABLE) {
                        val granted = state.manageMedia == AccessStatus.GRANTED
                        NavigationRow(
                            title = stringResource(R.string.settings_manage_media),
                            body = stringResource(R.string.settings_manage_media_body),
                            trailing = stringResource(if (granted) R.string.settings_manage_media_on else R.string.settings_manage_media_off),
                            onClick = onOpenManageMedia,
                        )
                    }
                }
            }
            item(key = "folders") { Box(Modifier.animateItem()) { folders() } }
            item(key = "compression") { Box(Modifier.animateItem()) { compression() } }
            item(key = "swipe") {
                SettingsGroup(stringResource(R.string.settings_section_swipe), Modifier.animateItem()) {
                    NavigationRow(
                        title = stringResource(R.string.settings_reset_keeps),
                        body = pluralStringResource(
                            R.plurals.settings_reset_keeps_body,
                            state.keptCount,
                            NumberFormat.getIntegerInstance().format(state.keptCount),
                        ),
                        enabled = state.keptCount > 0,
                        showChevron = false,
                        onClick = { confirmReset = true },
                    )
                }
            }
            extras()
            if (state.totals.itemsRemoved > 0) {
                item(key = "totals") {
                    Text(
                        stringResource(
                            R.string.settings_totals,
                            formatItemCount(state.totals.itemsRemoved.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
                            formatSize(state.totals.bytesFreed),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.animateItem().padding(Spacing.l),
                    )
                }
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
                }) { Text(stringResource(R.string.settings_skip_trash_confirm_action), color = MaterialTheme.appColors.destructive) }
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

/** Tier 2 folders (list, add, revoke) and, in the `full` flavor only, the Tier 3 row. */
@Composable
private fun FolderAccessSection(
    state: SettingsUiState,
    onAdd: () -> Unit,
    onRevoke: (FolderGrant) -> Unit,
    onAllFiles: () -> Unit,
    onMessageShown: () -> Unit,
) {
    SettingsGroup(
        stringResource(R.string.settings_section_folders),
        supporting = stringResource(R.string.settings_folders_body),
    ) {
        if (state.folders.isEmpty()) {
            Text(
                stringResource(R.string.settings_folders_none),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
            )
        }
        state.folders.forEach { grant ->
            Row(
                Modifier.fillMaxWidth().padding(start = Spacing.l, end = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_folder),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(Spacing.m))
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
                modifier = Modifier.padding(horizontal = Spacing.l).clickable(onClick = onMessageShown),
            )
        }
        TextButton(onClick = onAdd, modifier = Modifier.padding(horizontal = Spacing.s)) { Text(stringResource(R.string.settings_folders_add)) }
        Text(
            stringResource(R.string.files_picker_limits),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.l, end = Spacing.l, bottom = Spacing.s),
        )
        if (state.allFiles != AccessStatus.UNAVAILABLE) {
            FlavorUi.AllFilesSettingsRow(state.allFiles, onAllFiles)
        }
        app.slidetodelete.feature.move.MoveDestinationSettingsRow()
    }
}

/** Defaults for new compression batches and what happens to originals. */
@Composable
private fun CompressionSection(settings: CompressionSettings, onChange: ((CompressionSettings) -> CompressionSettings) -> Unit) {
    SettingsGroup(stringResource(R.string.settings_section_compression)) {
        Column(
            Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(stringResource(R.string.compress_video_quality), style = MaterialTheme.typography.labelLarge)
            ChipRow(VideoPreset.entries, settings.videoPreset, { p -> onChange { it.copy(videoPreset = p) } }, { stringResource(videoPresetLabel(it)) })
            Text(stringResource(R.string.compress_photo_quality), style = MaterialTheme.typography.labelLarge)
            ChipRow(PhotoPreset.entries, settings.photoPreset, { p -> onChange { it.copy(photoPreset = p) } }, { stringResource(photoPresetLabel(it)) })
            Text(
                stringResource(photoPresetBody(settings.photoPreset)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(stringResource(R.string.compress_photo_max), style = MaterialTheme.typography.labelLarge)
            ChipRow(PhotoMaxDimension.entries, settings.photoMaxDimension, { p -> onChange { it.copy(photoMaxDimension = p) } }, { photoMaxLabel(it) })
        }
        SwitchRow(
            title = stringResource(R.string.settings_compress_trash_originals),
            body = stringResource(R.string.settings_compress_trash_originals_body),
            checked = settings.originals == OriginalHandling.TRASH,
            onCheckedChange = { trash -> onChange { it.copy(originals = if (trash) OriginalHandling.TRASH else OriginalHandling.KEEP_BOTH) } },
        )
    }
}
