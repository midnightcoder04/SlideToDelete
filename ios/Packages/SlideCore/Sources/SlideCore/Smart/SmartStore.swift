import Foundation
public import GRDB

/// What the picture analysis found, kept until the photo changes.
public struct SmartStore: Sendable {
    public struct Target: Sendable {
        public let id: Int64
        public let assetID: String
        public let modifiedMillis: Int64
    }

    public struct Result: Sendable {
        public let target: Target
        /// Nil when the picture could not be read.
        public let signals: ImageSignals?
        /// Nil when the classifier did not run.
        public let category: (category: PhotoCategory, score: Double)??

        public init(target: Target, signals: ImageSignals?, category: (category: PhotoCategory, score: Double)??) {
            self.target = target
            self.signals = signals
            self.category = category
        }
    }

    public enum Hash: Sendable { case found(String), onlyInCloud, unreadable }
    public enum Place: Int, Sendable { case unknown = 0, here = 1, cloud = 2 }

    private let database: AppDatabase

    public init(_ database: AppDatabase) { self.database = database }

    private static let current = "a.media_id = m.id AND a.modified_millis = m.modified_millis"

    // MARK: Pictures

    /// Photos still to be looked at, newest first. With `classifying`, also those the classifier has not seen.
    public func needingAnalysis(limit: Int, classifying: Bool) async throws -> [Target] {
        try await targets("""
            SELECT m.id, m.asset_id, m.modified_millis FROM media_item m LEFT JOIN media_analysis a ON \(Self.current)
            WHERE \(MediaKind.photo.sql) AND (COALESCE(a.visual_state, 0) = 0 \(classifying ? "OR (a.visual_state = 1 AND a.category_version < \(PhotoCategory.version))" : ""))
            ORDER BY m.created_millis DESC LIMIT ?
            """, [limit])
    }

    private func targets(_ sql: String, _ arguments: StatementArguments) async throws -> [Target] {
        try await database.writer.read { db in
            try Row.fetchAll(db, sql: sql, arguments: arguments).map { Target(id: $0[0], assetID: $0[1], modifiedMillis: $0[2]) }
        }
    }

    /// A row for the item as it is now. One left from before an edit is replaced, with everything that was found.
    private static func prepare(_ target: Target, _ db: Database) throws {
        try db.execute(sql: "DELETE FROM media_analysis WHERE media_id = ? AND modified_millis <> ?", arguments: [target.id, target.modifiedMillis])
        try db.execute(sql: """
            INSERT OR IGNORE INTO media_analysis (media_id, modified_millis) SELECT id, ? FROM media_item WHERE id = ?
            """, arguments: [target.modifiedMillis, target.id])
    }

    public func save(_ results: [Result]) async throws {
        try await database.writer.write { db in
            for r in results {
                try Self.prepare(r.target, db)
                try db.execute(
                    sql: "UPDATE media_analysis SET visual_state = ?, dhash = ?, sharpness = ?, luminance = ? WHERE media_id = ?",
                    arguments: [r.signals == nil ? 2 : 1, r.signals?.dHash.map { Int64(bitPattern: $0) }, r.signals?.sharpness, r.signals?.luminance, r.target.id]
                )
                if let category = r.category {
                    try db.execute(
                        sql: "UPDATE media_analysis SET category = ?, category_score = ?, category_version = ? WHERE media_id = ?",
                        arguments: [category?.category.rawValue, category?.score, PhotoCategory.version, r.target.id]
                    )
                }
            }
        }
    }

    /// Pictures that could not be read, and originals that were only in iCloud, may be there now.
    public func retryFailures() async throws {
        try await database.writer.write { db in
            try db.execute(sql: "UPDATE media_analysis SET visual_state = 0 WHERE visual_state = 2")
            try db.execute(sql: "UPDATE media_analysis SET hash_state = 0 WHERE hash_state = 2")
        }
    }

    // MARK: Duplicates

    /// Items of the same kind and size: the only ones that can be copies of each other. Smallest first.
    public func needingPartialHash(limit: Int) async throws -> [Target] {
        try await targets("""
            SELECT m.id, m.asset_id, m.modified_millis FROM media_item m LEFT JOIN media_analysis a ON \(Self.current)
            WHERE COALESCE(a.hash_state, 0) = 0 AND a.partial_hash IS NULL AND m.size_bytes > 0
              AND EXISTS (SELECT 1 FROM media_item o WHERE o.size_bytes = m.size_bytes AND o.media_type = m.media_type AND o.id <> m.id)
            ORDER BY m.size_bytes, m.id LIMIT ?
            """, [limit])
    }

    /// Items that also start the same way: these are read to the end.
    public func needingFullHash(limit: Int) async throws -> [Target] {
        try await targets("""
            SELECT m.id, m.asset_id, m.modified_millis FROM media_item m JOIN media_analysis a ON \(Self.current)
            WHERE a.hash_state = 0 AND a.full_hash IS NULL AND a.partial_hash IS NOT NULL
              AND EXISTS (SELECT 1 FROM media_analysis b JOIN media_item o ON o.id = b.media_id AND o.modified_millis = b.modified_millis
                          WHERE b.partial_hash = a.partial_hash AND b.media_id <> a.media_id AND o.size_bytes = m.size_bytes)
            ORDER BY m.size_bytes, m.id LIMIT ?
            """, [limit])
    }

