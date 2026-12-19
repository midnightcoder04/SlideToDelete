package app.slidetodelete.data.compress

import app.slidetodelete.data.media.MediaItem
import app.slidetodelete.data.media.MediaType
import java.time.Instant
import java.time.ZoneId

/** What auto-shrink works on. [key] is persisted; never change it. */
enum class AutoShrinkKinds(val key: String, val photos: Boolean, val videos: Boolean) {
    PHOTOS("photos", photos = true, videos = false),
    VIDEOS("videos", photos = false, videos = true),
    BOTH("both", photos = true, videos = true),
    ;

    companion object {
        val DEFAULT = PHOTOS
        fun fromKey(key: String?): AutoShrinkKinds = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** "Older than" for auto-shrink. [key] is persisted; never change it. */
enum class AutoShrinkAge(val key: String, val months: Long) {
    MONTHS_6("6m", 6),
    YEAR_1("1y", 12),
    YEARS_2("2y", 24),
    ;

    fun cutoffMillis(now: Instant, zone: ZoneId): Long = now.atZone(zone).minusMonths(months).toInstant().toEpochMilli()

    companion object {
        val DEFAULT = YEAR_1
        fun fromKey(key: String?): AutoShrinkAge = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** The Auto-shrink settings. Off by default. */
data class AutoShrinkSettings(
    val enabled: Boolean = false,
    val kinds: AutoShrinkKinds = AutoShrinkKinds.DEFAULT,
    val olderThan: AutoShrinkAge = AutoShrinkAge.DEFAULT,
)

/** What happens to the originals of automatically shrunk items (see [AutoShrinkPlanner.originalAction]). */
enum class AutoOriginalAction {
    /** "Keep both" is set: nothing to do; the summary only reports the saving. */
    KEEP,

    /**
     * "Move to trash" is set and the app holds MANAGE_MEDIA: tapping the summary notification opens the Compress screen,
     * which runs the trash request at once; with MANAGE_MEDIA the system completes it without a dialog.
     */
    TRASH_ON_OPEN,

    /** "Move to trash" without MANAGE_MEDIA: the originals wait; the notification opens the Compress screen to confirm. */
    REVIEW,
}

/** How the periodic auto-shrink run is scheduled (WorkManager constraints); null from [AutoShrinkPlanner.schedule] = cancelled. */
data class AutoShrinkSchedule(
    val intervalHours: Long,
    val requiresCharging: Boolean,
    val requiresDeviceIdle: Boolean,
    val requiresBatteryNotLow: Boolean,
    val requiresStorageNotLow: Boolean,
)

/**
 * Pure rules of auto-shrink: which items a night's run queues, what happens to their originals, and how the run is
 * scheduled. The run itself only queues normal compression jobs (marked automatic); the existing worker processes
 * them through the same verify-then-publish pipeline.
 */
object AutoShrinkPlanner {
    /** At most this many items are queued per run, so one night never queues thousands. */
    const val MAX_ITEMS_PER_RUN = 50

    /** ... and at most this many bytes of originals (videos dominate this). */
    const val MAX_BYTES_PER_RUN = 3_000_000_000L

    /** Largest candidates read from the index per run, before estimates and caps. */
    const val POOL = 400

    /** Fixed presets: photos only with the similarity-checked one, videos with the default preset. */
    val PHOTO_PRESET = PhotoPreset.LOOKS_IDENTICAL
    val VIDEO_PRESET = VideoPreset.DEFAULT

    /** The settings auto-shrink compresses with, whatever the user's defaults for manual batches are. */
    fun compression(originals: OriginalHandling) = CompressionSettings(
        videoPreset = VIDEO_PRESET,
        photoPreset = PHOTO_PRESET,
        photoMaxDimension = PhotoMaxDimension.ORIGINAL,
        originals = originals,
    )

    /**
     * The items to queue from [pool] (index rows already filtered by age, protection, staging and earlier attempts):
     * only the enabled kinds and only those dated before [cutoffMillis] (checked again here), ranked by estimated
     * saving, excluding [busy] ids and items with a compressed copy ([copied]), and capped by [MAX_ITEMS_PER_RUN] and
     * [MAX_BYTES_PER_RUN]. Nothing is queued when [freeBytes] does not leave room for the first item plus the reserve.
     */
    fun select(
        pool: List<MediaItem>,
        settings: AutoShrinkSettings,
        cutoffMillis: Long,
        hevc: Boolean,
        busy: Set<Long>,
        copied: Set<String>,
        freeBytes: Long,
        protectedIds: Set<Long> = emptySet(),
    ): List<Candidate> {
        if (!settings.enabled) return emptyList()
        val eligible = pool.filter { item ->
            item.id !in protectedIds && item.effectiveDateMillis < cutoffMillis && when (item.type) {
                MediaType.IMAGE -> settings.kinds.photos
                MediaType.VIDEO -> settings.kinds.videos
                MediaType.AUDIO -> false
            }
        }
        val ranked = CandidateEstimator.rank(eligible, compression(OriginalHandling.KEEP_BOTH), hevc, exclude = busy, copied = copied)
        val picked = ArrayList<Candidate>()
        var bytes = 0L
        for (candidate in ranked) {
            if (picked.size >= MAX_ITEMS_PER_RUN) break
            if (bytes + candidate.item.sizeBytes > MAX_BYTES_PER_RUN) continue
            picked += candidate
            bytes += candidate.item.sizeBytes
        }
        val first = picked.firstOrNull() ?: return emptyList()
        return if (CompressionPolicy.hasRoom(freeBytes, first.item.sizeBytes, first.estimatedBytes)) picked else emptyList()
    }

    /**
     * Originals of automatically shrunk items are never trashed in the background: a trash request is a PendingIntent
     * that must be started from an activity (MediaStore.createTrashRequest; MANAGE_MEDIA only skips the dialog), and
     * apps cannot start activities from the background. Never permanently deleted either, whatever "Skip trash" says.
     */
    fun originalAction(handling: OriginalHandling, canManageMedia: Boolean): AutoOriginalAction = when {
        handling == OriginalHandling.KEEP_BOTH -> AutoOriginalAction.KEEP
        canManageMedia -> AutoOriginalAction.TRASH_ON_OPEN
        else -> AutoOriginalAction.REVIEW
    }

    /** Once a day while charging and idle, with battery and storage not low; null (cancel) when switched off. */
    fun schedule(settings: AutoShrinkSettings): AutoShrinkSchedule? =
        if (!settings.enabled) {
            null
        } else {
            AutoShrinkSchedule(
                intervalHours = 24,
                requiresCharging = true,
                requiresDeviceIdle = true,
                requiresBatteryNotLow = true,
                requiresStorageNotLow = true,
            )
        }
}
