package app.slidetodelete.feature.settings

import android.content.ActivityNotFoundException
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import java.text.NumberFormat

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    SettingsScreen(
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
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onSkipTrashChange: (Boolean) -> Unit,
    onConfirmBeforeCommitChange: (Boolean) -> Unit,
    onOpenManageMedia: () -> Unit,
    onResetKeeps: () -> Unit,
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
