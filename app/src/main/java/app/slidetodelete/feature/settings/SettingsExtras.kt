package app.slidetodelete.feature.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.slidetodelete.BuildConfig
import app.slidetodelete.R
import app.slidetodelete.data.prefs.AppearanceSettings
import app.slidetodelete.data.prefs.ThemeMode
import app.slidetodelete.data.reminders.ReminderSettings
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.ChipRow
import app.slidetodelete.ui.components.NavigationRow
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.SwitchRow
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.appColors
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

@Composable
fun AppearanceSection(
    appearance: AppearanceSettings,
    onTheme: (ThemeMode) -> Unit,
    onDynamicColor: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsGroup(stringResource(R.string.settings_section_appearance), modifier) {
        Column(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelLarge)
            ChipRow(
                options = ThemeMode.entries,
                selected = appearance.theme,
                onSelect = onTheme,
                label = { mode ->
                    stringResource(
                        when (mode) {
                            ThemeMode.SYSTEM -> R.string.settings_theme_system
                            ThemeMode.LIGHT -> R.string.settings_theme_light
                            ThemeMode.DARK -> R.string.settings_theme_dark
                        },
                    )
                },
            )
        }
        // Dynamic colour (wallpaper-based) exists from Android 12.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchRow(
                title = stringResource(R.string.settings_dynamic_color),
                body = stringResource(R.string.settings_dynamic_color_body),
                checked = appearance.dynamicColor,
                onCheckedChange = onDynamicColor,
            )
        }
    }
}

/**
 * Optional reminders, all off by default. Turning one on asks for the notification permission (Android 13+) at that
 * moment; if it is refused the reminder stays off and the row explains how to allow notifications.
 */
