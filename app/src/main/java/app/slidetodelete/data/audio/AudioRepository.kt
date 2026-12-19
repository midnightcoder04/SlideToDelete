package app.slidetodelete.data.audio

import androidx.sqlite.db.SimpleSQLiteQuery
import app.slidetodelete.data.browse.BrowseRepository
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.protect.StageOutcome
import app.slidetodelete.data.stats.FreedSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read side of the Audio screen plus its one write, staging. Like the browser it only writes decision tables; audio
 * is removed exclusively through Review and `data/delete` (MediaStore trash requests on the audio collection).
 */
@Singleton
class AudioRepository @Inject constructor(
    db: AppDatabase,
    private val browse: BrowseRepository,
) {
    private val dao = db.audioDao()

    fun observe(): Flow<AudioSnapshot> {
        val q = AudioQueries.rows()
        return dao.observeAudio(SimpleSQLiteQuery(q.sql, q.args.toTypedArray()))
            .map(AudioAnalysis::snapshot)
            .flowOn(Dispatchers.Default)
    }

    /** Stages [ids] for deletion (protected ones are skipped and counted). */
    suspend fun stage(ids: Collection<Long>): StageOutcome = browse.stageIds(ids, FreedSource.AUDIO_KEY)
}
