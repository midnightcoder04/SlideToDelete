import Foundation
import GRDB

/// Where a deleted item was put on the delete list. Stored by name, so never rename a case.
public enum CleanupSource: String, CaseIterable, Codable, Sendable {
    case swiping, browsing, cleanup, shrinking, copied

    /// What `staged_deletion.deck_key` says. Anything that is not one of these is a swipe deck.
    init(deckKey: String?) {
        self = switch deckKey {
        case "browse": .browsing
        case "cleanup": .cleanup
        case "shrink": .shrinking
        case "copied": .copied
        default: .swiping
        }
    }

    public var deckKey: String {
        switch self {
        case .swiping: "all"
        case .browsing: "browse"
        case .cleanup: "cleanup"
        case .shrinking: "shrink"
        case .copied: "copied"
        }
    }
}

/// How an item got on the delete list. Has to be read before it is deleted.
public struct DeletionOrigin: Equatable, Sendable {
    public var source = CleanupSource.swiping
    /// Size of the smaller copies that stay. They are not space won.
    public var copyBytes: Int64 = 0

    public init(source: CleanupSource = .swiping, copyBytes: Int64 = 0) {
        self.source = source
        self.copyBytes = copyBytes
    }
}

public struct WeekTotal: Equatable, Identifiable, Sendable {
    public let start: Date
    public var bytes: Int64

    public var id: Date { start }
}

public struct SourceTotal: Equatable, Identifiable, Sendable {
    public let source: CleanupSource
    public let items: Int
    public let bytes: Int64

    public var id: CleanupSource { source }
}

public struct CleanupStats: Equatable, Sendable {
    /// Oldest first, ending with this week. Weeks without a cleanup are there with zero.
    public var weeks: [WeekTotal] = []
    /// Largest first.
    public var sources: [SourceTotal] = []
    public var since: Date?
    /// Items in the library that are marked as kept right now.
    public var keptCount = 0

    /// Weeks are calendar weeks, so a clock change never moves a cleanup into the wrong one.
    static func weeks(_ events: [(at: Date, bytes: Int64)], now: Date, calendar: Calendar, count: Int) -> [WeekTotal] {
        guard let current = calendar.dateInterval(of: .weekOfYear, for: now)?.start else { return [] }
        var weeks = (0..<count).reversed().compactMap { calendar.date(byAdding: .weekOfYear, value: -$0, to: current) }.map { WeekTotal(start: $0, bytes: 0) }
        for event in events where event.at <= now {
            guard let start = calendar.dateInterval(of: .weekOfYear, for: event.at)?.start,
                  let i = weeks.firstIndex(where: { $0.start == start }) else { continue }
            weeks[i].bytes += event.bytes
        }
        return weeks
    }
}

extension StatsStore {
    public func origins(of ids: [Int64]) async throws -> [Int64: DeletionOrigin] {
        try await reader { db in
            var found: [Int64: DeletionOrigin] = [:]
            for id in ids {
                let source = CleanupSource(deckKey: try String.fetchOne(db, sql: "SELECT deck_key FROM staged_deletion WHERE media_id = ?", arguments: [id]))
                let copies = source != .shrinking ? 0 : try Int64.fetchOne(
                    db, sql: "SELECT COALESCE(SUM(copy_bytes), 0) FROM shrink_job WHERE media_id = ? AND state = 'done'", arguments: [id]
                ) ?? 0
                found[id] = DeletionOrigin(source: source, copyBytes: copies)
            }
            return found
        }
    }

    /// Notes a finished deletion, split by how the items got on the list.
    public func recordCleanup(of items: [MediaItem], origins: [Int64: DeletionOrigin], at date: Date = .now) async throws {
        var parts: [CleanupSource: (items: Int, bytes: Int64)] = [:]
        for item in items {
            let origin = origins[item.id] ?? DeletionOrigin()
            parts[origin.source, default: (0, 0)].items += 1
            parts[origin.source, default: (0, 0)].bytes += max(0, (item.sizeBytes ?? 0) - origin.copyBytes)
        }
        for (source, part) in parts { try await recordCleanup(itemCount: part.items, bytes: part.bytes, source: source, at: date) }
    }

    public func details(now: Date = .now, calendar: Calendar = .current, weeks: Int = 12) async throws -> CleanupStats {
        try await reader { db in
            var stats = CleanupStats()
            let events = try Row.fetchAll(db, sql: "SELECT at_millis, bytes FROM cleanup_event ORDER BY at_millis").map { row in
                (at: Date(timeIntervalSince1970: Double(row["at_millis"] as Int64) / 1000), bytes: row["bytes"] as Int64)
            }
            stats.since = events.first?.at
            stats.weeks = CleanupStats.weeks(events, now: now, calendar: calendar, count: weeks)
            stats.sources = try Row.fetchAll(db, sql: "SELECT source, SUM(item_count) AS items, SUM(bytes) AS bytes FROM cleanup_event GROUP BY source ORDER BY bytes DESC, source").compactMap { row in
                CleanupSource(rawValue: row["source"]).map { SourceTotal(source: $0, items: row["items"], bytes: row["bytes"]) }
            }
            stats.keptCount = try Int.fetchOne(db, sql: "SELECT COUNT(*) FROM keep_decision k JOIN media_item m ON m.id = k.media_id") ?? 0
            return stats
        }
    }
}

/// One day of the "On this day" widget.
public struct DayPreview: Equatable, Sendable {
    public let day: Date
    public let undecided: Int
    public let coverAssetID: String?
}

extension SwipeStore {
    /// What "On this day" will hold today and on the days after, so the widget is right without the app being opened.
    public func onThisDay(from today: Date = .now, days: Int, calendar: Calendar = .decks) async throws -> [DayPreview] {
        try await reader { db in
            try (0..<days).compactMap { offset in
                guard let day = calendar.date(byAdding: .day, value: offset, to: calendar.startOfDay(for: today)) else { return nil }
                let (sql, arguments) = DeckQueries.filter(DeckID.onThisDay.definition(calendar: calendar, today: day).filter)
                let ids = try String.fetchAll(db, sql: """
                    SELECT m.asset_id FROM media_item m WHERE \(sql) AND \(DeckQueries.undecided) ORDER BY m.is_screenshot, m.media_type = 'VIDEO', m.created_millis, m.id
                    """, arguments: arguments)
                return DayPreview(day: day, undecided: ids.count, coverAssetID: ids.first)
            }
        }
    }
}
