package app.slidetodelete.data.reset

import app.slidetodelete.data.analysis.MediaAnalysisScheduler
import app.slidetodelete.data.compress.AutoShrinkScheduler
import app.slidetodelete.data.compress.AutoShrinkSettings
import app.slidetodelete.data.compress.JobState
import app.slidetodelete.data.db.AppDatabase
import app.slidetodelete.data.files.FilesRepository
import app.slidetodelete.data.map.StorageMapRepository
import app.slidetodelete.data.media.MediaIndexScheduler
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.reminders.ReminderScheduler
import app.slidetodelete.data.reminders.ReminderSettings
import app.slidetodelete.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Reset all app data" (see [ResetScope] for exactly what is and is not cleared). Deletes database rows and
 * preferences only: no user file is touched, nothing is moved to or removed from either trash.
 */
@Singleton
class AppDataResetter @Inject constructor(
    private val db: AppDatabase,
    private val preferences: UserPreferencesRepository,
    private val storageMap: StorageMapRepository,
    private val files: FilesRepository,
    private val analysis: MediaAnalysisScheduler,
    private val index: MediaIndexScheduler,
    private val reminders: ReminderScheduler,
    private val autoShrink: AutoShrinkScheduler,
    private val widgets: WidgetUpdater,
) {
    /**
     * A compression batch or a move that is queued or running owns output files and originals in flight; reset waits
     * until it is stopped or finished rather than losing track of them.
     */
    suspend fun compressionActive(): Boolean = withContext(Dispatchers.IO) {
        val dao = db.compressDao()
        // Moves own temp files on the drive and phone copies in flight, likewise.
        dao.queuedCount() > 0 || dao.withState(JobState.RUNNING).isNotEmpty() || db.moveDao().activeCount() > 0
    }

    suspend fun reset() = withContext(Dispatchers.IO) {
        check(!compressionActive()) { "stop compression before resetting" }
        analysis.cancel()
        db.runInTransaction {
            val sql = db.openHelper.writableDatabase
            ResetScope.statements.forEach(sql::execSQL)
        }
        preferences.resetAll()
        reminders.sync(ReminderSettings())
        autoShrink.sync(AutoShrinkSettings())
        storageMap.forget()
        files.invalidate()
        widgets.requestUpdate()
        // The media index is rebuilt from MediaStore (read-only).
        index.requestSync()
    }
}
