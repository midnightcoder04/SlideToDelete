package app.slidetodelete.data.suggestions

import app.slidetodelete.data.smart.SimilarSummary
import kotlinx.serialization.Serializable

/** Everything "Free up space" on Home lists. Kept between starts, so Home opens with it instead of counting first. */
@Serializable
data class FreeUpHints(val suggestions: SuggestionStrip, val similar: SimilarSummary) {
    /** What the next start can show. The app list is only known once "Unused apps" was opened, so its line would vanish again. */
    fun forNextStart(): FreeUpHints =
        copy(suggestions = suggestions.copy(items = suggestions.items.filter { it.kind != SuggestionKind.UNUSED_APPS }))
}
