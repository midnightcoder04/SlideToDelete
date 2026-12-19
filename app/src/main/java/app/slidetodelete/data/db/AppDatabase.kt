package app.slidetodelete.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.execSQL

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
 * - v8: media_item gains is_favorite and the audio columns (audio_kind, title, artist, album; audio rows use
 *   media_type AUDIO); adds protected_bucket and protection_setting, plus the trigger that refuses to stage protected
 *   items; see [Migration7To8].
 * - v9 (shrink without deleting): compress_job gains kind, trim range and automatic; media_analysis gains the
 *   motion-photo columns; adds auto_shrink_attempt; see [Migration8To9].
 * - v10 (files): adds move_item (the move-to-SD/USB queue) and file_hash (duplicate-file hash cache); file_trash gains
 *   source; see [Migration9To10].
 * - v11 (photo categories): media_analysis gains category, category_score and category_version; see [Migration10To11].
 * - v12 (configurable swipe actions): adds favorite_request and album_move (the batched favourite and album-move
 *   queues); pending favourites count as favourites for protection, so the staging trigger is recreated; see
 *   [Migration11To12].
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
        ProtectedBucketEntity::class,
        ProtectionSettingEntity::class,
        AutoShrinkAttemptEntity::class,
        MoveItemEntity::class,
        FileHashEntity::class,
        FavoriteRequestEntity::class,
        AlbumMoveEntity::class,
    ],
    version = 12,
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
    abstract fun protectionDao(): ProtectionDao
    abstract fun audioDao(): AudioDao
    abstract fun moveDao(): MoveDao
    abstract fun fileHashDao(): FileHashDao
    abstract fun swipeQueueDao(): SwipeQueueDao

    /**
     * Creates the staging guard ([MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER]) on every open. Room does not export or
     * create triggers, so a fresh install would otherwise lack it; `IF NOT EXISTS` makes this free after the first time.
     */
    object ProtectionCallback : Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) = db.execSQL(MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER)

        override fun onOpen(connection: SQLiteConnection) = connection.execSQL(MediaSql.REFUSE_PROTECTED_STAGING_TRIGGER)
    }

    companion object {
        const val NAME = "slidetodelete.db"
    }
}
