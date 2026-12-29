import Foundation
public import GRDB

/// A swipe that was undone. `changedLibrary` says whether the swipe itself made the photo a favourite or added it to
/// the album, so undo never takes back something that was already true before.
public struct UndoneSwipe: Equatable, Sendable {
    public let item: MediaItem
    public let decision: SwipeDecision
    public let collectionID: String?
    public let changedLibrary: Bool
    /// The shrink had already started, so undo only brings the card back.
    public var effectKept = false
}

public struct RecordedSwipe: Equatable, Sendable {
    /// A shrink that cannot be queued, or a delete of a protected item, is recorded as a plain keep.
    public let decision: SwipeDecision
    public let changedLibrary: Bool
}

public struct SwipeSession: Equatable, Codable, Sendable, FetchableRecord {
    public let seed: Int64
}

public struct StagedTotal: Equatable, Codable, Sendable, FetchableRecord {
    public var count = 0
    public var bytes: Int64 = 0
    public var unknownSizeCount = 0

    public init() {}
}

/// What was decided in a deck's session, for the finished page. An item swiped twice counts once.
public struct SessionRecap: Equatable, Codable, Sendable, FetchableRecord {
    public var kept = 0
    public var listed = 0
    public var listedBytes: Int64 = 0

    public init() {}
}

/// Swipe decisions, the delete list and the undo history. Every operation is one transaction, so undo is unlimited
/// and survives the app being closed. Only writes to the app's own tables.
public struct SwipeStore: Sendable {
    private let database: AppDatabase

    public init(_ database: AppDatabase) { self.database = database }

    func reader<T: Sendable>(_ read: @escaping @Sendable (Database) throws -> T) async throws -> T { try await database.writer.read(read) }

    // MARK: Decks

    /// The open session of a deck, or a new one. The "Decide later" pile is offered as a whole each time: what was
    /// skipped again in it comes back, what was decided leaves it.
    public func session(for deck: DeckID, now: Date = .now, calendar: Calendar = .decks) async throws -> SwipeSession {
        try await database.writer.write { db in
            if deck == .later {
                try db.execute(sql: "DELETE FROM swipe_action WHERE deck_key = ? AND decision = 'LATER'", arguments: [deck.key])
                try db.execute(sql: """
                    DELETE FROM id_set_member WHERE set_key = ?
                    AND (media_id IN (SELECT media_id FROM keep_decision) OR media_id IN (SELECT media_id FROM staged_deletion))
                    """, arguments: [DeckID.laterSetKey])
            }
            if let row = try Row.fetchOne(db, sql: "SELECT random_seed, started_at_millis FROM swipe_session WHERE deck_key = ?", arguments: [deck.key]) {
                let started = Date(timeIntervalSince1970: Double(row["started_at_millis"] as Int64) / 1000)
                if deck != .onThisDay || calendar.isDate(started, inSameDayAs: now) { return SwipeSession(seed: row["random_seed"]) }
                try db.execute(sql: "DELETE FROM swipe_action WHERE deck_key = ?", arguments: [deck.key])
            }
            return try Self.newSession(deck, db, at: now)
        }
    }

    /// What a deck holds. A filter that was removed gives a deck that matches nothing.
    public func definition(of deck: DeckID) async throws -> DeckDefinition {
        try await database.writer.read { try Self.definition(of: deck, $0) }
    }

    static func definition(of deck: DeckID, _ db: Database, today: Date = .now) throws -> DeckDefinition {
        guard case .custom = deck, let json = try String.fetchOne(db, sql: "SELECT spec FROM custom_deck WHERE deck_key = ?", arguments: [deck.key]),
              let query = BrowseQuery(json: json) else { return deck.definition(today: today) }
        return DeckDefinition(id: deck, filter: query.filter.mediaFilter(now: today, calendar: .decks), order: query.order)
    }

    /// Picks up to `size` random undecided items as the new contents of the round deck and starts its session over.
    /// Decisions from earlier rounds stay. Returns how many items the round has; zero leaves the last round alone.
    public func startRound(size: Int, seed: Int64 = .random(in: 0..<Int64(Int32.max))) async throws -> Int {
        try await database.writer.write { db in
            let (order, arguments) = DeckQueries.order(.random, seed: seed)
            let ids = try Int64.fetchAll(
                db, sql: "SELECT m.id FROM media_item m WHERE \(DeckQueries.undecided) ORDER BY \(order) LIMIT ?", arguments: arguments + [size]
            )
            guard !ids.isEmpty else { return 0 }
            try db.execute(sql: "DELETE FROM id_set_member WHERE set_key = ?", arguments: [DeckID.roundSetKey])
            for id in ids { try db.execute(sql: "INSERT INTO id_set_member (set_key, media_id) VALUES (?, ?)", arguments: [DeckID.roundSetKey, id]) }
            try db.execute(sql: "DELETE FROM swipe_action WHERE deck_key = ?", arguments: [DeckID.round.key])
            _ = try Self.newSession(.round, db)
            return ids.count
        }
    }

