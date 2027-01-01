package app.slidetodelete.feature.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.BuildConfig
import app.slidetodelete.R
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.NavigationRow
import app.slidetodelete.ui.components.SwitchRow
import app.slidetodelete.ui.components.formatItemCount
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onNavigate: (Any) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    swipeViewModel: SwipeActionsViewModel = hiltViewModel(),
    protectionViewModel: ProtectionSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val actions by swipeViewModel.actions.collectAsStateWithLifecycle()
    val browsing by swipeViewModel.browseMode.collectAsStateWithLifecycle()
    val protection by protectionViewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refreshNotificationPermission()
        onPauseOrDispose { }
    }
    SettingsScreen(
        state = state,
        swipeSummary = if (browsing) browseSummaryText() else swipeSummaryText(actions),
        protectionSummary = protectionSummaryText(protection),
        onBack = onBack,
        onOpen = { onNavigate(AppRoute.SettingsPage(it.key)) },
        onSkipTrashChange = viewModel::setSkipTrash,
    )
}

/**
 * The main settings page: one row per topic with its current value, and "Skip trash", which stays in sight because it
 * makes deleting final. The rest is on the pages behind the rows ([SettingsPage]); rarely used settings are under Advanced.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    swipeSummary: String,
    protectionSummary: String,
    onBack: () -> Unit,
    onOpen: (SettingsPage) -> Unit,
    onSkipTrashChange: (Boolean) -> Unit,
) {
    var confirmSkipTrash by rememberSaveable { mutableStateOf(false) }
    val pageRow = @Composable { page: SettingsPage, icon: Int, body: String -> PageRow(page, icon, body, onOpen) }

    Scaffold(
        contentWindowInsets = AppInsets.content,
        topBar = { AppTopBar(stringResource(R.string.action_settings), onBack = onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = listPadding(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            item(key = "common") {
                SettingsGroup {
                    pageRow(SettingsPage.SWIPE, R.drawable.ic_swipe, swipeSummary)
                    pageRow(SettingsPage.PROTECTION, R.drawable.ic_shield, protectionSummary)
                    pageRow(SettingsPage.REMINDERS, R.drawable.ic_notifications, reminderSummaryText(state.reminders, state.notificationsAllowed))
                    pageRow(SettingsPage.APPEARANCE, R.drawable.ic_contrast, stringResource(state.appearance.theme.label))
                }
            }
            item(key = "skip-trash") {
                SettingsGroup {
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
                }
            }
            item(key = "more") {
                SettingsGroup {
                    pageRow(SettingsPage.ADVANCED, R.drawable.ic_settings, stringResource(R.string.settings_advanced_body))
                    pageRow(
                        SettingsPage.ABOUT,
                        R.drawable.ic_info,
                        stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    )
                }
            }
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
}

@Composable
private fun PageRow(page: SettingsPage, @DrawableRes icon: Int, body: String, onOpen: (SettingsPage) -> Unit) {
    NavigationRow(title = stringResource(page.title), body = body, icon = icon, onClick = { onOpen(page) })
}
