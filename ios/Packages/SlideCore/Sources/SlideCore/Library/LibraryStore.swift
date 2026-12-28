import Foundation
public import GRDB

public struct AlbumRecord: Equatable, Sendable {
    public let collectionID: String
    public let title: String
    public let assetIDs: [String]

    public init(collectionID: String, title: String, assetIDs: [String]) {
        self.collectionID = collectionID
        self.title = title
        self.assetIDs = assetIDs
    }
}

public struct LibrarySummary: Equatable, Codable, Sendable, FetchableRecord {
    public var photoCount = 0
    public var videoCount = 0
    public var knownBytes: Int64 = 0
    /// Items whose size has not been read yet, or that never report one.
    public var unknownSizeCount = 0

    public init() {}
}

/// Mirrors the photo library into the index.
public struct LibraryStore: Sendable {
    private let database: AppDatabase

    public init(_ database: AppDatabase) { self.database = database }

    /// Adds or updates assets. An item whose content changed gets its size read again.
    public func upsert(_ records: [AssetRecord]) async throws {
        try await database.writer.write { db in
            let statement = try db.makeStatement(sql: """
                INSERT INTO media_item (asset_id, media_type, is_screenshot, is_screen_recording, is_live, is_animated,
                    created_millis, added_millis, modified_millis, width, height, duration_millis, is_favorite, burst_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(asset_id) DO UPDATE SET
                    media_type = excluded.media_type, is_screenshot = excluded.is_screenshot,
                    is_screen_recording = excluded.is_screen_recording, is_live = excluded.is_live, is_animated = excluded.is_animated,
                    details_read = CASE WHEN modified_millis = excluded.modified_millis THEN details_read ELSE 0 END,
                    created_millis = excluded.created_millis, added_millis = excluded.added_millis,
                    modified_millis = excluded.modified_millis, width = excluded.width, height = excluded.height,
                    duration_millis = excluded.duration_millis, is_favorite = excluded.is_favorite, burst_id = excluded.burst_id
                """)
            for r in records {
                try statement.execute(arguments: [
                    r.assetID, r.type.rawValue, r.isScreenshot, r.isScreenRecording, r.isLivePhoto, r.isAnimated,
                    r.createdMillis, r.addedMillis, r.modifiedMillis, r.width, r.height, r.durationMillis, r.isFavorite, r.burstID,
                ])
            }
            try db.execute(sql: """
                INSERT OR IGNORE INTO keep_decision (media_id, decided_at_millis, deck_key)
                SELECT m.id, p.decided_at_millis, p.deck_key FROM parked_keep p JOIN media_item m ON m.asset_id = p.asset_id
                """)
            try db.execute(sql: "DELETE FROM parked_keep WHERE asset_id IN (SELECT asset_id FROM media_item)")
            try Self.unstageProtected(db)
        }
    }

    /// Removes assets that left the library, with every decision about them.
    public func remove(assetIDs: [String]) async throws {
        try await database.writer.write { db in
            for assetID in assetIDs {
                if let id = try Int64.fetchOne(db, sql: "SELECT id FROM media_item WHERE asset_id = ?", arguments: [assetID]) {
                    try Self.forget(id, db)
                }
            }
        }
    }

    /// After a full scan: drops everything that was not seen. Returns how many were dropped. Items in `outside` still
    /// exist, but not in the albums the user chose: what was kept is remembered for when they come back.
    @discardableResult
    public func removeAll(except seen: Set<String>, outside: Set<String> = []) async throws -> Int {
        try await database.writer.write { db in
            let gone = try Row.fetchAll(db, sql: "SELECT id, asset_id FROM media_item").filter { !seen.contains($0["asset_id"]) }
            for row in gone {
                if outside.contains(row["asset_id"]) {
                    try db.execute(sql: """
                        INSERT OR REPLACE INTO parked_keep SELECT ?, decided_at_millis, deck_key FROM keep_decision WHERE media_id = ?
                        """, arguments: [row["asset_id"] as String, row["id"] as Int64])
                }
                try Self.forget(row["id"], db)
            }
            for id in try String.fetchAll(db, sql: "SELECT asset_id FROM parked_keep") where !outside.contains(id) {
                try db.execute(sql: "DELETE FROM parked_keep WHERE asset_id = ?", arguments: [id])
            }
            return gone.count
        }
    }

