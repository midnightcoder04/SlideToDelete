package app.slidetodelete

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import app.slidetodelete.data.delete.FileTrashScheduler
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.reminders.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class SlideToDeleteApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var fileTrashScheduler: FileTrashScheduler
    @Inject lateinit var reminderScheduler: ReminderScheduler
    @Inject lateinit var preferences: UserPreferencesRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Daily purge of the app-managed trash (30-day retention); keeps an existing schedule.
        fileTrashScheduler.ensureScheduled()
        // Reminders (off by default): make WorkManager's schedule match the settings, e.g. after a restore.
        // WorkManager itself keeps periodic work across reboots and app updates.
        appScope.launch { reminderScheduler.sync(preferences.reminderSettings.first()) }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    /** Coil loads content:// thumbnails; the video decoder grabs a frame for video items. No network fetcher. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .build()
}
