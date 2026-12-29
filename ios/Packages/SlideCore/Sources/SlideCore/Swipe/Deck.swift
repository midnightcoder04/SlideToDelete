import Foundation

public enum DeckOrder: String, Codable, Sendable { case newest, oldest, largest, smallest, longest, name, random, largestHere }

/// Which items a deck contains. Every field is an independent restriction; nil and empty mean "no restriction".
/// Lower bounds are inclusive, upper bounds exclusive.
public struct MediaFilter: Hashable, Sendable {
    public var type: MediaType?
    public var screenshotsOnly = false
    /// OR-ed.
    public var albumIDs: Set<Int64> = []
    public var kinds: Set<MediaKind> = []
    public var minSize: Int64?
    public var maxSize: Int64?
    public var minDuration: Int64?
    public var maxDuration: Int64?
    public var resolution: ResolutionRule?
    public var nameContains: String?
    public var hidesKept = false
    public var hidesStaged = false
    public var dateRanges: [Range<Int64>] = []
    public var setKey: String?

    public init() {}
}

public struct DeckDefinition: Equatable, Sendable {
    public let id: DeckID
    public let filter: MediaFilter
    public let order: DeckOrder
}

/// Stable identity of a deck. `key` is persisted, so existing formats must never change meaning.
public enum DeckID: Hashable, Sendable {
    case all, screenshots, videos, largest, random
    /// Largest first, with originals that are really on this device before those only in iCloud.
    case biggestHere
    case album(Int64)
    case month(year: Int, month: Int)
    /// A few random items, picked by `SwipeStore.startRound`.
    case round
    /// The "Decide later" pile: everything skipped in any deck and not decided since. Opening it offers all of it again.
    case later
    /// Taken on today's day and month in an earlier year. Its session starts over each day.
    case onThisDay
    /// A filter from Browse: "saved:<uuid>" or "filter:<hash>". What it holds is looked up in the database.
    case custom(String)

    static let roundSetKey = "round"
    static let laterSetKey = "later"

    /// Fixed decks in the order the list shows them. `later` joins them while it has items.
    public static let builtIns: [DeckID] = [.all, .screenshots, .videos, .largest, .biggestHere, .random]

    public var key: String {
        switch self {
        case .all: "all"
        case .screenshots: "screenshots"
        case .videos: "videos"
        case .largest: "largest"
        case .random: "random"
        case .biggestHere: "biggest_here"
        case .album(let id): "album:\(id)"
        case .round: "round"
        case .later: "later"
        case .onThisDay: "on_this_day"
        case .custom(let name): "custom:" + name
        case .month(let year, let month): "month:" + pad(year, 4) + "-" + pad(month, 2)
        }
    }

    public init?(key: String) {
        if let fixed = (Self.builtIns + [.round, .later, .onThisDay]).first(where: { $0.key == key }) {
            self = fixed
        } else if key.hasPrefix("album:"), let id = Int64(key.dropFirst(6)) {
            self = .album(id)
        } else if key.hasPrefix("custom:"), key.count > 7 {
            self = .custom(String(key.dropFirst(7)))
        } else if key.hasPrefix("month:") {
            let parts = key.dropFirst(6).split(separator: "-", omittingEmptySubsequences: false)
            guard parts.count == 2, parts[0].count == 4, parts[1].count == 2,
                  let year = Int(parts[0]), let month = Int(parts[1]), (1...12).contains(month) else { return nil }
            self = .month(year: year, month: month)
        } else {
            return nil
        }
    }

    public func definition(calendar: Calendar = .decks, today: Date = .now) -> DeckDefinition {
        var filter = MediaFilter()
        var order = DeckOrder.newest
        switch self {
        case .all: break
        case .screenshots:
            filter.screenshotsOnly = true
            order = .oldest // the oldest are the most likely to be stale
        case .videos:
            filter.type = .video
            order = .largest
        case .largest: order = .largest
        case .random: order = .random
        case .biggestHere: order = .largestHere
        case .album(let id): filter.albumIDs = [id]
        // Matches nothing, which is right for a deck that was removed. `SwipeStore.definition` finds the real one.
        case .custom: filter.setKey = key
        case .round:
            filter.setKey = Self.roundSetKey
            order = .random
        case .later: filter.setKey = Self.laterSetKey
        case .onThisDay:
            filter.dateRanges = Self.earlierYears(of: today, calendar: calendar)
            order = .oldest
        case .month(let year, let month):
            order = .oldest
            if let start = calendar.date(from: DateComponents(year: year, month: month, day: 1)),
               let end = calendar.date(byAdding: .month, value: 1, to: start) {
                filter.dateRanges = [start.millis..<end.millis]
            }
        }
        return DeckDefinition(id: self, filter: filter, order: order)
    }

    /// The same day in every earlier year since 1970. 29 February only exists in leap years; in other years its items
    /// join 28 February, so they are not left out for four years.
    private static func earlierYears(of today: Date, calendar: Calendar) -> [Range<Int64>] {
        let now = calendar.dateComponents([.year, .month, .day], from: today)
        guard let year = now.year, let month = now.month, let day = now.day, year > 1970 else { return [] }
        func isLeap(_ y: Int) -> Bool { y % 4 == 0 && (y % 100 != 0 || y % 400 == 0) }
        return (1970..<year).compactMap { earlier in
            if month == 2, day == 29, !isLeap(earlier) { return nil }
            let days = month == 2 && day == 28 && !isLeap(year) && isLeap(earlier) ? 2 : 1
            guard let start = calendar.date(from: DateComponents(year: earlier, month: month, day: day)),
                  let end = calendar.date(byAdding: .day, value: days, to: start) else { return nil }
            return start.millis..<end.millis
        }
    }
}

extension Calendar {
    /// Month decks are named by Gregorian year and month, whatever calendar the phone shows.
    public static var decks: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        return calendar
    }
}

private func pad(_ value: Int, _ length: Int) -> String {
    let text = String(value)
    return String(repeating: "0", count: max(0, length - text.count)) + text
}

extension Date {
    public var millis: Int64 { Int64((timeIntervalSince1970 * 1000).rounded()) }
}
