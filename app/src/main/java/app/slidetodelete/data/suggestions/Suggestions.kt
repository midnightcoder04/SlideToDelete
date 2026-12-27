package app.slidetodelete.data.suggestions

import app.slidetodelete.data.apps.AppEntry
import app.slidetodelete.data.db.MediaSql
import app.slidetodelete.data.smart.ChatApp
import app.slidetodelete.data.smart.ChatMediaClassifier
import app.slidetodelete.data.swipe.DeckQueryBuilder
import app.slidetodelete.data.swipe.MediaKind
import app.slidetodelete.data.swipe.SqlQuery
import kotlinx.serialization.Serializable

/** The "quick wins" Home can suggest. Each opens an existing screen. */
enum class SuggestionKind { DUPLICATES, OLD_SCREENSHOTS, LARGE_VIDEOS, CHAT_MEDIA, UNUSED_APPS, DUPLICATE_FILES }

/** One quick win: [count] items (or apps) totalling [bytes]. [apps] names the chat apps for CHAT_MEDIA. */
@Serializable
data class Suggestion(val kind: SuggestionKind, val count: Int, val bytes: Long, val apps: List<ChatApp> = emptyList())

/** An access that would unlock more suggestions; Home shows at most one, gently. */
enum class SuggestionPrompt { USAGE_ACCESS }

@Serializable
data class SuggestionStrip(val items: List<Suggestion>, val prompt: SuggestionPrompt?) {
    companion object {
        val Empty = SuggestionStrip(emptyList(), null)
    }
}

/** What the cheap queries and caches currently know; null means "not known" (not computed or not readable). */
data class SuggestionInputs(
    val duplicates: Suggestion? = null,
    val oldScreenshots: Suggestion? = null,
    val largeVideos: Suggestion? = null,
    val chat: Suggestion? = null,
    val unusedApps: Suggestion? = null,
    /** From the duplicate-file hash cache of the last scan; only offered while folder or all-files access exists. */
    val duplicateFiles: Suggestion? = null,
    val fileAccess: Boolean = false,
    val mediaAccess: Boolean,
    val usageAccess: Boolean,
    val promptDismissed: Boolean,
)

object SuggestionRanker {
    /** At most this many chips; the strip is a nudge, not a second cleanup hub. */
    const val MAX_ITEMS = 5

    /**
     * Ranks by reclaimable bytes (then count, then kind for a stable order). Empty suggestions are dropped; media
     * suggestions need media access, the unused-apps one needs usage access. Without usage access a single prompt is
     * offered instead, unless the user dismissed it.
     */
    fun rank(inputs: SuggestionInputs): SuggestionStrip {
        val media = if (inputs.mediaAccess) listOfNotNull(inputs.duplicates, inputs.oldScreenshots, inputs.largeVideos, inputs.chat) else emptyList()
        val apps = if (inputs.usageAccess) listOfNotNull(inputs.unusedApps) else emptyList()
        val files = if (inputs.fileAccess) listOfNotNull(inputs.duplicateFiles) else emptyList()
        val items = (media + apps + files)
            .filter { it.count > 0 && it.bytes > 0 }
            .sortedWith(compareByDescending<Suggestion> { it.bytes }.thenByDescending { it.count }.thenBy { it.kind.ordinal })
            .take(MAX_ITEMS)
        val prompt = if (!inputs.usageAccess && inputs.mediaAccess && !inputs.promptDismissed) SuggestionPrompt.USAGE_ACCESS else null
        return SuggestionStrip(items, prompt)
    }

    /**
     * Exact duplicates from (hash, isKept) rows of hash groups with more than one member. Conservative: each group
     * keeps one copy plus every copy the user marked keep, so the count never exceeds what the duplicates view
     * offers to stage.
     */
    fun duplicates(rows: List<HashRow>): Suggestion {
        var count = 0
        var bytes = 0L
        rows.groupBy { it.hash }.values.forEach { group ->
            if (group.size < 2) return@forEach
            val kept = group.count { it.isKept }
            val removable = (group.size - 1 - kept).coerceAtLeast(0)
            count += removable
            bytes += removable * group.first().sizeBytes
        }
        return Suggestion(SuggestionKind.DUPLICATES, count, bytes)
    }

