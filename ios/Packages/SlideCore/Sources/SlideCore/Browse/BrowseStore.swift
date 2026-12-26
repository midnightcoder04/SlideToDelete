import Foundation
public import GRDB

/// One picture in the grid. Small on purpose: the whole result is kept in memory.
public struct BrowseRow: Identifiable, Hashable, Sendable {
    public let id: Int64
    public let assetID: String
    public let isVideo: Bool
    public let durationMillis: Int64?
    public let sizeBytes: Int64?
    public let createdMillis: Int64
    public let isFavorite: Bool
    public let isKept: Bool
    public let isStaged: Bool
    public let isProtected: Bool
}

public struct SavedFilter: Identifiable, Hashable, Sendable {
    public let id: DeckID
    public let name: String
    public let query: BrowseQuery
}

/// What a bulk change did, with enough to take it back.
public struct BulkChange: Equatable, Sendable {
    public let changed: [Int64]
    public let protectedCount: Int
    let before: [Int64: State]

    enum State: Equatable, Sendable { case undecided, kept, staged }
}

public struct AlbumInfo: Identifiable, Hashable, Sendable {
    public let id: Int64
    public let title: String
    public let itemCount: Int
    public let isProtected: Bool
    public let coverAssetID: String?
}

public struct BrowseStore: Sendable {
    private let database: AppDatabase

    public init(_ database: AppDatabase) { self.database = database }

    // MARK: Reading

    /// Everything that matches, in order, updated as things change.
    public func rows(_ query: BrowseQuery) -> AsyncValueObservation<[BrowseRow]> {
        ValueObservation.tracking { try Self.fetch(query, $0) }.removeDuplicates().values(in: database.writer)
    }

    public func currentRows(_ query: BrowseQuery, now: Date = .now) async throws -> [BrowseRow] {
        try await database.writer.read { try Self.fetch(query, $0, now: now) }
    }

    private static func fetch(_ query: BrowseQuery, _ db: Database, now: Date = .now) throws -> [BrowseRow] {
        let (filter, filterArguments) = DeckQueries.filter(query.filter.mediaFilter(now: now, calendar: .decks))
        let (order, orderArguments) = DeckQueries.order(query.order, seed: 0)
        let cursor = try Row.fetchCursor(db, sql: """
            SELECT m.id, m.asset_id, m.media_type = 'VIDEO', m.duration_millis, m.size_bytes, m.created_millis, m.is_favorite,
                   EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id),
                   EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id), \(DeckQueries.isProtected)
            FROM media_item m WHERE \(filter) ORDER BY \(order)
            """, arguments: filterArguments + orderArguments)
        var rows: [BrowseRow] = []
        while let r = try cursor.next() {
            rows.append(BrowseRow(
                id: r[0], assetID: r[1], isVideo: r[2], durationMillis: r[3], sizeBytes: r[4], createdMillis: r[5],
                isFavorite: r[6], isKept: r[7], isStaged: r[8], isProtected: r[9]
            ))
        }
        return rows
    }

    public func item(_ id: Int64) async throws -> MediaItem? {
        try await database.writer.read { try MediaItem.fetchOne($0, sql: "SELECT * FROM media_item WHERE id = ?", arguments: [id]) }
    }

    public func albums() -> AsyncValueObservation<[AlbumInfo]> {
        ValueObservation.tracking { db in
            try Row.fetchAll(db, sql: """
                SELECT a.id AS id, a.title AS title, COUNT(m.id) AS items, EXISTS (SELECT 1 FROM protected_album p WHERE p.album_id = a.id) AS protected,
                       MAX(m.created_millis), m.asset_id AS cover
                FROM album a LEFT JOIN album_member am ON am.album_id = a.id LEFT JOIN media_item m ON m.id = am.media_id
                GROUP BY a.id ORDER BY a.title COLLATE NOCASE
                """).map { AlbumInfo(id: $0["id"], title: $0["title"], itemCount: $0["items"], isProtected: $0["protected"], coverAssetID: $0["cover"]) }
        }.removeDuplicates().values(in: database.writer)
    }

    /// The years that have photos, newest first.
    public func years() async throws -> [Int] {
        try await database.writer.read { db in
            try String.fetchAll(db, sql: """
                SELECT DISTINCT strftime('%Y', created_millis / 1000, 'unixepoch', 'localtime') AS y FROM media_item
                WHERE created_millis > -5000000000000 ORDER BY y DESC
                """).compactMap(Int.init)
        }
    }

    // MARK: Decisions on many items

    /// Puts items on the delete list. Protected ones are refused by the database and counted.
    public func stage(_ ids: [Int64], source: CleanupSource = .browsing, at date: Date = .now) async throws -> BulkChange {
        try await change(ids, to: .staged, at: date, key: source.deckKey)
    }

    public func keep(_ ids: [Int64], at date: Date = .now) async throws -> BulkChange {
        try await change(ids, to: .kept, at: date)
    }

    /// Takes items off the delete list or forgets that they were kept.
    public func reset(_ ids: [Int64]) async throws -> BulkChange {
        try await change(ids, to: .undecided, at: .now)
    }

