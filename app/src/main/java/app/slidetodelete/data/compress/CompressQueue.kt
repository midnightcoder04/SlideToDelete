package app.slidetodelete.data.compress

import app.slidetodelete.data.db.CompressJobEntity

/** State of one queued item. Stored by name; never rename. */
enum class JobState {
    QUEUED, RUNNING, DONE, SKIPPED, FAILED, CANCELLED;

    val finished: Boolean get() = this == DONE || this == SKIPPED || this == FAILED || this == CANCELLED
}

/** What a queued item produces. Stored by name in `compress_job.kind` (schema v9); never rename. */
enum class JobKind {
    /** A re-encoded, smaller copy (`<name>_compressed.<ext>`). */
    COMPRESS,

    /** A motion photo's still without the embedded clip (`<name>_still.jpg`), not re-encoded. */
    MOTION_STILL,

    /** A video cut to the kept range (`<name>_trimmed.mp4`). */
    TRIM,
}

/** What has happened to the original of an item. Stored by name; never rename. */
enum class OriginalState {
    /** Nothing was done to the original (every state except DONE stays here). */
    UNTOUCHED,

    /** A verified copy exists and the setting is "move originals to trash": waiting for the user's trash request. */
    AWAITING_TRASH,

    /** Kept on purpose (setting "keep both"), or kept because the copy disappeared before the original was trashed. */
    KEPT,

    /** Moved to the system trash through DeletionEngine. */
    TRASHED,

    /**
     * A trimmed copy exists and the user has not yet answered whether the original goes to the trash (trimming
     * removes content, so it is asked once per item instead of following the setting silently).
     */
    AWAITING_DECISION,
}

/** The queue's control mode, persisted in preferences. Stored by name; never rename. */
enum class QueueMode {
    /** Work runs whenever items are queued. */
    ACTIVE,

    /** The user paused; queued items wait. */
    PAUSED,

    /** Stopped before an item because free space was low; queued items wait. */
    LOW_SPACE,

    /** The user cancelled; an interrupted item becomes CANCELLED rather than going back to the queue. */
    CANCELLING,
}

/** The result of processing one item. */
sealed interface JobOutcome {
    /** [reencoded]: a trim had to re-encode the whole clip (it could not keep the original frames). */
    data class Done(val outputUri: String, val outputBytes: Long, val reencoded: Boolean = false) : JobOutcome
    data class Skipped(val reason: SkipReason) : JobOutcome
    data class Failed(val reason: FailReason) : JobOutcome
}

/** What the worker should do next. */
enum class NextStep { RUN, STOP_PAUSED, STOP_CANCELLED, STOP_LOW_SPACE, FINISHED }

/**
 * The queue state machine, pure. Invariant (tested): an item's original leaves [OriginalState.UNTOUCHED] only via
 * [finish] with [JobOutcome.Done], i.e. after the output was verified and published; pause, cancel, low space,
 * crash recovery and every failure leave it untouched.
 */
object CompressQueue {
    /** Process deaths tolerated mid-item before the item is failed instead of retried. */
    const val MAX_ATTEMPTS = 2

    fun start(job: CompressJobEntity, now: Long): CompressJobEntity {
        require(job.state == JobState.QUEUED) { "only queued items start (was ${job.state})" }
        return job.copy(state = JobState.RUNNING, attempts = job.attempts + 1, reason = null, updatedAtMillis = now)
    }

    /** Records [outputUri] the moment the new media item exists, before any byte is written to it. */
    fun outputCreated(job: CompressJobEntity, outputUri: String, now: Long): CompressJobEntity {
        require(job.state == JobState.RUNNING) { "output only for running items" }
        return job.copy(outputUri = outputUri, updatedAtMillis = now)
    }

