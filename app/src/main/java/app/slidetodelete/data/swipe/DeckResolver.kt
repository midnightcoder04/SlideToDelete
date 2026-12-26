package app.slidetodelete.data.swipe

import app.slidetodelete.data.browse.CustomDeckRepository
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** A deck ready to swipe, plus its display name where the [DeckId] alone does not give one. */
data class ResolvedDeck(
    val definition: DeckDefinition,
    /** Folder name for folder decks, saved-filter name for saved filters, null otherwise. */
    val label: String? = null,
)

/**
 * Turns any [DeckId] into its definition: built-in decks from [DeckId.definition], custom decks from the
 * `custom_deck` table. Relative dates in a custom deck ("last 30 days") are evaluated now, in the clock's zone.
 */
@Singleton
class DeckResolver @Inject constructor(
    private val swipeRepository: SwipeRepository,
    private val customDecks: CustomDeckRepository,
    private val clock: Clock,
) {
    /** Null when the deck no longer exists (a deleted saved filter) or cannot be read. */
    suspend fun resolve(id: DeckId): ResolvedDeck? = when (id) {
        is DeckId.Custom -> customDecks.load(id)?.let { stored ->
            ResolvedDeck(stored.query.toDeckDefinition(id, clock.instant(), clock.zone), stored.name)
        }
        is DeckId.Folder -> id.definition(clock.zone)?.let { ResolvedDeck(it, swipeRepository.folderName(id.bucketId)) }
        else -> id.definition(clock.zone, LocalDate.now(clock))?.let { ResolvedDeck(it) }
    }
}
