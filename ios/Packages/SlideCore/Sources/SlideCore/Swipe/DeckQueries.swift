import GRDB

/// SQL behind the decks; every query aliases `media_item` as `m`.
///
/// "Undecided" means not kept, not on the delete list and not protected. The swipe queue also leaves out items
/// skipped with "later" in the deck's current session.
enum DeckQueries {
    static let isFavoriteProtected =
        "(m.is_favorite = 1 AND COALESCE((SELECT value FROM setting WHERE name = 'protect_favorites'), 1) = 1)"
    static let isProtected =
        "(\(isFavoriteProtected) OR EXISTS (SELECT 1 FROM protected_album pa JOIN album_member pm ON pm.album_id = pa.album_id WHERE pm.media_id = m.id))"
    static let undecided = """
        NOT EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id) \
        AND NOT EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id) AND NOT \(isProtected)
        """
    static let notLater =
        "NOT EXISTS (SELECT 1 FROM swipe_action a WHERE a.media_id = m.id AND a.deck_key = ? AND a.decision = 'LATER')"

    static func filter(_ filter: MediaFilter) -> (sql: String, arguments: StatementArguments) {
        var parts: [String] = []
        var arguments = StatementArguments()
        if let type = filter.type {
            parts.append("m.media_type = ?")
            arguments += [type.rawValue]
        }
        if filter.screenshotsOnly { parts.append("m.is_screenshot = 1") }
        if !filter.kinds.isEmpty { parts.append("(" + filter.kinds.map(\.sql).sorted().joined(separator: " OR ") + ")") }
        if !filter.albumIDs.isEmpty {
            let ids = filter.albumIDs.sorted()
            parts.append("EXISTS (SELECT 1 FROM album_member am WHERE am.album_id IN (\(ids.map { _ in "?" }.joined(separator: ","))) AND am.media_id = m.id)")
            arguments += StatementArguments(ids)
        }
        // An unknown size or length matches no size or length rule.
        for (column, low, high) in [("m.size_bytes", filter.minSize, filter.maxSize), ("m.duration_millis", filter.minDuration, filter.maxDuration)] {
            if let low { parts.append("\(column) >= ?"); arguments += [low] }
            if let high { parts.append("\(column) < ?"); arguments += [high] }
        }
        switch filter.resolution {
        case .video4K: parts.append("(m.media_type = 'VIDEO' AND MAX(m.width, m.height) >= 3840)")
        case .largePhoto: parts.append("(m.media_type = 'IMAGE' AND m.width * m.height >= 20000000)")
        case .smallImage: parts.append("(m.media_type = 'IMAGE' AND m.width * m.height < 1000000)")
        case nil: break
        }
        if let text = filter.nameContains {
            parts.append("m.file_name LIKE ? ESCAPE '\\'")
            arguments += ["%" + text.replacing("\\", with: "\\\\").replacing("%", with: "\\%").replacing("_", with: "\\_") + "%"]
        }
        if filter.hidesKept { parts.append("NOT EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id)") }
        if filter.hidesStaged { parts.append("NOT EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id)") }
        if !filter.dateRanges.isEmpty {
            parts.append("(" + filter.dateRanges.map { _ in "(m.created_millis >= ? AND m.created_millis < ?)" }.joined(separator: " OR ") + ")")
            for range in filter.dateRanges { arguments += [range.lowerBound, range.upperBound] }
        }
        if let key = filter.setKey {
            parts.append("EXISTS (SELECT 1 FROM id_set_member x WHERE x.set_key = ? AND x.media_id = m.id)")
            arguments += [key]
        }
        return (parts.isEmpty ? "1" : parts.joined(separator: " AND "), arguments)
    }

    static func order(_ order: DeckOrder, seed: Int64) -> (sql: String, arguments: StatementArguments) {
        switch order {
        case .newest: ("m.created_millis DESC, m.id DESC", [])
        case .oldest: ("m.created_millis ASC, m.id ASC", [])
        // Unknown sizes are NULL, which SQLite puts last here.
        case .largest: ("m.size_bytes DESC, m.id DESC", [])
        case .largestHere: ("(COALESCE((SELECT place FROM media_place p WHERE p.media_id = m.id), 0) = 2), m.size_bytes DESC, m.id DESC", [])
        case .smallest: ("m.size_bytes IS NULL, m.size_bytes, m.id", [])
        case .longest: ("m.duration_millis DESC, m.id DESC", [])
        case .name: ("m.file_name IS NULL, m.file_name COLLATE NOCASE, m.id", [])
        // id * k mod p is a stable shuffle that differs per k.
        case .random: ("((m.id * ?) % 2147483647), m.id", [multiplier(seed)])
        }
    }

    static func queue(_ deck: DeckDefinition, seed: Int64, excluding: Int = 0, limit: Int) -> SQLRequest<MediaItem> {
        let (filterSQL, filterArguments) = filter(deck.filter)
        let (orderSQL, orderArguments) = order(deck.order, seed: seed)
        return SQLRequest(
            sql: "SELECT m.* FROM media_item m WHERE \(filterSQL) AND \(undecided) AND \(notLater) ORDER BY \(orderSQL) LIMIT ? OFFSET ?",
            arguments: filterArguments + [deck.id.key] + orderArguments + [limit, excluding]
        )
    }

    static func stats(_ deck: DeckDefinition) -> SQLRequest<DeckStats> {
        let (filterSQL, filterArguments) = filter(deck.filter)
        return SQLRequest(
            sql: """
                SELECT COUNT(*) AS itemCount,
                       COALESCE(SUM(CASE WHEN \(undecided) THEN 1 ELSE 0 END), 0) AS undecidedCount,
                       COALESCE(SUM(CASE WHEN \(undecided) AND \(notLater) THEN 1 ELSE 0 END), 0) AS remainingCount,
                       COALESCE(SUM(CASE WHEN \(undecided) THEN m.size_bytes ELSE 0 END), 0) AS undecidedBytes
                FROM media_item m WHERE \(filterSQL)
                """,
            arguments: [deck.id.key] + filterArguments
        )
    }

    /// Any seed mapped to 2...p-1, scrambled first (splitmix64) so similar seeds give unrelated orders.
    static func multiplier(_ seed: Int64) -> Int64 {
        var z = UInt64(bitPattern: seed) &+ 0x9E37_79B9_7F4A_7C15
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        z ^= z >> 31
        return Int64(z % 2_147_483_645) + 2
    }
}

public struct DeckStats: Equatable, Codable, Sendable, FetchableRecord {
    public var itemCount = 0
    public var undecidedCount = 0
    /// Undecided and not skipped in this session: what is left in the queue.
    public var remainingCount = 0
    /// Known sizes only.
    public var undecidedBytes: Int64 = 0

    public init() {}
}
