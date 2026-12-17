package app.slidetodelete.feature.swipe

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.browse.CustomDeckRepository
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.data.swipe.definition
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    val staged: StagedTotal = StagedTotal(0, 0L),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DeckPickerViewModel @Inject constructor(
    repository: SwipeRepository,
    customDecks: CustomDeckRepository,
    clock: Clock,
) : ViewModel() {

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

    val uiState: StateFlow<DeckPickerUiState> = combine(
        builtIns,
        saved,
        repository.observeFolderDecks(),
        repository.observeMonthDecks(),
        repository.observeStagedTotal(),
    ) { fixed, savedDecks, folders, months, staged ->
        DeckPickerUiState(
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
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DeckPickerUiState())
}
