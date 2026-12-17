package app.slidetodelete.feature.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.slidetodelete.BuildConfig
import app.slidetodelete.R
import app.slidetodelete.data.prefs.AppearanceSettings
import app.slidetodelete.data.prefs.ThemeMode
import app.slidetodelete.data.reminders.ReminderSettings
import app.slidetodelete.ui.components.formatSize
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

@Composable
fun AppearanceSection(appearance: AppearanceSettings, onTheme: (ThemeMode) -> Unit, onDynamicColor: (Boolean) -> Unit) {
    SettingsSectionTitle(stringResource(R.string.settings_section_appearance))
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                FilterChip(
                    selected = appearance.theme == mode,
                    onClick = { onTheme(mode) },
                    label = {
                        Text(
                            stringResource(
                                when (mode) {
                                    ThemeMode.SYSTEM -> R.string.settings_theme_system
                                    ThemeMode.LIGHT -> R.string.settings_theme_light
                                    ThemeMode.DARK -> R.string.settings_theme_dark
                                },
                            ),
                        )
                    },
                )
            }
        }
    }
    // Dynamic colour (wallpaper-based) exists from Android 12.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SettingsSwitchRow(
            title = stringResource(R.string.settings_dynamic_color),
            body = stringResource(R.string.settings_dynamic_color_body),
            checked = appearance.dynamicColor,
            onCheckedChange = onDynamicColor,
        )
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

    SettingsSectionTitle(stringResource(R.string.settings_section_reminders))
    Text(
        stringResource(R.string.settings_reminders_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    if (!notificationsAllowed && settings.anyEnabled) {
        Text(
            stringResource(R.string.settings_reminders_blocked),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        TextButton(
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            },
            modifier = Modifier.padding(horizontal = 8.dp),
        ) { Text(stringResource(R.string.settings_reminders_open_notifications)) }
    }

    SettingsSwitchRow(
        title = stringResource(R.string.settings_reminder_low),
        body = stringResource(R.string.settings_reminder_low_body, formatSize(settings.lowStorageThresholdBytes)),
        checked = settings.lowStorageEnabled,
        onCheckedChange = { on -> if (on) turnOn(LOW) else onUpdate { it.copy(lowStorageEnabled = false) } },
    )
    if (settings.lowStorageEnabled) {
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReminderSettings.THRESHOLD_PRESETS.forEach { bytes ->
                FilterChip(
                    selected = settings.lowStorageThresholdBytes == bytes,
                    onClick = { onUpdate { it.copy(lowStorageThresholdBytes = bytes) } },
                    label = { Text(formatSize(bytes)) },
                )
            }
        }
    }

    SettingsSwitchRow(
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
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { day ->
                FilterChip(
                    selected = settings.weeklyDay == day.value,
                    onClick = { onUpdate { it.copy(weeklyDay = day.value) } },
                    label = { Text(day.getDisplayName(TextStyle.SHORT, locale)) },
                )
            }
        }
    }

    SettingsSwitchRow(
        title = stringResource(R.string.settings_reminder_monthly),
        body = stringResource(R.string.settings_reminder_monthly_body, formatTime(settings.minuteOfDay)),
        checked = settings.monthlyEnabled,
        onCheckedChange = { on -> if (on) turnOn(MONTHLY) else onUpdate { it.copy(monthlyEnabled = false) } },
    )
    if (settings.weeklyEnabled || settings.monthlyEnabled) {
        TextButton(onClick = { timeDialog = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(stringResource(R.string.settings_reminder_time, formatTime(settings.minuteOfDay)))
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

/** Version, the on-device statement, licences, the introduction and stats. */
@Composable
fun AboutSection(onNavigateLicenses: () -> Unit, onShowIntro: () -> Unit, onStats: () -> Unit) {
    SettingsSectionTitle(stringResource(R.string.settings_section_about))
    SettingsLinkRow(stringResource(R.string.stats_title), stringResource(R.string.settings_stats_body), onStats)
    SettingsLinkRow(stringResource(R.string.settings_show_intro), stringResource(R.string.settings_show_intro_body), onShowIntro)
    SettingsLinkRow(stringResource(R.string.settings_licenses), stringResource(R.string.settings_licenses_body), onNavigateLicenses)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.settings_privacy_statement),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "Reset all app data" with a confirmation that states exactly what happens, including to the app trash. */
@Composable
fun ResetSection(onReset: () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    SettingsLinkRow(
        stringResource(R.string.settings_reset_all),
        stringResource(R.string.settings_reset_all_body),
        onClick = { confirm = true },
        danger = true,
    )
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.settings_reset_all_confirm_title)) },
            text = { Text(stringResource(R.string.settings_reset_all_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onReset()
                }) { Text(stringResource(R.string.settings_reset_all_action), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
fun SettingsSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
fun SettingsSwitchRow(title: String, body: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingsLinkRow(title: String, body: String, onClick: () -> Unit, danger: Boolean = false) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun formatTime(minuteOfDay: Int): String =
    LocalTime.of(minuteOfDay / 60, minuteOfDay % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

private const val LOW = "low"
private const val WEEKLY = "weekly"
private const val MONTHLY = "monthly"
