package app.slidetodelete.data.delete

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import javax.inject.Inject

/** How much space the trash still takes: Android's own (photos, videos, audio) and the app's trash for other files. */
class TrashSpace @Inject constructor(private val engine: DeletionEngine, private val files: FileDeletionEngine) {

    /**
     * Bytes in both. Android's trash is read again for every value of [visits], because gallery apps and its 30 day limit
     * change it from outside.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(visits: Flow<*>): Flow<Long> = combine(
        visits.mapLatest { mediaBytes() },
        files.observeTrashed().map { records -> records.sumOf { it.sizeBytes } },
    ) { media, other -> media + other }.distinctUntilChanged()

    private suspend fun mediaBytes(): Long = try {
        engine.loadTrash().sumOf { it.sizeBytes }
    } catch (_: SecurityException) {
        0L // No access to photos (any more): nothing to offer.
    }

    companion object {
        /** Less than this is not worth a line on Home. */
        const val WORTH_EMPTYING_BYTES = 100_000_000L
    }
}