    public func save(_ hash: Hash, isFull: Bool, for target: Target) async throws {
        try await database.writer.write { db in
            try Self.prepare(target, db)
            switch hash {
            case .found(let value):
                try db.execute(sql: "UPDATE media_analysis SET \(isFull ? "full_hash" : "partial_hash") = ? WHERE media_id = ?", arguments: [value, target.id])
            case .onlyInCloud: try db.execute(sql: "UPDATE media_analysis SET hash_state = 2 WHERE media_id = ?", arguments: [target.id])
            case .unreadable: try db.execute(sql: "UPDATE media_analysis SET hash_state = 3 WHERE media_id = ?", arguments: [target.id])
            }
        }
    }

    // MARK: On this phone or in iCloud

    /// The largest undecided items whose original has not been looked for since `date`.
    public func needingPlace(limit: Int, notSince date: Date) async throws -> [Target] {
        try await targets("""
            SELECT m.id, m.asset_id, m.modified_millis FROM media_item m LEFT JOIN media_place p ON p.media_id = m.id
            WHERE m.size_bytes > 0 AND COALESCE(p.checked_at, 0) < ? AND \(DeckQueries.undecided)
              AND m.id IN (SELECT id FROM media_item ORDER BY size_bytes DESC LIMIT 1000)
            ORDER BY m.size_bytes DESC, m.id DESC LIMIT ?
            """, [date.millis, limit])
    }

    public func save(_ places: [Int64: Place], at date: Date = .now) async throws {
        try await database.writer.write { db in
            for (id, place) in places {
                try db.execute(sql: "INSERT OR REPLACE INTO media_place (media_id, place, checked_at) SELECT id, ?, ? FROM media_item WHERE id = ?", arguments: [place.rawValue, date.millis, id])
            }
        }
    }

    public func place(of id: Int64) async throws -> Place {
        try await database.writer.read { try Int.fetchOne($0, sql: "SELECT place FROM media_place WHERE media_id = ?", arguments: [id]).flatMap(Place.init) ?? .unknown }
    }

    // MARK: Results

    /// Only the newest state is kept while the reader is busy, because each one is a full look at the library.
    public func snapshots() -> AsyncValueObservation<SmartSnapshot> {
        ValueObservation.tracking { try Self.fetch($0) }.removeDuplicates().values(in: database.writer, bufferingPolicy: .bufferingNewest(1))
    }

    public func snapshot() async throws -> SmartSnapshot { try await database.writer.read { try Self.fetch($0) } }

    private static func fetch(_ db: Database) throws -> SmartSnapshot {
        let cursor = try Row.fetchCursor(db, sql: """
            SELECT m.id, m.asset_id, m.media_type = 'VIDEO', m.size_bytes, m.created_millis, m.duration_millis, m.width * m.height,
                   EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id), \(DeckQueries.isProtected),
                   m.is_favorite OR EXISTS (SELECT 1 FROM album_member am WHERE am.media_id = m.id), m.added_millis,
                   m.is_screenshot, m.is_screen_recording, m.is_animated, m.is_live,
                   EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id),
                   a.visual_state, a.dhash, a.sharpness, a.luminance, a.category, a.category_score, a.full_hash, a.hash_state
            FROM media_item m LEFT JOIN media_analysis a ON \(current)
            """)
        var rows: [SmartSnapshot.Row] = []
        while let r = try cursor.next() {
            let isVideo: Bool = r[2], isScreenshot: Bool = r[11], isRecording: Bool = r[12], isAnimated: Bool = r[13]
            let item = SmartItem(
                id: r[0], assetID: r[1], isVideo: isVideo, sizeBytes: r[3], createdMillis: r[4], durationMillis: r[5], pixels: r[6],
                isKept: r[7], isProtected: r[8], isFiled: r[9], addedMillis: r[10]
            )
            var row = SmartSnapshot.Row(item: item, kind: isRecording ? .recording : isVideo ? .video : isScreenshot ? .screenshot : isAnimated ? .other : .photo)
            row.isLive = r[14]
            row.isStaged = r[15]
            row.isAnalysed = (r[16] as Int? ?? 0) != 0
            row.hash = (r[17] as Int64?).map { UInt64(bitPattern: $0) }
            row.sharpness = r[18]
            row.luminance = r[19]
            row.category = (r[20] as String?).flatMap(PhotoCategory.init)
            row.categoryScore = r[21]
            row.fullHash = r[22]
            row.isHashInCloud = (r[23] as Int? ?? 0) == 2
            rows.append(row)
        }
        return SmartSnapshot(rows)
    }

    /// Stores a result as a deck: what was shown when it was opened, not what a later scan adds.
    public func storeSet(_ name: String, ids: [Int64]) async throws -> BrowseQuery {
        let key = "smart:" + name
        try await database.writer.write { db in
            try db.execute(sql: "DELETE FROM id_set_member WHERE set_key = ?", arguments: [key])
            for id in ids { try db.execute(sql: "INSERT OR IGNORE INTO id_set_member (set_key, media_id) VALUES (?, ?)", arguments: [key, id]) }
        }
        var filter = BrowseFilter()
        filter.setKey = key
        return BrowseQuery(filter: filter, order: .largest)
    }
}
