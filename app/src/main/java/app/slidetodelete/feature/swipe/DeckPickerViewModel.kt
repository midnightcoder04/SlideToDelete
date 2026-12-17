package app.slidetodelete.feature.swipe

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.data.swipe.SwipeRepository
import app.slidetodelete.data.swipe.definition
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId
import javax.inject.Inject

/** One row in the picker. [coverUri] is set for folders. */
data class DeckEntry(
    val id: DeckId,
    val itemCount: Int,
    val totalBytes: Long,
    val undecidedCount: Int,
    val folderName: String? = null,
    val coverUri: String? = null,
)

data class DeckPickerUiState(
    val loading: Boolean = true,
    val builtIns: List<DeckEntry> = emptyList(),
    val folders: List<DeckEntry> = emptyList(),
    val months: List<DeckEntry> = emptyList(),
    val staged: StagedTotal = StagedTotal(0, 0L),
)

@HiltViewModel
class DeckPickerViewModel @Inject constructor(
    repository: SwipeRepository,
) : ViewModel() {

    private val zone = ZoneId.systemDefault()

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
        repository.observeFolderDecks(),
        repository.observeMonthDecks(),
        repository.observeStagedTotal(),
    ) { fixed, folders, months, staged ->
        DeckPickerUiState(
            loading = false,
            builtIns = fixed,
            folders = folders.map {
                DeckEntry(
                    id = DeckId.Folder(it.bucketId),
                    itemCount = it.itemCount,
                    totalBytes = it.totalBytes,
                    undecidedCount = it.undecidedCount,
                    folderName = it.bucketName,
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
