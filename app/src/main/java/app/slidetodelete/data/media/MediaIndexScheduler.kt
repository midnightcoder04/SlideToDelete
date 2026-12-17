package app.slidetodelete.data.media

import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/** UI-facing indexing state derived from WorkManager. */
data class IndexingState(
    val running: Boolean,
    val phase: IndexProgress.Phase?,
    val processed: Int,
    val total: Int,
) {
    /** 0..1 when the total is known, null for an indeterminate indicator. */
    val fraction: Float? get() = if (total > 0) (processed.toFloat() / total).coerceIn(0f, 1f) else null

    companion object {
        val Idle = IndexingState(running = false, phase = null, processed = 0, total = 0)
    }
}

@Singleton
class MediaIndexScheduler @Inject constructor(
    private val workManager: WorkManager,
    private val source: MediaStoreSource,
) {
    /**
     * Queues an index sync. By default a sync that is already queued or running wins (KEEP). With
     * [afterCurrent] the new sync is appended so changes that land mid-run are still picked up.
     */
    fun requestSync(afterCurrent: Boolean = false) {
        workManager.enqueueUniqueWork(
            UNIQUE_SYNC,
            if (afterCurrent) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<MediaIndexWorker>().addTag(TAG_SYNC).build(),
        )
    }

    /** Arms a content-URI trigger on the images and videos collections. Safe to call repeatedly. */
    fun watchForChanges(rearm: Boolean = false) {
        val constraints = Constraints.Builder().apply {
            source.observedUris.forEach { addContentUriTrigger(it, triggerForDescendants = true) }
            setTriggerContentUpdateDelay(5.seconds.toJavaDuration())
            setTriggerContentMaxDelay(30.seconds.toJavaDuration())
        }.build()
        workManager.enqueueUniqueWork(
            UNIQUE_WATCH,
            // From inside the running watcher, append so the new trigger starts once this run ends.
            if (rearm) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<MediaChangeWorker>().setConstraints(constraints).build(),
        )
    }

    val indexingState: Flow<IndexingState> =
        workManager.getWorkInfosForUniqueWorkFlow(UNIQUE_SYNC)
            .map { infos -> infos.toIndexingState() }
            .distinctUntilChanged()

    private fun List<WorkInfo>.toIndexingState(): IndexingState {
        val running = firstOrNull { it.state == WorkInfo.State.RUNNING }
        if (running != null) {
            val data = running.progress
            return IndexingState(
                running = true,
                phase = data.getString(MediaIndexWorker.KEY_PHASE)
                    ?.let { name -> IndexProgress.Phase.entries.firstOrNull { it.name == name } },
                processed = data.getInt(MediaIndexWorker.KEY_PROCESSED, 0),
                total = data.getInt(MediaIndexWorker.KEY_TOTAL, 0),
            )
        }
        val pending = any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
        return if (pending) IndexingState(running = true, phase = null, processed = 0, total = 0) else IndexingState.Idle
    }

    private companion object {
        const val UNIQUE_SYNC = "media-index-sync"
        const val UNIQUE_WATCH = "media-index-watch"
        const val TAG_SYNC = "media-index"
    }
}