    /// Brings skipped items back and clears the undo history. Decisions stay.
    @discardableResult
    public func restartSession(for deck: DeckID) async throws -> SwipeSession {
        try await database.writer.write { db in
            try db.execute(sql: "DELETE FROM swipe_action WHERE deck_key = ?", arguments: [deck.key])
            return try Self.newSession(deck, db)
        }
    }

    private static func newSession(_ deck: DeckID, _ db: Database, at date: Date = .now) throws -> SwipeSession {
        let session = SwipeSession(seed: .random(in: 0..<Int64(Int32.max)))
        try db.execute(
            sql: "INSERT OR REPLACE INTO swipe_session (deck_key, started_at_millis, random_seed) VALUES (?, ?, ?)",
            arguments: [deck.key, date.millis, session.seed]
        )
        return session
    }

    public func queue(_ deck: DeckDefinition, seed: Int64, limit: Int) async throws -> [MediaItem] {
        try await database.writer.read { try DeckQueries.queue(deck, seed: seed, limit: limit).fetchAll($0) }
    }

    public func stats(_ deck: DeckDefinition) async throws -> DeckStats {
        try await database.writer.read { try DeckQueries.stats(deck).fetchOne($0) ?? DeckStats() }
    }

    /// Every deck with its progress, updated as decisions are made.
    public func shelves() -> AsyncValueObservation<DeckShelf> {
        ValueObservation.tracking { try DeckShelf.fetch($0) }.removeDuplicates().values(in: database.writer)
    }

    public func shelf(today: Date = .now) async throws -> DeckShelf {
        try await database.writer.read { try DeckShelf.fetch($0, today: today) }
    }

    public func recap(_ deck: DeckID) async throws -> SessionRecap {
        try await database.writer.read { db in
            try SessionRecap.fetchOne(db, sql: """
                SELECT COALESCE(SUM(decision NOT IN ('DELETE', 'LATER')), 0) AS kept,
                       COALESCE(SUM(decision = 'DELETE' AND staged_id IS NOT NULL), 0) AS listed,
                       COALESCE(SUM(CASE WHEN decision = 'DELETE' AND staged_id IS NOT NULL THEN size_bytes ELSE 0 END), 0) AS listedBytes
                FROM (SELECT MAX(a.id), a.decision AS decision, m.size_bytes AS size_bytes, s.media_id AS staged_id
                      FROM swipe_action a JOIN media_item m ON m.id = a.media_id LEFT JOIN staged_deletion s ON s.media_id = a.media_id
                      WHERE a.deck_key = ? GROUP BY a.media_id)
                """, arguments: [deck.key]) ?? SessionRecap()
        }
    }

    public func historyCount(_ deck: DeckID) async throws -> Int {
        try await database.writer.read { try Int.fetchOne($0, sql: "SELECT COUNT(*) FROM swipe_action WHERE deck_key = ?", arguments: [deck.key]) ?? 0 }
    }

    // MARK: Decisions

    /// Records a swipe. `collectionID` is required for `.album`.
    public func record(_ decision: SwipeDecision, item id: Int64, deck: DeckID, collectionID: String? = nil, at date: Date = .now) async throws -> RecordedSwipe {
        precondition(decision != .album || collectionID != nil, "an album swipe needs an album")
        return try await database.writer.write { db in
            var recorded = decision
            var changed = false
            let now = date.millis
            func keep() throws {
                try db.execute(sql: "DELETE FROM staged_deletion WHERE media_id = ?", arguments: [id])
                try db.execute(sql: "INSERT OR REPLACE INTO keep_decision VALUES (?, ?, ?)", arguments: [id, now, deck.key])
            }
            switch decision {
            // The history keeps it out of this deck, the pile makes it easy to find again.
            case .later: try Self.addToPile(id, db)
            case .keep: try keep()
            case .delete:
                try db.execute(sql: "DELETE FROM keep_decision WHERE media_id = ?", arguments: [id])
                try db.execute(sql: "INSERT OR REPLACE INTO staged_deletion VALUES (?, ?, ?)", arguments: [id, now, deck.key])
                if try !Bool.fetchOne(db, sql: "SELECT EXISTS(SELECT 1 FROM staged_deletion WHERE media_id = ?)", arguments: [id])! {
                    try keep()
                    recorded = .keep
                }
            case .favorite:
                try keep()
                try db.execute(sql: "UPDATE media_item SET is_favorite = 1 WHERE id = ? AND is_favorite = 0", arguments: [id])
                changed = db.changesCount > 0
            case .album:
                try keep()
                try db.execute(sql: """
                    INSERT OR IGNORE INTO album_member (album_id, media_id) SELECT id, ? FROM album WHERE collection_id = ?
                    """, arguments: [id, collectionID])
                changed = db.changesCount > 0
            case .shrink:
                try keep()
                try db.execute(sql: "INSERT OR IGNORE INTO shrink_request (media_id, queued_at_millis) VALUES (?, ?)", arguments: [id, now])
                if db.changesCount == 0 { recorded = .keep }
            }
            try db.execute(
                sql: "INSERT INTO swipe_action (deck_key, media_id, decision, created_at_millis, collection_id, changed_library) VALUES (?, ?, ?, ?, ?, ?)",
                arguments: [deck.key, id, recorded.rawValue, now, collectionID, changed]
            )
            return RecordedSwipe(decision: recorded, changedLibrary: changed)
        }
    }