    static func forget(_ id: Int64, _ db: Database) throws {
        for table in ["staged_deletion", "keep_decision", "shrink_request", "swipe_action", "id_set_member"] {
            try db.execute(sql: "DELETE FROM \(table) WHERE media_id = ?", arguments: [id])
        }
        try db.execute(sql: "UPDATE shrink_job SET state = 'cancelled' WHERE media_id = ? AND state = 'queued'", arguments: [id])
        try db.execute(sql: "DELETE FROM media_item WHERE id = ?", arguments: [id])
    }

    @discardableResult
    static func unstageProtected(_ db: Database) throws -> Int {
        try db.execute(sql: "DELETE FROM staged_deletion WHERE media_id IN (SELECT m.id FROM media_item m WHERE \(DeckQueries.isProtected))")
        return db.changesCount
    }

    // MARK: Sizes

    /// Items whose size and name still have to be read, newest first.
    public func needingDetails(limit: Int) async throws -> [String] {
        try await database.writer.read { db in
            try String.fetchAll(db, sql: "SELECT asset_id FROM media_item WHERE details_read = 0 ORDER BY id DESC LIMIT ?", arguments: [limit])
        }
    }

    public struct Details: Sendable {
        public let assetID: String
        public let sizeBytes: Int64?
        public let fileName: String?

        public init(assetID: String, sizeBytes: Int64?, fileName: String?) {
            self.assetID = assetID
            self.sizeBytes = sizeBytes
            self.fileName = fileName
        }
    }

    public func setDetails(_ details: [Details]) async throws {
        try await database.writer.write { db in
            for d in details {
                try db.execute(
                    sql: "UPDATE media_item SET size_bytes = ?, file_name = ?, details_read = 1 WHERE asset_id = ?",
                    arguments: [d.sizeBytes, d.fileName, d.assetID]
                )
            }
        }
    }

    /// Items without a size are tried again, normally once per launch.
    public func retryUnknownSizes() async throws {
        try await database.writer.write { db in
            try db.execute(sql: "UPDATE media_item SET details_read = 0 WHERE size_bytes IS NULL")
        }
    }

    // MARK: Albums

    /// Makes the stored albums match `albums`. Album ids stay the same, so decks and protection survive.
    public func replaceAlbums(_ albums: [AlbumRecord]) async throws {
        try await database.writer.write { db in
            let stored = try String.fetchAll(db, sql: "SELECT collection_id FROM album")
            let current = Set(albums.map(\.collectionID))
            for id in stored where !current.contains(id) {
                try db.execute(sql: "DELETE FROM album WHERE collection_id = ?", arguments: [id])
            }
            for album in albums {
                try db.execute(
                    sql: "INSERT INTO album (collection_id, title) VALUES (?, ?) ON CONFLICT(collection_id) DO UPDATE SET title = excluded.title",
                    arguments: [album.collectionID, album.title]
                )
                try db.execute(sql: "DELETE FROM album_member WHERE album_id = (SELECT id FROM album WHERE collection_id = ?)", arguments: [album.collectionID])
                let insert = try db.makeStatement(sql: """
                    INSERT OR IGNORE INTO album_member (album_id, media_id)
                    SELECT a.id, m.id FROM album a, media_item m WHERE a.collection_id = ? AND m.asset_id = ?
                    """)
                for asset in album.assetIDs { try insert.execute(arguments: [album.collectionID, asset]) }
            }
            try Self.unstageProtected(db)
        }
    }

    // MARK: Reading

    public func summaries() -> AsyncValueObservation<LibrarySummary> {
        ValueObservation.tracking { db in
            try LibrarySummary.fetchOne(db, sql: """
                SELECT COALESCE(SUM(media_type = 'IMAGE'), 0) AS photoCount, COALESCE(SUM(media_type = 'VIDEO'), 0) AS videoCount,
                       COALESCE(SUM(size_bytes), 0) AS knownBytes, COALESCE(SUM(size_bytes IS NULL), 0) AS unknownSizeCount
                FROM media_item
                """) ?? LibrarySummary()
        }.removeDuplicates().values(in: database.writer)
    }

    public func setProtectFavorites(_ on: Bool) async throws {
        try await database.writer.write { db in
            try db.execute(sql: "INSERT OR REPLACE INTO setting (name, value) VALUES ('protect_favorites', ?)", arguments: [on ? 1 : 0])
            try Self.unstageProtected(db)
        }
    }
}
