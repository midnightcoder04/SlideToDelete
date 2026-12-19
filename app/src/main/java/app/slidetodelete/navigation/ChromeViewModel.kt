package app.slidetodelete.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slidetodelete.data.db.StagedTotal
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.swipe.SwipeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** State of the app chrome around every screen: what the "Review" pill shows (staged media plus staged files). */
@HiltViewModel
class ChromeViewModel @Inject constructor(
    swipeRepository: SwipeRepository,
    filesRepository: FilesRepository,
) : ViewModel() {
    val staged: StateFlow<StagedTotal> =
        combine(swipeRepository.observeStagedTotal(), filesRepository.observeStagedTotal()) { media, files ->
            StagedTotal(media.itemCount + files.itemCount, media.totalBytes + files.totalBytes)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StagedTotal(0, 0L))
}
