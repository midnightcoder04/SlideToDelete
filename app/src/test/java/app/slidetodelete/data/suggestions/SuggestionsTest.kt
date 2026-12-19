package app.slidetodelete.data.suggestions

import app.slidetodelete.data.apps.AppEntry
import app.slidetodelete.data.db.SchemaDb
import app.slidetodelete.data.media.MediaType
import app.slidetodelete.data.smart.ChatApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SuggestionsTest {

    private val db = SchemaDb(12)

    @After fun tearDown() = db.close()

    private fun s(kind: SuggestionKind, count: Int, bytes: Long) = Suggestion(kind, count, bytes)

    private fun inputs(media: Boolean = true, usage: Boolean = true, dismissed: Boolean = false) = SuggestionInputs(
        duplicates = s(SuggestionKind.DUPLICATES, 312, 1_800),
        oldScreenshots = s(SuggestionKind.OLD_SCREENSHOTS, 40, 640),
        largeVideos = s(SuggestionKind.LARGE_VIDEOS, 0, 0),
        chat = s(SuggestionKind.CHAT_MEDIA, 900, 3_200),
        unusedApps = s(SuggestionKind.UNUSED_APPS, 6, 2_000),
        mediaAccess = media,
        usageAccess = usage,
        promptDismissed = dismissed,
    )

    @Test fun rankedByReclaimableSizeAndEmptyOnesHidden() {
        val strip = SuggestionRanker.rank(inputs())
        assertEquals(
            listOf(SuggestionKind.CHAT_MEDIA, SuggestionKind.UNUSED_APPS, SuggestionKind.DUPLICATES, SuggestionKind.OLD_SCREENSHOTS),
            strip.items.map { it.kind },
        )
        assertNull(strip.prompt)
    }

    @Test fun tieBreaksAreStable() {
        val strip = SuggestionRanker.rank(
            SuggestionInputs(
                duplicates = s(SuggestionKind.DUPLICATES, 1, 100),
                oldScreenshots = s(SuggestionKind.OLD_SCREENSHOTS, 5, 100),
                mediaAccess = true,
                usageAccess = true,
                promptDismissed = false,
            ),
        )
        assertEquals(listOf(SuggestionKind.OLD_SCREENSHOTS, SuggestionKind.DUPLICATES), strip.items.map { it.kind })
    }

    @Test fun withoutUsageAccessAppsAreHiddenAndOnePromptShown() {
        val strip = SuggestionRanker.rank(inputs(usage = false))
        assertEquals(false, strip.items.any { it.kind == SuggestionKind.UNUSED_APPS })
        assertEquals(SuggestionPrompt.USAGE_ACCESS, strip.prompt)
        assertNull(SuggestionRanker.rank(inputs(usage = false, dismissed = true)).prompt)
    }

    @Test fun withoutMediaAccessNoMediaSuggestionsAndNoPrompt() {
        val strip = SuggestionRanker.rank(inputs(media = false))
        assertEquals(listOf(SuggestionKind.UNUSED_APPS), strip.items.map { it.kind })
        assertNull(SuggestionRanker.rank(inputs(media = false, usage = false)).prompt)
    }

    @Test fun duplicatesKeepOneCopyAndEveryKeptCopy() {
        val rows = listOf(
            HashRow("a", 10, false), HashRow("a", 10, false), HashRow("a", 10, false), // 2 removable
            HashRow("b", 7, true), HashRow("b", 7, false), // kept one stays, plus one keeper: 0
            HashRow("c", 5, false), // single: ignored
        )
        assertEquals(Suggestion(SuggestionKind.DUPLICATES, 2, 20), SuggestionRanker.duplicates(rows))
    }

    @Test fun chatMediaUsesTheChatClassifierAndNamesTheBiggestApps() {
        val chat = SuggestionRanker.chat(
            listOf(
                FolderTotalRow("WhatsApp/Media/WhatsApp Images/", 10, 3_000),
                FolderTotalRow("Android/media/org.telegram.messenger/Telegram/Telegram Images/", 4, 500),
                FolderTotalRow("Pictures/Signal/", 1, 100),
                FolderTotalRow("DCIM/Camera/", 99, 99_999),
                FolderTotalRow(null, 3, 3),
            ),
        )
        assertEquals(15, chat.count)
        assertEquals(3_600L, chat.bytes)
        assertEquals(listOf(ChatApp.WHATSAPP, ChatApp.TELEGRAM), chat.apps)
    }

    @Test fun unusedAppsLeaveOutSystemSelfAndRecentlyUsed() {
        val day = 86_400_000L
        val now = 1_000 * day
        fun app(pkg: String, lastUsed: Long?, system: Boolean = false, self: Boolean = false) =
            AppEntry(pkg, pkg, system, self, 100, 50, 0, lastUsed, installedMillis = day)
        val result = SuggestionRanker.unusedApps(
            listOf(
                app("old", now - 120 * day),
                app("recent", now - 10 * day),
                app("sys", now - 400 * day, system = true),
                app("me", now - 400 * day, self = true),
                app("never", null), // never used: last activity is the install, long ago
            ),
            now,
        )
        assertEquals(2, result.count)
        assertEquals(300L, result.bytes)
    }

    // --- The SQL against the real v6 schema ----------------------------------------------------------------

    private fun hashed(id: Long, hash: String, size: Long, source: Int = 1) {
        db.media(id, size = size)
        db.exec(
            "INSERT INTO media_analysis (media_id, size_bytes, date_modified_seconds, full_hash, hash_failed, visual_state, " +
                "updated_at_millis, hash_source) VALUES ($id, $size, 0, '$hash', 0, 0, 1, $source)",
        )
    }

    @Test fun duplicateQueryReturnsOnlyGroupsOfLiveOriginalHashes() {
        hashed(1, "h1", 10)
        hashed(2, "h1", 10)
        hashed(3, "h2", 20)
        hashed(4, "h2", 20)
        db.stage(4) // staged: left out, so h2 is no longer a group
        hashed(5, "h3", 30, source = 0)
        hashed(6, "h3", 30, source = 0) // not from original bytes: never trusted
        db.keep(2)
        val rows = db.query(SuggestionQueries.duplicateRows()) { HashRow(getText(0), getLong(1), getLong(2) == 1L) }
        assertEquals(setOf(HashRow("h1", 10, false), HashRow("h1", 10, true)), rows.toSet())
    }

    @Test fun countQueriesSkipKeptAndStaged() {
        val old = 1_000_000L
        db.media(1, name = "Screenshot_1.png", path = "Pictures/Screenshots/", size = 5, takenMillis = old)
        db.media(2, name = "Screenshot_2.png", path = "Pictures/Screenshots/", size = 7, takenMillis = old)
        db.media(3, name = "Screenshot_3.png", path = "Pictures/Screenshots/", size = 9, takenMillis = old * 10)
        db.keep(2)
        db.media(10, type = MediaType.VIDEO, size = 600_000_000)
        db.media(11, type = MediaType.VIDEO, size = 600_000_000)
        db.media(12, type = MediaType.VIDEO, size = 10)
        db.stage(11)

        val shots = db.query(SuggestionQueries.oldScreenshots(cutoffMillis = old + 1)) { getLong(0) to getLong(1) }.single()
        assertEquals(1L to 5L, shots)
        val videos = db.query(SuggestionQueries.largeVideos(500_000_000)) { getLong(0) to getLong(1) }.single()
        assertEquals(1L to 600_000_000L, videos)
        val folders = db.query(SuggestionQueries.folderTotals()) { (if (isNull(0)) null else getText(0)) to getLong(1) }.toMap()
        assertEquals(2L, folders["Pictures/Screenshots/"])
    }
}
