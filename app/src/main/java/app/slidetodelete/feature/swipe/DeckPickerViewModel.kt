package app.slidetodelete.feature.swipe

import kotlinx.coroutines.flow.Flow
import app.slidetodelete.data.swipe.DeckResolver
import app.slidetodelete.data.prefs.UserPreferencesRepository
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.browse.CustomDeckRepository
import app.slidetodelete.data.categories.CategoryDecks
import app.slidetodelete.data.categories.CategoryRegistry
import app.slidetodelete.data.db.AnalysisDao
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.data.swipe.definition
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import javax.inject.Inject

/** One row in the picker. [label] names folders and saved filters; [coverUri] is set for folders. */
data class DeckEntry(
    val id: DeckId,
    val itemCount: Int,
    val totalBytes: Long,
    val undecidedCount: Int,
    val label: String? = null,
    val coverUri: String? = null,
    val description: String? = null,
)

data class DeckPickerUiState(
    val loading: Boolean = true,
    val builtIns: List<DeckEntry> = emptyList(),
    /** Saved browser filters, by name. */
    val saved: List<DeckEntry> = emptyList(),
    val folders: List<DeckEntry> = emptyList(),
    val months: List<DeckEntry> = emptyList(),
    /** On-device photo categories with photos at their default confidence (empty until analysis found some). */
    val categories: List<DeckEntry> = emptyList(),
    val staged: StagedTotal = StagedTotal(0, 0L),
)

/** The decks there are and how far each one is sorted: for the picker, and for what to offer after a finished deck. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeckList @Inject constructor(
    repository: SwipeRepository,
    customDecks: CustomDeckRepository,
    analysisDao: AnalysisDao,
    clock: Clock,
) {

    private val zone = clock.zone

    private val saved = customDecks.observeSaved().flatMapLatest { filters ->
        if (filters.isEmpty()) {
            flowOf(emptyList())
        } else {
            // Relative dates ("last 30 days") are evaluated when the list loads.
            val now = clock.instant()
            combine(filters.map { repository.observeStats(it.query.toDeckDefinition(it.deckId, now, zone)) }) { stats ->
                filters.zip(stats.toList()) { f, s ->
                    DeckEntry(f.deckId, s.itemCount, s.totalBytes, s.undecidedCount, label = f.name)
                }
            }
        }
    }

    private val builtIns = combine(
        DeckId.builtIns.map { id ->
            val def = requireNotNull(id.definition(zone))
            repository.observeStats(def)
        },
    ) { stats ->
        DeckId.builtIns.zip(stats.toList()) { id, s ->
            DeckEntry(id, s.itemCount, s.totalBytes, s.undecidedCount)
        }.filter { it.id == DeckId.All || it.itemCount > 0 }
    }

    /** A deck per category once analysis has stored photos for it; deck stats then decide whether it is shown. */
    private val categories = analysisDao.observeCategoryCounts(CategoryRegistry.version)
        .map { rows -> CategoryDecks.available(rows.associate { it.category to it.count }) }
        .distinctUntilChanged()
        .flatMapLatest { available ->
            if (available.isEmpty()) {
                flowOf(emptyList())
            } else {
                val ids = available.map { DeckId.Category(it.key) }
                combine(ids.map { id -> repository.observeStats(requireNotNull(id.definition(zone))) }) { stats ->
                    ids.zip(stats.toList()) { id, s -> DeckEntry(id, s.itemCount, s.totalBytes, s.undecidedCount) }
                        .filter { it.itemCount > 0 }
                }
            }
        }

    val state: Flow<DeckPickerUiState> = combine(
        combine(builtIns, categories, ::Pair),
        saved,
        repository.observeFolderDecks(),
        repository.observeMonthDecks(),
        repository.observeStagedTotal(),
    ) { (fixed, categoryDecks), savedDecks, folders, months, staged ->
        DeckPickerUiState(
            categories = categoryDecks,
            loading = false,
            builtIns = fixed,
            saved = savedDecks,
            folders = folders.map {
                DeckEntry(
                    id = DeckId.Folder(it.bucketId),
                    itemCount = it.itemCount,
                    totalBytes = it.totalBytes,
                    undecidedCount = it.undecidedCount,
                    label = it.bucketName,
                    coverUri = it.coverUri,
                )
            },
            months = months.mapNotNull { row ->
                (DeckId.parse("month:${row.month}") as? DeckId.Month)?.let {
                    DeckEntry(it, row.itemCount, row.totalBytes, row.undecidedCount)
                }
            },
            staged = staged,
        )
    }
}

/** Which deck to offer once [pick]'s current one is finished. */
object NextDeck {
    /**
     * After a month the next older one, after a folder the next smaller one (each starting over from the top when there
     * is none), otherwise the first other deck. Only decks that still have something to sort.
     */
    fun pick(current: DeckId, decks: DeckPickerUiState): DeckEntry? {
        val siblings = when (current) {
            is DeckId.Month -> decks.months
            is DeckId.Folder -> decks.folders
            else -> emptyList()
        }
        val at = siblings.indexOfFirst { it.id == current }
        val ordered = siblings.drop(at + 1) + siblings.take(maxOf(at, 0))
        val others = decks.builtIns + decks.categories + decks.saved + decks.months + decks.folders
        return (ordered + others).firstOrNull { it.id != current && it.undecidedCount > 0 }
    }
}

@HiltViewModel
class DeckPickerViewModel @Inject constructor(
    decks: DeckList,
    preferences: UserPreferencesRepository,
    resolver: DeckResolver,
    repository: SwipeRepository,
) : ViewModel() {

    val uiState: StateFlow<DeckPickerUiState> = decks.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DeckPickerUiState())

    /** The deck last swiped in, while it exists and has cards left; null otherwise. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val lastDeck: StateFlow<DeckEntry?> = preferences.lastDeckKey.distinctUntilChanged()
        .flatMapLatest { key ->
            val deck = key?.let(DeckId::parse)?.let { resolver.resolve(it) } ?: return@flatMapLatest flowOf(null)
            repository.observeStats(deck.definition).map { s ->
                DeckEntry(deck.definition.id, s.itemCount, s.totalBytes, s.remainingCount, label = deck.label).takeIf { s.remainingCount > 0 }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