    /** Chat-app media from per-folder totals, classified with the same rules as the chat-media cleanup. */
    fun chat(folders: List<FolderTotalRow>): Suggestion {
        val byApp = HashMap<ChatApp, Long>()
        var count = 0
        var bytes = 0L
        for (f in folders) {
            val app = ChatMediaClassifier.classify(f.relativePath, mimeType = null, isVideo = false)?.app ?: continue
            count += f.count
            bytes += f.bytes
            byApp[app] = (byApp[app] ?: 0L) + f.bytes
        }
        val apps = byApp.entries.sortedByDescending { it.value }.map { it.key }.take(2)
        return Suggestion(SuggestionKind.CHAT_MEDIA, count, bytes, apps)
    }

    /** Apps (not system, not this app) idle for at least [idleDays], from a list the apps screen already loaded. */
    fun unusedApps(apps: List<AppEntry>, nowMillis: Long, idleDays: Int = UNUSED_DAYS): Suggestion {
        val cutoff = nowMillis - idleDays * DAY_MILLIS
        val idle = apps.filter { !it.isSystem && !it.isSelf && it.lastActivityMillis in 1..cutoff }
        return Suggestion(SuggestionKind.UNUSED_APPS, idle.size, idle.sumOf { it.totalBytes })
    }

    const val UNUSED_DAYS = 90
    const val LARGE_VIDEO_BYTES = 500_000_000L
    private const val DAY_MILLIS = 24L * 60 * 60 * 1000
}

data class HashRow(val hash: String, val sizeBytes: Long, val isKept: Boolean)

data class FolderTotalRow(val relativePath: String?, val count: Int, val bytes: Long)

/**
 * Aggregate queries over the index and the analysis cache. All are single indexed reads; none starts a scan or an
 * analysis. Only photos and videos count ([MediaSql.IS_VISUAL]). Staged items are left out (they already wait in
 * Review), and so are kept and protected items except inside duplicate groups, mirroring the cleanup hub.
 */
object SuggestionQueries {
    private const val NOT_STAGED = "NOT EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id)"
    private const val NOT_KEPT = "NOT EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id)"
    private const val NOT_PROTECTED = MediaSql.NOT_PROTECTED

    /**
     * Rows of exact-duplicate groups: hashes read from original bytes (hash_source = 1) shared by 2+ live photos or
     * videos. A protected copy counts as kept (`is_kept`): it is never offered, so the count stays conservative.
     */
    fun duplicateRows(): SqlQuery = SqlQuery(
        "WITH h AS (SELECT a.full_hash AS hash, m.size_bytes AS size_bytes, " +
            "(EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id) OR ${MediaSql.IS_PROTECTED}) AS is_kept " +
            "FROM media_item m JOIN media_analysis a ON a.media_id = m.id AND a.size_bytes = m.size_bytes " +
            "AND a.date_modified_seconds = m.date_modified_seconds " +
            "WHERE ${MediaSql.IS_VISUAL} AND a.hash_source = 1 AND a.full_hash IS NOT NULL AND $NOT_STAGED) " +
            "SELECT hash, size_bytes, is_kept FROM h WHERE hash IN (SELECT hash FROM h GROUP BY hash HAVING COUNT(*) > 1)",
        emptyList(),
    )

    /** Count and bytes of screenshots (images) older than [cutoffMillis] (effective date), not kept, staged or protected. */
    fun oldScreenshots(cutoffMillis: Long): SqlQuery = SqlQuery(
        "SELECT COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes FROM media_item m " +
            "WHERE ${DeckQueryBuilder.kindClause(MediaKind.SCREENSHOT)} AND ${MediaSql.EFFECTIVE_DATE} < ? AND $NOT_KEPT AND $NOT_STAGED " +
            "AND $NOT_PROTECTED",
        listOf(cutoffMillis),
    )

    /** Count and bytes of videos of at least [minBytes], not kept, staged or protected. */
    fun largeVideos(minBytes: Long): SqlQuery = SqlQuery(
        "SELECT COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes FROM media_item m " +
            "WHERE m.media_type = 'VIDEO' AND m.size_bytes >= ? AND $NOT_KEPT AND $NOT_STAGED AND $NOT_PROTECTED",
        listOf(minBytes),
    )

    /**
     * Per-folder totals of photos and videos not kept, staged or protected; classified into chat apps in Kotlin.
     * Chat audio (voice notes) is the Audio screen's business, not this photo-and-video hint.
     */
    fun folderTotals(): SqlQuery = SqlQuery(
        "SELECT m.relative_path AS relative_path, COUNT(*) AS item_count, COALESCE(SUM(m.size_bytes), 0) AS total_bytes " +
            "FROM media_item m WHERE ${MediaSql.IS_VISUAL} AND $NOT_KEPT AND $NOT_STAGED AND $NOT_PROTECTED GROUP BY m.relative_path",
        emptyList(),
    )
}
