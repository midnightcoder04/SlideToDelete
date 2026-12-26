import Foundation

public enum DeckOrder: String, Codable, Sendable { case newest, oldest, largest, random }

/// Which items a deck contains. Every field is an independent restriction; nil and empty mean "no restriction".
/// Lower bounds are inclusive, upper bounds exclusive.
public struct MediaFilter: Equatable, Sendable {
    public var type: MediaType?
    public var screenshotsOnly = false
    public var albumID: Int64?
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
    case album(Int64)
    case month(year: Int, month: Int)

    public static let builtIns: [DeckID] = [.all, .screenshots, .videos, .largest, .random]

    public var key: String {
        switch self {
        case .all: "all"
        case .screenshots: "screenshots"
        case .videos: "videos"
        case .largest: "largest"
        case .random: "random"
        case .album(let id): "album:\(id)"
        case .month(let year, let month): "month:" + pad(year, 4) + "-" + pad(month, 2)
        }
    }

    public init?(key: String) {
        if let fixed = Self.builtIns.first(where: { $0.key == key }) {
            self = fixed
        } else if key.hasPrefix("album:"), let id = Int64(key.dropFirst(6)) {
            self = .album(id)
        } else if key.hasPrefix("month:") {
            let parts = key.dropFirst(6).split(separator: "-", omittingEmptySubsequences: false)
            guard parts.count == 2, parts[0].count == 4, parts[1].count == 2,
                  let year = Int(parts[0]), let month = Int(parts[1]), (1...12).contains(month) else { return nil }
            self = .month(year: year, month: month)
        } else {
            return nil
        }
    }

    public func definition(calendar: Calendar = .current) -> DeckDefinition {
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
        case .album(let id): filter.albumID = id
        case .month(let year, let month):
            order = .oldest
            if let start = calendar.date(from: DateComponents(year: year, month: month, day: 1)),
               let end = calendar.date(byAdding: .month, value: 1, to: start) {
                filter.dateRanges = [start.millis..<end.millis]
            }
        }
        return DeckDefinition(id: self, filter: filter, order: order)
    }
}

private func pad(_ value: Int, _ length: Int) -> String {
    let text = String(value)
    return String(repeating: "0", count: max(0, length - text.count)) + text
}

extension Date {
    public var millis: Int64 { Int64((timeIntervalSince1970 * 1000).rounded()) }
}
