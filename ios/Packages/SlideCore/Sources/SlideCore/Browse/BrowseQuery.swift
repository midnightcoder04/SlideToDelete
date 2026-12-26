import CryptoKit
import Foundation

/// Kinds the browser can show; several are OR-ed. "Photos" and "videos" leave out the more specific kinds, except
/// that a Live Photo is also a photo.
public enum MediaKind: String, Codable, CaseIterable, Sendable {
    case photo, live, video, screenshot, screenRecording, animated

    var sql: String {
        switch self {
        case .photo: "(m.media_type = 'IMAGE' AND m.is_screenshot = 0 AND m.is_animated = 0)"
        case .live: "m.is_live = 1"
        case .video: "(m.media_type = 'VIDEO' AND m.is_screen_recording = 0)"
        case .screenshot: "m.is_screenshot = 1"
        case .screenRecording: "m.is_screen_recording = 1"
        case .animated: "m.is_animated = 1"
        }
    }
}

public enum ResolutionRule: String, Codable, CaseIterable, Sendable {
    /// Videos whose longer edge is at least 3840 pixels.
    case video4K
    /// Photos of 20 megapixels or more.
    case largePhoto
    /// Images under one megapixel: stickers, thumbnails, saved web pictures.
    case smallImage
}

/// Relative rules stay relative when saved: "last 30 days" always means the 30 days before now.
public enum DateRule: Hashable, Codable, Sendable {
    public enum Preset: String, Codable, CaseIterable, Sendable { case last7Days, last30Days, olderThan6Months, olderThan1Year, olderThan2Years }

    /// A calendar day, the same day wherever the phone is.
    public struct Day: Hashable, Codable, Sendable {
        public let year: Int, month: Int, day: Int

        public init(_ date: Date, calendar: Calendar = .decks) {
            let parts = calendar.dateComponents([.year, .month, .day], from: date)
            (year, month, day) = (parts.year ?? 1970, parts.month ?? 1, parts.day ?? 1)
        }

        public func start(in calendar: Calendar = .decks) -> Date { calendar.date(from: DateComponents(year: year, month: month, day: day)) ?? .now }
    }

    case any
    case preset(Preset)
    case year(Int)
    /// Both days are included; nil is open.
    case days(from: Day?, to: Day?)

    func range(now: Date, calendar: Calendar) -> Range<Int64>? {
        func ago(_ unit: Calendar.Component, _ n: Int) -> Int64 { (calendar.date(byAdding: unit, value: -n, to: now) ?? now).millis }
        switch self {
        case .any: return nil
        case .preset(.last7Days): return ago(.day, 7)..<Int64.max
        case .preset(.last30Days): return ago(.day, 30)..<Int64.max
        case .preset(.olderThan6Months): return Int64.min..<ago(.month, 6)
        case .preset(.olderThan1Year): return Int64.min..<ago(.year, 1)
        case .preset(.olderThan2Years): return Int64.min..<ago(.year, 2)
        case .year(let year):
            guard let start = calendar.date(from: DateComponents(year: year)), let end = calendar.date(from: DateComponents(year: year + 1)) else { return nil }
            return start.millis..<end.millis
        case .days(let from, let to):
            let start = from?.start(in: calendar).millis ?? .min
            let end = to.flatMap { calendar.date(byAdding: .day, value: 1, to: $0.start(in: calendar))?.millis } ?? .max
            return start..<max(start, end)
        }
    }
}

/// Everything the browser can filter on, in user terms. Saved as JSON and turned into SQL each time it runs.
/// Upper bounds are exclusive.
public struct BrowseFilter: Hashable, Codable, Sendable {
    public var kinds: Set<MediaKind> = []
    public var minSize: Int64?
    public var maxSize: Int64?
    public var date = DateRule.any
    public var albumIDs: Set<Int64> = []
    public var minDuration: Int64?
    public var maxDuration: Int64?
    public var resolution: ResolutionRule?
    public var name = ""
    public var hidesKept = false
    public var hidesStaged = false
    /// Restricts to a stored smart-cleanup result.
    public var setKey: String?

    public init() {}

    /// How many different restrictions are set, for the badge on the filter button. The name has its own field.
    public var activeCount: Int {
        [!kinds.isEmpty, minSize != nil || maxSize != nil, date != .any, !albumIDs.isEmpty, minDuration != nil || maxDuration != nil,
         resolution != nil, hidesKept || hidesStaged, setKey != nil].count { $0 }
    }

    func mediaFilter(now: Date, calendar: Calendar) -> MediaFilter {
        var filter = MediaFilter()
        filter.kinds = kinds
        filter.minSize = minSize
        filter.maxSize = maxSize
        filter.dateRanges = date.range(now: now, calendar: calendar).map { [$0] } ?? []
        filter.albumIDs = albumIDs
        filter.minDuration = minDuration
        filter.maxDuration = maxDuration
        filter.resolution = resolution
        let text = name.trimmingCharacters(in: .whitespaces)
        filter.nameContains = text.isEmpty ? nil : text
        filter.hidesKept = hidesKept
        filter.hidesStaged = hidesStaged
        filter.setKey = setKey
        return filter
    }
}

/// A filter and its order: what the browser shows, what a saved filter stores, what a custom deck swipes.
public struct BrowseQuery: Hashable, Codable, Sendable {
    public var filter = BrowseFilter()
    public var order = DeckOrder.newest

    public init(filter: BrowseFilter = BrowseFilter(), order: DeckOrder = .newest) {
        self.filter = filter
        self.order = order
    }

    var json: String {
        get throws {
            let encoder = JSONEncoder()
            encoder.outputFormatting = .sortedKeys
            return String(decoding: try encoder.encode(self), as: UTF8.self)
        }
    }

    init?(json: String) {
        guard let query = try? JSONDecoder().decode(BrowseQuery.self, from: Data(json.utf8)) else { return nil }
        self = query
    }

    /// The deck for this query without saving it. Equal queries share one deck and so one swipe session. Whether kept
    /// items are hidden makes no difference: a deck always hides them.
    var unsavedDeck: DeckID {
        let f = filter
        let parts: [String] = [
            f.kinds.map(\.rawValue).sorted().joined(separator: ","), "\(f.minSize ?? -1)", "\(f.maxSize ?? -1)", "\(f.date)",
            f.albumIDs.sorted().map(String.init).joined(separator: ","), "\(f.minDuration ?? -1)", "\(f.maxDuration ?? -1)",
            f.resolution?.rawValue ?? "", f.setKey ?? "", order.rawValue, f.name.trimmingCharacters(in: .whitespaces),
        ]
        let digest = SHA256.hash(data: Data(parts.joined(separator: "|").utf8))
        return .custom("filter:" + digest.prefix(10).map { ($0 < 16 ? "0" : "") + String($0, radix: 16) }.joined())
    }
}