    public func undo(_ change: BulkChange, at date: Date = .now) async throws {
        try await database.writer.write { db in
            for (id, state) in change.before { try Self.set(id, state, date, db) }
        }
    }

    private func change(_ ids: [Int64], to state: BulkChange.State, at date: Date, key: String = CleanupSource.browsing.deckKey) async throws -> BulkChange {
        try await database.writer.write { db in
            var before: [Int64: BulkChange.State] = [:]
            var changed: [Int64] = []
            var refused = 0
            for id in ids {
                guard try Bool.fetchOne(db, sql: "SELECT EXISTS (SELECT 1 FROM media_item WHERE id = ?)", arguments: [id]) == true else { continue }
                let old = try Self.state(id, db)
                if old == state { continue }
                try Self.set(id, state, date, db, key: key)
                if try Self.state(id, db) == state {
                    before[id] = old
                    changed.append(id)
                } else {
                    try Self.set(id, old, date, db)
                    refused += 1
                }
            }
            return BulkChange(changed: changed, protectedCount: refused, before: before)
        }
    }

    private static func state(_ id: Int64, _ db: Database) throws -> BulkChange.State {
        if try Bool.fetchOne(db, sql: "SELECT EXISTS (SELECT 1 FROM staged_deletion WHERE media_id = ?)", arguments: [id]) == true { return .staged }
        if try Bool.fetchOne(db, sql: "SELECT EXISTS (SELECT 1 FROM keep_decision WHERE media_id = ?)", arguments: [id]) == true { return .kept }
        return .undecided
    }

    private static func set(_ id: Int64, _ state: BulkChange.State, _ date: Date, _ db: Database, key: String = CleanupSource.browsing.deckKey) throws {
        try db.execute(sql: "DELETE FROM staged_deletion WHERE media_id = ?", arguments: [id])
        try db.execute(sql: "DELETE FROM keep_decision WHERE media_id = ?", arguments: [id])
        switch state {
        case .undecided: break
        case .kept: try db.execute(sql: "INSERT INTO keep_decision VALUES (?, ?, 'browse')", arguments: [id, date.millis])
        case .staged: try db.execute(sql: "INSERT INTO staged_deletion VALUES (?, ?, ?)", arguments: [id, date.millis, key])
        }
    }

    // MARK: Protection

    /// Items of a protected album leave the delete list at once and never appear in decks. Returns how many left it.
    @discardableResult
    public func setProtected(_ on: Bool, album id: Int64) async throws -> Int {
        try await database.writer.write { db in
            try db.execute(sql: on ? "INSERT OR IGNORE INTO protected_album (album_id) VALUES (?)" : "DELETE FROM protected_album WHERE album_id = ?", arguments: [id])
            return try LibraryStore.unstageProtected(db)
        }
    }

    // MARK: Saved filters

    /// By name. Ones that cannot be read are skipped.
    public func savedFilters() -> AsyncValueObservation<[SavedFilter]> {
        ValueObservation.tracking { try Self.saved($0) }.removeDuplicates().values(in: database.writer)
    }

    static func saved(_ db: Database) throws -> [SavedFilter] {
        try Row.fetchAll(db, sql: "SELECT deck_key, name, spec FROM custom_deck WHERE name IS NOT NULL ORDER BY name COLLATE NOCASE").compactMap { row in
            guard let id = DeckID(key: row["deck_key"]), let query = BrowseQuery(json: row["spec"]) else { return nil }
            return SavedFilter(id: id, name: row["name"], query: query)
        }
    }

    @discardableResult
    public func save(_ query: BrowseQuery, name: String) async throws -> SavedFilter {
        let filter = SavedFilter(id: .custom("saved:" + UUID().uuidString.lowercased()), name: name.trimmingCharacters(in: .whitespaces), query: query)
        let json = try query.json
        try await database.writer.write { db in
            try db.execute(sql: "INSERT INTO custom_deck (deck_key, name, spec) VALUES (?, ?, ?)", arguments: [filter.id.key, filter.name, json])
        }
        return filter
    }

    /// The key stays, so the deck's progress survives.
    public func rename(_ id: DeckID, to name: String) async throws {
        try await database.writer.write { try $0.execute(sql: "UPDATE custom_deck SET name = ? WHERE deck_key = ?", arguments: [name.trimmingCharacters(in: .whitespaces), id.key]) }
    }

    /// Removes the filter and its swipe session. Decisions made in it stay.
    public func delete(_ id: DeckID) async throws {
        try await database.writer.write { db in
            for table in ["custom_deck", "swipe_session", "swipe_action"] { try db.execute(sql: "DELETE FROM \(table) WHERE deck_key = ?", arguments: [id.key]) }
        }
    }

    /// A deck that swipes what the browser shows now.
    public func deck(for query: BrowseQuery) async throws -> DeckID {
        let id = query.unsavedDeck
        let json = try query.json
        try await database.writer.write { db in
            try db.execute(sql: "INSERT OR IGNORE INTO custom_deck (deck_key, name, spec) VALUES (?, NULL, ?)", arguments: [id.key, json])
        }
        return id
    }
}