    /// Reverts the newest swipe of this deck's session. Swipes on items that have left the library are dropped
    /// silently, so undo always brings back a card the user can see. Nil when there is nothing to undo.
    public func undo(_ deck: DeckID) async throws -> UndoneSwipe? {
        try await database.writer.write { db in
            while let row = try Row.fetchOne(db, sql: "SELECT * FROM swipe_action WHERE deck_key = ? ORDER BY id DESC LIMIT 1", arguments: [deck.key]) {
                let id: Int64 = row["media_id"]
                let changed: Bool = row["changed_library"]
                let collection: String? = row["collection_id"]
                let decision = SwipeDecision(rawValue: row["decision"]) ?? .later
                var effectKept = false
                try db.execute(sql: "DELETE FROM swipe_action WHERE id = ?", arguments: [row["id"] as Int64])
                switch decision {
                case .later:
                    try db.execute(sql: """
                        DELETE FROM id_set_member WHERE set_key = ? AND media_id = ?
                        AND NOT EXISTS (SELECT 1 FROM swipe_action WHERE media_id = ? AND decision = 'LATER')
                        """, arguments: [DeckID.laterSetKey, id, id])
                // Both tables: a deleted item may have been switched to "keep" in Review since.
                default:
                    try db.execute(sql: "DELETE FROM staged_deletion WHERE media_id = ?", arguments: [id])
                    try db.execute(sql: "DELETE FROM keep_decision WHERE media_id = ?", arguments: [id])
                }
                // A card of the pile goes back on the pile, whatever was decided about it there.
                if deck == .later { try Self.addToPile(id, db) }
                if decision == .favorite, changed {
                    try db.execute(sql: "UPDATE media_item SET is_favorite = 0 WHERE id = ?", arguments: [id])
                }
                if decision == .album, changed {
                    try db.execute(
                        sql: "DELETE FROM album_member WHERE media_id = ? AND album_id = (SELECT id FROM album WHERE collection_id = ?)",
                        arguments: [id, collection]
                    )
                }
                if decision == .shrink {
                    try db.execute(sql: "DELETE FROM shrink_request WHERE media_id = ? AND started = 0", arguments: [id])
                    effectKept = db.changesCount == 0
                }
                if let item = try MediaItem.fetchOne(db, sql: "SELECT * FROM media_item WHERE id = ?", arguments: [id]) {
                    return UndoneSwipe(item: item, decision: decision, collectionID: collection, changedLibrary: changed, effectKept: effectKept)
                }
            }
            return nil
        }
    }

    private static func addToPile(_ id: Int64, _ db: Database) throws {
        try db.execute(sql: "INSERT OR IGNORE INTO id_set_member (set_key, media_id) VALUES (?, ?)", arguments: [DeckID.laterSetKey, id])
    }

    // MARK: Delete list

    public func stagedTotals() -> AsyncValueObservation<StagedTotal> {
        ValueObservation.tracking { db in
            try StagedTotal.fetchOne(db, sql: """
                SELECT COUNT(*) AS count, COALESCE(SUM(m.size_bytes), 0) AS bytes, COALESCE(SUM(m.size_bytes IS NULL), 0) AS unknownSizeCount
                FROM staged_deletion s JOIN media_item m ON m.id = s.media_id
                """) ?? StagedTotal()
        }.removeDuplicates().values(in: database.writer)
    }

    /// The delete list, most recently added first.
    public func staged() async throws -> [MediaItem] {
        try await database.writer.read { db in
            try MediaItem.fetchAll(db, sql: """
                SELECT m.* FROM staged_deletion s JOIN media_item m ON m.id = s.media_id ORDER BY s.staged_at_millis DESC, m.id DESC
                """)
        }
    }

    /// Takes items off the delete list and keeps them, so they do not come straight back in a deck.
    public func keepInstead(_ ids: [Int64], at date: Date = .now) async throws {
        try await database.writer.write { db in
            for id in ids {
                try db.execute(sql: "DELETE FROM staged_deletion WHERE media_id = ?", arguments: [id])
                try db.execute(sql: "INSERT OR REPLACE INTO keep_decision VALUES (?, ?, 'review')", arguments: [id, date.millis])
            }
        }
    }
}
