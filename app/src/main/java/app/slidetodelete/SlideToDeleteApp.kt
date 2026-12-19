package app.slidetodelete

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import app.slidetodelete.data.compress.AutoShrinkScheduler
import app.slidetodelete.data.delete.FileTrashScheduler
import app.slidetodelete.data.prefs.UserPreferencesRepository
import app.slidetodelete.data.reminders.ReminderScheduler
import app.slidetodelete.ui.components.MediaThumbnail
import app.slidetodelete.ui.components.MediaThumbnailFetcher
import app.slidetodelete.ui.components.MediaThumbnailKeyer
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
    @Inject lateinit var autoShrinkScheduler: AutoShrinkScheduler

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Daily purge of the app-managed trash (30-day retention); keeps an existing schedule.
        fileTrashScheduler.ensureScheduled()
        // Reminders (off by default): make WorkManager's schedule match the settings, e.g. after a restore.
        // WorkManager itself keeps periodic work across reboots and app updates.
        appScope.launch { reminderScheduler.sync(preferences.reminderSettings.first()) }
        // Auto-shrink (off by default): the same, for the nightly run.
        appScope.launch { autoShrinkScheduler.sync(preferences.autoShrinkSettings.first()) }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    /**
     * Coil loads content:// images; the video decoder grabs a frame for video items in full-size views. Grid cells use
     * [MediaThumbnail], served from MediaStore's thumbnail cache. No network fetcher.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(MediaThumbnailFetcher.Factory(), MediaThumbnail::class)
                add(MediaThumbnailKeyer(), MediaThumbnail::class)
                add(VideoFrameDecoder.Factory())
            }
            .build()
}
