package app.slidetodelete.feature.settings

import app.slidetodelete.R
import app.slidetodelete.data.reminders.ReminderSettings
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeDirection.DOWN
import app.slidetodelete.data.swipe.SwipeDirection.LEFT
import app.slidetodelete.data.swipe.SwipeDirection.RIGHT
import app.slidetodelete.data.swipe.SwipeDirection.UP
import app.slidetodelete.feature.settings.SettingsSummaries.Protection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsSummariesTest {

    @Test fun swipesListTheHorizontalDirectionsFirst() {
        assertEquals(
            listOf(LEFT to SwipeAction.DELETE, RIGHT to SwipeAction.KEEP, UP to SwipeAction.LATER, DOWN to SwipeAction.SHARE),
            SettingsSummaries.swipes(SwipeActionMap.DEFAULT),
        )
    }

    @Test fun swipesLeaveOutDirectionsThatDoNothing() {
        val map = SwipeActionMap.DEFAULT.assign(UP, SwipeAction.DELETE).assign(LEFT, null)
        assertEquals(listOf(RIGHT to SwipeAction.KEEP, UP to SwipeAction.DELETE, DOWN to SwipeAction.SHARE), SettingsSummaries.swipes(map))
        assertEquals(emptyList<Any>(), SettingsSummaries.swipes(SwipeActionMap.of()))
    }

    @Test fun remindersNameOnlyWhatIsOn() {
        assertEquals(emptyList<Int>(), SettingsSummaries.reminders(ReminderSettings()))
        assertEquals(listOf(R.string.settings_reminder_weekly), SettingsSummaries.reminders(ReminderSettings(weeklyEnabled = true)))
        assertEquals(
            listOf(R.string.settings_reminder_low, R.string.settings_reminder_monthly),
            SettingsSummaries.reminders(ReminderSettings(lowStorageEnabled = true, monthlyEnabled = true)),
        )
    }

    @Test fun protectionTellsFavouritesAndAlbumsApart() {
        assertEquals(Protection.NOTHING, SettingsSummaries.protection(favorites = false, albumCount = 0))
        assertEquals(Protection.FAVORITES, SettingsSummaries.protection(favorites = true, albumCount = 0))
        assertEquals(Protection.ALBUMS, SettingsSummaries.protection(favorites = false, albumCount = 1))
        assertEquals(Protection.FAVORITES_AND_ALBUMS, SettingsSummaries.protection(favorites = true, albumCount = 3))
    }

    @Test fun pageKeysAreUniqueAndReadBack() {
        SettingsPage.entries.forEach { assertEquals(it, SettingsPage.fromKey(it.key)) }
        assertNull(SettingsPage.fromKey("bogus"))
    }
}
