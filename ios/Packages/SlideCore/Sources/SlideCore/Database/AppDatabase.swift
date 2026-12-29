import Foundation
import GRDB

/// The app's own database: an index of the photo library plus the user's decisions. Never touches a photo.
public struct AppDatabase: Sendable {
    let writer: any DatabaseWriter

    public init(path: String) throws {
        try self.init(DatabasePool(path: path))
    }

    public static func inMemory() throws -> AppDatabase { try AppDatabase(DatabaseQueue()) }

    private init(_ writer: any DatabaseWriter) throws {
        self.writer = writer
        try Self.migrator.migrate(writer)
    }

    /// Released migrations are never edited; every change is a new one.
    private static var migrator: DatabaseMigrator {
        var migrator = DatabaseMigrator()
        migrator.registerMigration("v1") { db in
            // No table is WITHOUT ROWID: SQLite does not report changes to those, so screens would never update.
            try db.execute(sql: """
                CREATE TABLE media_item (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    asset_id TEXT NOT NULL UNIQUE,
                    media_type TEXT NOT NULL,
                    is_screenshot INTEGER NOT NULL,
                    is_screen_recording INTEGER NOT NULL,
                    is_live INTEGER NOT NULL,
                    is_animated INTEGER NOT NULL,
                    file_name TEXT,
                    size_bytes INTEGER,
                    details_read INTEGER NOT NULL DEFAULT 0,
                    created_millis INTEGER NOT NULL,
                    added_millis INTEGER NOT NULL,
                    modified_millis INTEGER NOT NULL,
                    width INTEGER NOT NULL,
                    height INTEGER NOT NULL,
                    duration_millis INTEGER,
                    is_favorite INTEGER NOT NULL,
                    burst_id TEXT
                );
                CREATE INDEX media_created ON media_item(created_millis);
                CREATE INDEX media_size ON media_item(size_bytes);
                CREATE INDEX media_details ON media_item(details_read) WHERE details_read = 0;

                CREATE TABLE album (id INTEGER PRIMARY KEY AUTOINCREMENT, collection_id TEXT NOT NULL UNIQUE, title TEXT NOT NULL);
                CREATE TABLE album_member (
                    album_id INTEGER NOT NULL REFERENCES album(id) ON DELETE CASCADE,
                    media_id INTEGER NOT NULL REFERENCES media_item(id) ON DELETE CASCADE,
                    PRIMARY KEY (album_id, media_id)
                );
                CREATE INDEX album_member_media ON album_member(media_id);

                CREATE TABLE staged_deletion (media_id INTEGER PRIMARY KEY, staged_at_millis INTEGER NOT NULL, deck_key TEXT NOT NULL);
                CREATE TABLE keep_decision (media_id INTEGER PRIMARY KEY, decided_at_millis INTEGER NOT NULL, deck_key TEXT NOT NULL);
                CREATE TABLE shrink_request (media_id INTEGER PRIMARY KEY, queued_at_millis INTEGER NOT NULL, started INTEGER NOT NULL DEFAULT 0);
                -- No foreign key: the record of a copy outlives its original.
                CREATE TABLE shrink_job (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    media_id INTEGER NOT NULL,
                    asset_id TEXT NOT NULL,
                    kind TEXT NOT NULL,
                    video_preset TEXT NOT NULL, photo_preset TEXT NOT NULL,
                    start_seconds REAL, end_seconds REAL,
                    may_download INTEGER NOT NULL, lists_original INTEGER NOT NULL, is_automatic INTEGER NOT NULL,
                    original_bytes INTEGER NOT NULL,
                    state TEXT NOT NULL, reason TEXT, attempts INTEGER NOT NULL DEFAULT 0,
                    copy_asset_id TEXT, copy_bytes INTEGER,
                    is_hidden INTEGER NOT NULL DEFAULT 0,
                    updated_at_millis INTEGER NOT NULL
                );
                CREATE INDEX shrink_job_media ON shrink_job(media_id);
                CREATE INDEX shrink_job_copy ON shrink_job(copy_asset_id);
                CREATE INDEX shrink_job_state ON shrink_job(state);
                CREATE TABLE swipe_action (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    deck_key TEXT NOT NULL,
                    media_id INTEGER NOT NULL,
                    decision TEXT NOT NULL,
                    created_at_millis INTEGER NOT NULL,
                    collection_id TEXT,
                    changed_library INTEGER NOT NULL DEFAULT 0
                );
                CREATE INDEX swipe_action_deck ON swipe_action(deck_key, id);
                CREATE INDEX swipe_action_media ON swipe_action(media_id);
                CREATE TABLE swipe_session (deck_key TEXT PRIMARY KEY, started_at_millis INTEGER NOT NULL, random_seed INTEGER NOT NULL);

                CREATE TABLE id_set_member (set_key TEXT NOT NULL, media_id INTEGER NOT NULL, PRIMARY KEY (set_key, media_id));
                -- visual_state: 0 to do, 1 done, 2 could not be read. hash_state: 0 fine, 2 original only in iCloud, 3 unreadable.
                CREATE TABLE media_analysis (
                    media_id INTEGER PRIMARY KEY REFERENCES media_item(id) ON DELETE CASCADE,
                    modified_millis INTEGER NOT NULL,
                    visual_state INTEGER NOT NULL DEFAULT 0,
                    dhash INTEGER, sharpness REAL, luminance REAL,
                    category TEXT, category_score REAL, category_version INTEGER NOT NULL DEFAULT 0,
                    hash_state INTEGER NOT NULL DEFAULT 0, partial_hash TEXT, full_hash TEXT
                );
                CREATE INDEX media_analysis_partial ON media_analysis(partial_hash);
                CREATE TABLE media_place (media_id INTEGER PRIMARY KEY REFERENCES media_item(id) ON DELETE CASCADE, place INTEGER NOT NULL, checked_at INTEGER NOT NULL);
                CREATE TABLE custom_deck (deck_key TEXT PRIMARY KEY, name TEXT, spec TEXT NOT NULL);
                CREATE TABLE protected_album (album_id INTEGER PRIMARY KEY REFERENCES album(id) ON DELETE CASCADE);
                CREATE TABLE setting (name TEXT PRIMARY KEY, value);
                CREATE TABLE cleanup_event (id INTEGER PRIMARY KEY AUTOINCREMENT, at_millis INTEGER NOT NULL, item_count INTEGER NOT NULL, bytes INTEGER NOT NULL, source TEXT NOT NULL);
                """)
            // Whatever code writes here, SQLite itself refuses to list a protected item for deletion.
            try db.execute(sql: """
                CREATE TRIGGER staged_deletion_refuse_protected BEFORE INSERT ON staged_deletion
                WHEN EXISTS (SELECT 1 FROM media_item m WHERE m.id = NEW.media_id AND \(DeckQueries.isProtected))
                BEGIN SELECT RAISE(IGNORE); END
                """)
        }
        migrator.registerMigration("v2") { db in
            // "Keep" choices about items outside the chosen albums, until they come back.
            try db.execute(sql: "CREATE TABLE parked_keep (asset_id TEXT PRIMARY KEY, decided_at_millis INTEGER NOT NULL, deck_key TEXT NOT NULL)")
        }
        migrator.registerMigration("v3") { db in
            // What was skipped before there was a "Decide later" pile goes on it.
            try db.execute(sql: """
                INSERT OR IGNORE INTO id_set_member (set_key, media_id)
                SELECT DISTINCT 'later', media_id FROM swipe_action WHERE decision = 'LATER'
                AND media_id NOT IN (SELECT media_id FROM keep_decision) AND media_id NOT IN (SELECT media_id FROM staged_deletion)
                """)
        }
        return migrator
    }
}
