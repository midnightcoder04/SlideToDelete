package app.slidetodelete.data.compress

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.db.AutoShrinkAttemptEntity
import app.slidetodelete.data.db.CompressDao
import app.slidetodelete.data.db.toModel
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.storage.DeviceStorageRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The nightly auto-shrink run: picks old photos and/or videos ([AutoShrinkPlanner.select] over
 * [CompressDao.autoCandidates], which already leaves out protected, staged, already compressed and already tried
 * items), queues them as ordinary compression jobs marked automatic, and starts the compression worker, which
 * processes them (only while charging) through the usual verify-then-publish pipeline. It never touches a file
 * itself, and never an original.
 */
@HiltWorker
class AutoShrinkWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val preferences: UserPreferencesRepository,
    private val dao: CompressDao,
    private val repository: CompressionRepository,
    private val scheduler: CompressionScheduler,
    private val storage: DeviceStorageRepository,
    private val access: AccessRepository,
    private val clock: Clock,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val settings = preferences.autoShrinkSettings.first()
        if (!settings.enabled || !access.hasMediaAccess() || !access.hasOriginalMediaAccess()) return Result.success()
        val cutoff = settings.olderThan.cutoffMillis(clock.instant(), clock.zone)
        val pool = dao.autoCandidates(
            photos = settings.kinds.photos,
            videos = settings.kinds.videos,
            minPhotoBytes = PhotoMath.MIN_PHOTO_BYTES,
            cutoffMillis = cutoff,
            limit = AutoShrinkPlanner.POOL,
        ).map { it.toModel() }
        val picked = AutoShrinkPlanner.select(
            pool = pool,
            settings = settings,
            cutoffMillis = cutoff,
            hevc = repository.hevcAvailable,
            busy = repository.observeBusyIds().first(),
            copied = repository.observeCopiedKeys().first(),
            freeBytes = storage.read().freeBytes,
        )
        if (picked.isEmpty()) return Result.success()
        val originals = preferences.compressionSettings.first().originals
        val added = repository.enqueue(picked.map { it.item }, AutoShrinkPlanner.compression(originals), automatic = true, start = false)
        val now = clock.millis()
        dao.recordAutoAttempts(picked.map { AutoShrinkAttemptEntity(it.item.id, it.item.sizeBytes, it.item.dateModifiedSeconds, now) })
        // A queue the user paused stays paused; the items wait in it.
        if (added > 0 && preferences.compressQueueMode.first() != QueueMode.PAUSED) scheduler.start()
        return Result.success()
    }
}

/** Keeps the periodic auto-shrink run in line with the settings ([AutoShrinkPlanner.schedule]). */
@Singleton
class AutoShrinkScheduler @Inject constructor(
    private val workManager: WorkManager,
) {
    fun sync(settings: AutoShrinkSettings) {
        val schedule = AutoShrinkPlanner.schedule(settings)
        if (schedule == null) {
            workManager.cancelUniqueWork(UNIQUE)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiresCharging(schedule.requiresCharging)
            .setRequiresDeviceIdle(schedule.requiresDeviceIdle)
            .setRequiresBatteryNotLow(schedule.requiresBatteryNotLow)
            .setRequiresStorageNotLow(schedule.requiresStorageNotLow)
            .build()
        workManager.enqueueUniquePeriodicWork(
            UNIQUE,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<AutoShrinkWorker>(schedule.intervalHours, TimeUnit.HOURS).setConstraints(constraints).build(),
        )
    }

    private companion object {
        const val UNIQUE = "auto-shrink"
    }
}
