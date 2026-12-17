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
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun swipeDao(): SwipeDao
    abstract fun browseDao(): BrowseDao
    abstract fun analysisDao(): AnalysisDao
    abstract fun fileDao(): FileDao

    companion object {
        const val NAME = "slidetodelete.db"
    }
}
