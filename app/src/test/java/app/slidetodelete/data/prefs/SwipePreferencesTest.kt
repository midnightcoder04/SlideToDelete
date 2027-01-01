package app.slidetodelete.data.prefs

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import app.slidetodelete.data.swipe.SwipeAction
import app.slidetodelete.data.swipe.SwipeActionMap
import app.slidetodelete.data.swipe.SwipeButtons
import app.slidetodelete.data.swipe.SwipeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipePreferencesTest {

    private val actionsKey = stringPreferencesKey("swipe_actions")
    private val buttonsKey = stringPreferencesKey("swipe_buttons")
    private val browseKey = booleanPreferencesKey("browse_mode")
    private val albumPathKey = stringPreferencesKey("swipe_album_path")
    private val tutorialSeenKey = booleanPreferencesKey("swipe_hint_seen")

    @Test fun buttonsDefaultToHidden() {
        assertEquals(SwipeButtons.HIDDEN, SwipeButtons.DEFAULT)
        assertEquals(SwipeButtons.HIDDEN, SwipeButtons.fromKey(null))
        assertEquals(SwipeButtons.HIDDEN, SwipeButtons.fromKey("something newer"))
    }

    @Test fun buttonsKeysRoundTripAndNeverChange() {
        assertEquals("small", SwipeButtons.SMALL.key)
        assertEquals("hidden", SwipeButtons.HIDDEN.key)
        SwipeButtons.entries.forEach { assertEquals(it, SwipeButtons.fromKey(it.key)) }
    }

    @Test fun resetToDefaultsRestoresDirectionsAndButtons() {
        val custom = SwipeActionMap.DEFAULT.assign(SwipeDirection.UP, SwipeAction.FAVORITE)
        val prefs = mutablePreferencesOf(
            actionsKey to custom.encode(),
            buttonsKey to SwipeButtons.SMALL.key,
            browseKey to true,
        )

        UserPreferencesRepository.resetSwipeActions(prefs)

        assertEquals(SwipeActionMap.DEFAULT, SwipeActionMap.decode(prefs[actionsKey]))
        assertNull(prefs[buttonsKey])
        assertNull(prefs[browseKey])
        assertEquals(SwipeButtons.HIDDEN, SwipeButtons.fromKey(prefs[buttonsKey]))
    }

    @Test fun resetToDefaultsKeepsTheAlbumAndDoesNotReplayTheTutorial() {
        val prefs = mutablePreferencesOf(
            buttonsKey to SwipeButtons.HIDDEN.key,
            albumPathKey to "Pictures/Holidays/",
            tutorialSeenKey to true,
        )

        UserPreferencesRepository.resetSwipeActions(prefs)

        assertEquals("Pictures/Holidays/", prefs[albumPathKey])
        assertEquals(true, prefs[tutorialSeenKey])
    }
}
