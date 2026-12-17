package app.slidetodelete.data.browse

import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.db.CustomDeckEntity
import app.slidetodelete.data.swipe.DeckId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A filter the user saved under a name. It doubles as a swipe deck ([deckId]). */
data class SavedFilter(val deckId: DeckId.Custom, val name: String, val query: BrowseQuery)

/** A custom deck as stored: [name] is null for an unsaved "swipe this filter" deck. */
data class StoredCustomDeck(val deckId: DeckId.Custom, val name: String?, val query: BrowseQuery)

/**
 * Saved filters and "swipe this filter" decks, both rows of `custom_deck`. Deck keys:
 * - `custom:saved:<uuid>`: a named saved filter. Renaming keeps the key, so its swipe session survives.
 * - `custom:filter:<hash>`: an unsaved filter; the hash covers the canonical filter and sort, so swiping the
 *   same filter again resumes the same session.
 */
@Singleton
class CustomDeckRepository @Inject constructor(
    db: AppDatabase,
    private val clock: Clock,
) {
    private val dao = db.browseDao()

    /** Saved filters by name. Rows that cannot be decoded are skipped. */
    fun observeSaved(): Flow<List<SavedFilter>> = dao.observeSavedDecks().map { rows ->
        rows.mapNotNull { row ->
            val name = row.name ?: return@mapNotNull null
            val id = DeckId.parse(row.deckKey) as? DeckId.Custom ?: return@mapNotNull null
            BrowseQueryCodec.decode(row.specJson)?.let { SavedFilter(id, name, it) }
        }
    }.distinctUntilChanged()

    suspend fun save(name: String, query: BrowseQuery): SavedFilter {
        val id = DeckId.Custom(SAVED_PREFIX + UUID.randomUUID())
        val clean = name.trim()
        dao.upsertCustomDeck(CustomDeckEntity(id.key, clean, BrowseQueryCodec.encode(query), clock.millis()))
        return SavedFilter(id, clean, query)
    }

    suspend fun rename(id: DeckId.Custom, name: String) {
        dao.renameCustomDeck(id.key, name.trim())
    }

    /**
     * Deletes a saved filter and its swipe session (undo history and skipped items). Items staged or kept from
     * it are not touched: staged ones still wait in Review, kept ones stay hidden from every deck.
     */
    suspend fun delete(id: DeckId.Custom) = dao.deleteCustomDeck(id.key)

    /** The deck for an unsaved [query]; equal filters always map to the same deck. */
    suspend fun deckFor(query: BrowseQuery): DeckId.Custom {
        val normalised = query.copy(filter = query.filter.copy(hideKept = false, hideStaged = false))
        val id = DeckId.Custom(FILTER_PREFIX + BrowseQueryCodec.deckHash(normalised))
        if (dao.customDeck(id.key) == null) {
            dao.upsertCustomDeck(CustomDeckEntity(id.key, null, BrowseQueryCodec.encode(normalised), clock.millis()))
        }
        return id
    }

    /** Null when the deck was deleted or its stored filter cannot be read. */
    suspend fun load(id: DeckId.Custom): StoredCustomDeck? {
        val row = dao.customDeck(id.key) ?: return null
        val query = BrowseQueryCodec.decode(row.specJson) ?: return null
        return StoredCustomDeck(id, row.name, query)
    }

    companion object {
        const val SAVED_PREFIX = "saved:"
        const val FILTER_PREFIX = "filter:"
    }
}
