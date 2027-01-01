package app.slidetodelete.feature.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.slidetodelete.R
import app.slidetodelete.data.prefs.ThemeMode
import app.slidetodelete.data.reminders.ReminderSettings
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDirection
import app.slidetodelete.feature.swipe.BROWSE_ACTIONS
import app.slidetodelete.feature.swipe.label
import java.text.NumberFormat

/** What the rows of the main settings page say about their page; the choices are pure so they are unit-tested. */
object SettingsSummaries {
    private val SWIPE_ORDER = listOf(SwipeDirection.LEFT, SwipeDirection.RIGHT, SwipeDirection.UP, SwipeDirection.DOWN)

    /** Directions that do something, the horizontal ones first. */
    fun swipes(actions: SwipeActionMap): List<Pair<SwipeDirection, SwipeAction>> =
        SWIPE_ORDER.mapNotNull { d -> actions.actionFor(d)?.let { d to it } }

    /** Names of the reminders that are on; empty when all are off. */
    fun reminders(settings: ReminderSettings): List<Int> = listOfNotNull(
        R.string.settings_reminder_low.takeIf { settings.lowStorageEnabled },
        R.string.settings_reminder_weekly.takeIf { settings.weeklyEnabled },
        R.string.settings_reminder_monthly.takeIf { settings.monthlyEnabled },
    )

    enum class Protection { NOTHING, FAVORITES, ALBUMS, FAVORITES_AND_ALBUMS }

    fun protection(favorites: Boolean, albumCount: Int): Protection = when {
        favorites && albumCount > 0 -> Protection.FAVORITES_AND_ALBUMS
        favorites -> Protection.FAVORITES
        albumCount > 0 -> Protection.ALBUMS
        else -> Protection.NOTHING
    }
}

private const val SEPARATOR = " \u00b7 "

@Composable
internal fun swipeSummaryText(actions: SwipeActionMap): String {
    val parts = SettingsSummaries.swipes(actions).map { (direction, action) ->
        stringResource(R.string.swipe_hint_row, stringResource(direction.label), stringResource(action.label))
    }
    return if (parts.isEmpty()) stringResource(R.string.settings_summary_no_swipes) else parts.joinToString(SEPARATOR)
}

/** "Sideways: Browse · Up: Delete · Down: Share". */
@Composable
internal fun browseSummaryText(): String =
    stringResource(R.string.settings_summary_browse) + SEPARATOR + swipeSummaryText(BROWSE_ACTIONS)

/** Says so when notifications are blocked, because reminders that are on would never appear. */
@Composable
internal fun reminderSummaryText(settings: ReminderSettings, notificationsAllowed: Boolean): String {
    if (settings.anyEnabled && !notificationsAllowed) return stringResource(R.string.settings_reminders_blocked)
    val names = SettingsSummaries.reminders(settings).map { stringResource(it) }
    return if (names.isEmpty()) stringResource(R.string.settings_summary_off) else names.joinToString(SEPARATOR)
}

@Composable
internal fun protectionSummaryText(state: ProtectionUiState): String {
    val count = state.buckets.size
    val number = NumberFormat.getIntegerInstance().format(count)
    return when (SettingsSummaries.protection(state.protectFavorites, count)) {
        SettingsSummaries.Protection.NOTHING -> stringResource(R.string.settings_summary_protect_nothing)
        SettingsSummaries.Protection.FAVORITES -> stringResource(R.string.settings_summary_protect_favorites)
        SettingsSummaries.Protection.ALBUMS -> pluralStringResource(R.plurals.settings_summary_protect_albums, count, number)
        SettingsSummaries.Protection.FAVORITES_AND_ALBUMS -> pluralStringResource(R.plurals.settings_summary_protect_both, count, number)
    }
}

@get:StringRes
internal val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
    }
