package app.slidetodelete.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Schema history (exported to app/schemas):
 * - v1: media_item, staged_deletion, keep_decision.
 * - v2: adds swipe_action (persisted undo history) and swipe_session (per-deck session state).
 * - v3: adds custom_deck (saved browser filters, "swipe this filter" decks); see [Migration2To3].
 * - v4: adds media_analysis (cached smart-cleanup signals), smart_set_member (id-set results), staged_file
 *   (staged non-media files) and file_trash (app-managed trash records); see [Migration3To4].
 * - v5: adds media_analysis.hash_source (hashes only trusted when read from original bytes; every older hash is
 *   wiped) and compress_job (the compression queue); see [Migration4To5].
 * - v6: adds freed_event (space freed per source, for stats); see [Migration5To6].
 * - v7: media_item gains a stored, indexed effective_date_millis, a NOCASE display_name and sort indices (the table is
 *   rebuilt); adds trash_credit (what was counted for media in the system trash, undone on restore); see
 *   [Migration6To7].
 */
@Database(
    entities = [
        MediaEntity::class,
        StagedDeletionEntity::class,
        KeepDecisionEntity::class,
        SwipeActionEntity::class,
        SwipeSessionEntity::class,
        CustomDeckEntity::class,
        MediaAnalysisEntity::class,
        SmartSetMemberEntity::class,
        StagedFileEntity::class,
        FileTrashEntity::class,
        CompressJobEntity::class,
        FreedEventEntity::class,
        TrashCreditEntity::class,
    ],
    version = 7,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun swipeDao(): SwipeDao
    abstract fun browseDao(): BrowseDao
    abstract fun analysisDao(): AnalysisDao
    abstract fun fileDao(): FileDao
    abstract fun compressDao(): CompressDao
    abstract fun statsDao(): StatsDao
    abstract fun suggestionsDao(): SuggestionsDao

    companion object {
        const val NAME = "slidetodelete.db"
    }
}
