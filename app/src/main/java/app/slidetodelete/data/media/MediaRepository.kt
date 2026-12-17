package app.slidetodelete.data.media

import app.slidetodelete.data.db.MediaDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Read side of the media index for feature screens. Writes go through [MediaIndexer] only. */
@Singleton
class MediaRepository @Inject constructor(
    private val dao: MediaDao,
) {
    fun observeBreakdown(): Flow<MediaBreakdown> = dao.observeTypeTotals().map(MediaBreakdown::from)

    fun observeLargestFolders(limit: Int): Flow<List<FolderSummary>> =
        dao.observeLargestFolders(limit).map { rows -> rows.map { it.toSummary() } }
}