    fun finish(job: CompressJobEntity, outcome: JobOutcome, handling: OriginalHandling, now: Long): CompressJobEntity {
        require(job.state == JobState.RUNNING) { "only running items finish (was ${job.state})" }
        return when (outcome) {
            is JobOutcome.Done -> job.copy(
                state = JobState.DONE,
                outputUri = outcome.outputUri,
                outputSizeBytes = outcome.outputBytes,
                originalState = when {
                    job.kind == JobKind.TRIM -> OriginalState.AWAITING_DECISION
                    handling == OriginalHandling.TRASH -> OriginalState.AWAITING_TRASH
                    else -> OriginalState.KEPT
                },
                reason = if (job.kind == JobKind.TRIM && outcome.reencoded) CompressJobEntity.TRIM_REENCODED else null,
                updatedAtMillis = now,
            )
            // Any partial output was discarded by the pipeline; the record forgets it.
            is JobOutcome.Skipped -> job.copy(state = JobState.SKIPPED, reason = outcome.reason.name, outputUri = null, updatedAtMillis = now)
            is JobOutcome.Failed -> job.copy(state = JobState.FAILED, reason = outcome.reason.name, outputUri = null, updatedAtMillis = now)
        }
    }

    /**
     * The running item was interrupted (pause, cancel, system stop). Its partial output has been discarded. With
     * [QueueMode.CANCELLING] it is cancelled; otherwise it goes back to the queue, attempts unchanged.
     */
    fun interrupt(job: CompressJobEntity, mode: QueueMode, now: Long): CompressJobEntity {
        if (job.state != JobState.RUNNING) return job
        return if (mode == QueueMode.CANCELLING) {
            job.copy(state = JobState.CANCELLED, outputUri = null, updatedAtMillis = now)
        } else {
            job.copy(state = JobState.QUEUED, outputUri = null, attempts = (job.attempts - 1).coerceAtLeast(0), updatedAtMillis = now)
        }
    }

    /**
     * A RUNNING item found when no worker is running: the process died mid-item. The caller removes the partial
     * output recorded in [CompressJobEntity.outputUri] first. Retried until [MAX_ATTEMPTS], then failed.
     */
    fun recoverAfterCrash(job: CompressJobEntity, now: Long): CompressJobEntity {
        if (job.state != JobState.RUNNING) return job
        return if (job.attempts >= MAX_ATTEMPTS) {
            job.copy(state = JobState.FAILED, reason = FailReason.INTERRUPTED.name, outputUri = null, updatedAtMillis = now)
        } else {
            job.copy(state = JobState.QUEUED, outputUri = null, updatedAtMillis = now)
        }
    }

    /** User cancel: every queued item is cancelled. Running items are handled by [interrupt]. */
    fun cancelQueued(job: CompressJobEntity, now: Long): CompressJobEntity =
        if (job.state == JobState.QUEUED) job.copy(state = JobState.CANCELLED, updatedAtMillis = now) else job

    /** The original went to the system trash (DeletionEngine confirmed it is gone). */
    fun originalTrashed(job: CompressJobEntity, now: Long): CompressJobEntity {
        require(job.state == JobState.DONE && job.originalState == OriginalState.AWAITING_TRASH) { "nothing to trash" }
        return job.copy(originalState = OriginalState.TRASHED, updatedAtMillis = now)
    }

    /** The copy disappeared before the original was trashed: the original must stay. */
    fun outputMissing(job: CompressJobEntity, now: Long): CompressJobEntity =
        if (job.originalState == OriginalState.AWAITING_TRASH || job.originalState == OriginalState.AWAITING_DECISION) {
            job.copy(originalState = OriginalState.KEPT, updatedAtMillis = now)
        } else {
            job
        }

    /** The user answered the one question a trim asks: [trash] moves the original to "waiting for the trash request". */
    fun decided(job: CompressJobEntity, trash: Boolean, now: Long): CompressJobEntity {
        require(job.state == JobState.DONE && job.originalState == OriginalState.AWAITING_DECISION) { "nothing to decide" }
        return job.copy(originalState = if (trash) OriginalState.AWAITING_TRASH else OriginalState.KEPT, updatedAtMillis = now)
    }

    /** Decides before each item. [hasRoom] is the free-space check for the next item. */
    fun nextStep(mode: QueueMode, hasQueued: Boolean, hasRoom: Boolean): NextStep = when {
        mode == QueueMode.CANCELLING -> NextStep.STOP_CANCELLED
        mode == QueueMode.PAUSED -> NextStep.STOP_PAUSED
        !hasQueued -> NextStep.FINISHED
        !hasRoom -> NextStep.STOP_LOW_SPACE
        else -> NextStep.RUN
    }
}
