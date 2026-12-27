package app.slidetodelete.data.suggestions

import app.slidetodelete.data.smart.ChatApp
import app.slidetodelete.data.smart.SimilarSummary
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class FreeUpHintsTest {
    private val chat = Suggestion(SuggestionKind.CHAT_MEDIA, 4, 900, listOf(ChatApp.WHATSAPP))
    private val apps = Suggestion(SuggestionKind.UNUSED_APPS, 2, 700)
    private val hints = FreeUpHints(SuggestionStrip(listOf(chat, apps), SuggestionPrompt.USAGE_ACCESS), SimilarSummary(1, 2, 3, "content://x", true, 9))

    @Test fun survivesBeingStored() {
        assertEquals(hints, Json.decodeFromString<FreeUpHints>(Json.encodeToString(hints)))
    }

    @Test fun unusedAppsAreNotPromisedToTheNextStart() {
        assertEquals(hints.copy(suggestions = hints.suggestions.copy(items = listOf(chat))), hints.forNextStart())
    }
}
