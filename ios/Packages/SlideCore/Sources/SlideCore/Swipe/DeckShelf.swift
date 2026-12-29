import Foundation
import GRDB

/// One deck as the lists show it.
public struct DeckEntry: Identifiable, Hashable, Sendable {
    public let id: DeckID
    /// Only albums and saved filters carry a name of their own.
    public var name: String?
    public var itemCount: Int
    public var undecidedCount: Int
    /// Known sizes only.
    public var totalBytes: Int64
    public var newestMillis: Int64
    public var coverAssetID: String?

    public init(id: DeckID, name: String? = nil, itemCount: Int, undecidedCount: Int, totalBytes: Int64 = 0, newestMillis: Int64 = 0, coverAssetID: String? = nil) {
        self.id = id
        self.name = name
        self.itemCount = itemCount
        self.undecidedCount = undecidedCount
        self.totalBytes = totalBytes
        self.newestMillis = newestMillis
        self.coverAssetID = coverAssetID
    }

    public var isFinished: Bool { undecidedCount == 0 }
    public var progress: Double { itemCount == 0 ? 0 : Double(itemCount - undecidedCount) / Double(itemCount) }
}

/// All decks that can be opened. Albums come largest first, months newest first; empty ones are left out.
public struct DeckShelf: Equatable, Sendable {
    public var builtIns: [DeckEntry] = []
    /// Nil when there is nothing to sort for today.
    public var onThisDay: DeckEntry?
    /// The deck of the latest swipe, while something is left in it.
    public var unfinished: DeckEntry?
    public var saved: [DeckEntry] = []
    public var albums: [DeckEntry] = []
    public var months: [DeckEntry] = []

    public init() {}

    static func fetch(_ db: Database, today: Date = .now) throws -> DeckShelf {
        var known: [MediaFilter: DeckEntry] = [:]
        // Several decks hold the same items in another order; those are counted once.
        func entry(_ id: DeckID) throws -> DeckEntry {
            let deck = try SwipeStore.definition(of: id, db, today: today)
            var counts = try known[deck.filter] ?? count(deck.filter, id, db)
            known[deck.filter] = counts
            let seed = try Int64.fetchOne(db, sql: "SELECT random_seed FROM swipe_session WHERE deck_key = ?", arguments: [id.key]) ?? 0
            counts = DeckEntry(id: id, itemCount: counts.itemCount, undecidedCount: counts.undecidedCount, totalBytes: counts.totalBytes)
            counts.coverAssetID = try DeckQueries.queue(deck, seed: seed, limit: 1).fetchOne(db)?.assetID
            return counts
        }

        var shelf = DeckShelf()
        shelf.builtIns = try DeckID.builtIns.map(entry)
        let later = try entry(.later)
        if !later.isFinished { shelf.builtIns.insert(later, at: 1) }
        shelf.onThisDay = try entry(.onThisDay)
        if shelf.onThisDay?.isFinished == true { shelf.onThisDay = nil }
        shelf.saved = try BrowseStore.saved(db).map { filter in
            var deck = try entry(filter.id)
            deck.name = filter.name
            return deck
        }
        shelf.albums = try Row.fetchAll(db, sql: """
            SELECT a.id AS album, a.title AS title, \(totals) FROM album a JOIN album_member am ON am.album_id = a.id JOIN media_item m ON m.id = am.media_id
            GROUP BY a.id ORDER BY bytes DESC, a.id
            """).map { row in DeckEntry(id: .album(row["album"]), name: row["title"], row) }
        // The lower bound leaves out items without any date.
        shelf.months = try Row.fetchAll(db, sql: """
            SELECT strftime('%Y-%m', m.created_millis / 1000, 'unixepoch', 'localtime') AS month, \(totals)
            FROM media_item m WHERE m.created_millis > -5000000000000 GROUP BY month ORDER BY month DESC
            """).compactMap { row in
                DeckID(key: "month:" + (row["month"] as String? ?? "")).map { DeckEntry(id: $0, name: nil, row) }
            }
        if let key = try String.fetchOne(db, sql: "SELECT deck_key FROM swipe_action ORDER BY id DESC LIMIT 1"), let id = DeckID(key: key) {
            let all = shelf.builtIns + shelf.saved + shelf.albums + shelf.months
            let last = try id == .onThisDay ? nil : all.first { $0.id == id } ?? (id.isLookedUp ? entry(id) : nil)
            if let last, !last.isFinished { shelf.unfinished = last }
        }
        return shelf
    }

    /// `m.asset_id` next to a single MAX() is the row that has the maximum: the newest item is the cover.
    private static let totals = """
        COUNT(*) AS items, COALESCE(SUM(m.size_bytes), 0) AS bytes, SUM(CASE WHEN \(DeckQueries.undecided) THEN 1 ELSE 0 END) AS undecided, \
        MAX(m.created_millis) AS newest, m.asset_id AS cover
        """

    private static func count(_ filter: MediaFilter, _ id: DeckID, _ db: Database) throws -> DeckEntry {
        let (sql, arguments) = DeckQueries.filter(filter)
        let row = try Row.fetchOne(db, sql: """
            SELECT COUNT(*) AS items, COALESCE(SUM(m.size_bytes), 0) AS bytes,
                   COALESCE(SUM(CASE WHEN \(DeckQueries.undecided) THEN 1 ELSE 0 END), 0) AS undecided
            FROM media_item m WHERE \(sql)
            """, arguments: arguments)
        return DeckEntry(id: id, itemCount: row?["items"] ?? 0, undecidedCount: row?["undecided"] ?? 0, totalBytes: row?["bytes"] ?? 0)
    }
}

private extension DeckEntry {
    init(id: DeckID, name: String?, _ row: Row) {
        self.init(id: id, name: name, itemCount: row["items"], undecidedCount: row["undecided"], totalBytes: row["bytes"], newestMillis: row["newest"], coverAssetID: row["cover"])
    }
}

private extension DeckID {
    /// Decks that can be continued but are not listed.
    var isLookedUp: Bool {
        if case .custom = self { true } else { self == .round }
    }
}