@Composable
fun RemindersSection(
    settings: ReminderSettings,
    notificationsAllowed: Boolean,
    onUpdate: ((ReminderSettings) -> ReminderSettings) -> Unit,
    onPermissionResult: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Observed, so day names follow a locale change without restarting.
    val locale = LocalConfiguration.current.locales[0]
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var timeDialog by rememberSaveable { mutableStateOf(false) }

    fun apply(kind: String) {
        onUpdate { s ->
            when (kind) {
                LOW -> s.copy(lowStorageEnabled = true)
                WEEKLY -> s.copy(weeklyEnabled = true)
                else -> s.copy(monthlyEnabled = true)
            }
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onPermissionResult()
        val kind = pending
        pending = null
        if (granted && kind != null) apply(kind)
    }

    fun turnOn(kind: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsAllowed) {
            pending = kind
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            apply(kind)
        }
    }

    SettingsGroup(
        stringResource(R.string.settings_section_reminders),
        modifier,
        supporting = stringResource(R.string.settings_reminders_body),
    ) {
        if (!notificationsAllowed && settings.anyEnabled) {
            Text(
                stringResource(R.string.settings_reminders_blocked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.xs),
            )
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                modifier = Modifier.padding(horizontal = Spacing.s),
            ) { Text(stringResource(R.string.settings_reminders_open_notifications)) }
        }

        SwitchRow(
            title = stringResource(R.string.settings_reminder_low),
            body = stringResource(R.string.settings_reminder_low_body, formatSize(settings.lowStorageThresholdBytes)),
            checked = settings.lowStorageEnabled,
            onCheckedChange = { on -> if (on) turnOn(LOW) else onUpdate { it.copy(lowStorageEnabled = false) } },
        )
        if (settings.lowStorageEnabled) {
            ChipRow(
                options = ReminderSettings.THRESHOLD_PRESETS,
                selected = settings.lowStorageThresholdBytes,
                onSelect = { bytes -> onUpdate { it.copy(lowStorageThresholdBytes = bytes) } },
                label = { formatSize(it) },
                modifier = Modifier.padding(horizontal = Spacing.l),
            )
        }

        SwitchRow(
            title = stringResource(R.string.settings_reminder_weekly),
            body = stringResource(
                R.string.settings_reminder_weekly_body,
                DayOfWeek.of(settings.weeklyDay).getDisplayName(TextStyle.FULL, locale),
                formatTime(settings.minuteOfDay),
            ),
            checked = settings.weeklyEnabled,
            onCheckedChange = { on -> if (on) turnOn(WEEKLY) else onUpdate { it.copy(weeklyEnabled = false) } },
        )
        if (settings.weeklyEnabled) {
            ChipRow(
                options = DayOfWeek.entries,
                selected = DayOfWeek.of(settings.weeklyDay),
                onSelect = { day -> onUpdate { it.copy(weeklyDay = day.value) } },
                label = { it.getDisplayName(TextStyle.SHORT, locale) },
                modifier = Modifier.padding(horizontal = Spacing.l),
            )
        }

        SwitchRow(
            title = stringResource(R.string.settings_reminder_monthly),
            body = stringResource(R.string.settings_reminder_monthly_body, formatTime(settings.minuteOfDay)),
            checked = settings.monthlyEnabled,
            onCheckedChange = { on -> if (on) turnOn(MONTHLY) else onUpdate { it.copy(monthlyEnabled = false) } },
        )
        if (settings.weeklyEnabled || settings.monthlyEnabled) {
            TextButton(onClick = { timeDialog = true }, modifier = Modifier.padding(horizontal = Spacing.s)) {
                Text(stringResource(R.string.settings_reminder_time, formatTime(settings.minuteOfDay)))
            }
        }
    }

    if (timeDialog) {
        val state = rememberTimePickerState(
            initialHour = settings.minuteOfDay / 60,
            initialMinute = settings.minuteOfDay % 60,
            is24Hour = DateFormat.is24HourFormat(context),
        )
        AlertDialog(
            onDismissRequest = { timeDialog = false },
            title = { Text(stringResource(R.string.settings_reminder_time_title)) },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    timeDialog = false
                    onUpdate { it.copy(minuteOfDay = state.hour * 60 + state.minute) }
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { timeDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** Version, the on-device statement, the privacy policy, licences, the introduction, the swipe tutorial and stats. */
@Composable
fun AboutSection(
    onNavigateLicenses: () -> Unit,
    onNavigatePrivacyPolicy: () -> Unit,
    onShowIntro: () -> Unit,
    onStats: () -> Unit,
    modifier: Modifier = Modifier,
    swipeTutorial: @Composable () -> Unit = {},
) {
    SettingsGroup(stringResource(R.string.settings_section_about), modifier) {
        NavigationRow(stringResource(R.string.stats_title), onStats, body = stringResource(R.string.settings_stats_body), icon = R.drawable.ic_stats)
        NavigationRow(
            stringResource(R.string.settings_show_intro),
            onShowIntro,
            body = stringResource(R.string.settings_show_intro_body),
            icon = R.drawable.ic_info,
        )
        swipeTutorial()
        NavigationRow(
            stringResource(R.string.privacy_policy_title),
            onNavigatePrivacyPolicy,
            body = stringResource(R.string.settings_privacy_policy_body),
            icon = R.drawable.ic_shield,
        )
        NavigationRow(
            stringResource(R.string.settings_licenses),
            onNavigateLicenses,
            body = stringResource(R.string.settings_licenses_body),
            icon = R.drawable.ic_bookmark,
        )
        Column(Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m)) {
            Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.settings_privacy_statement),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.settings_app_license),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
    }
}

/** "Reset all app data" with a confirmation that states exactly what happens, including to the app trash. */
@Composable
fun ResetSection(onReset: () -> Unit, modifier: Modifier = Modifier) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    AppCard(modifier.padding(top = Spacing.s), onClick = { confirm = true }, contentPadding = PaddingValues(Spacing.l)) {
        Text(
            stringResource(R.string.settings_reset_all),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.appColors.destructive,
        )
        Text(
            stringResource(R.string.settings_reset_all_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.settings_reset_all_confirm_title)) },
            text = { Text(stringResource(R.string.settings_reset_all_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onReset()
                }) { Text(stringResource(R.string.settings_reset_all_action), color = MaterialTheme.appColors.destructive) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/**
 * One settings group: a heading (with optional explanation) over a tonal card holding the rows. The card animates
 * its size when rows appear (for example the reminder day chips).
 */
@Composable
fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier) {
        SectionHeader(title, Modifier.padding(horizontal = Spacing.xs), supporting = supporting)
        Spacer(Modifier.height(Spacing.xs))
        AppCard(Modifier.animateContentSize(), contentPadding = PaddingValues(vertical = Spacing.xs), content = content)
    }
}

private fun formatTime(minuteOfDay: Int): String =
    LocalTime.of(minuteOfDay / 60, minuteOfDay % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

private const val LOW = "low"
private const val WEEKLY = "weekly"
private const val MONTHLY = "monthly"
