import Foundation

/// One item as the cleanup screens see it.
public struct SmartItem: Identifiable, Hashable, Sendable {
    public let id: Int64
    public let assetID: String
    public let isVideo: Bool
    public let sizeBytes: Int64?
    public let createdMillis: Int64
    public let durationMillis: Int64?
    public let pixels: Int64
    public let isKept: Bool
    /// A favourite, or in a protected album.
    public let isProtected: Bool
    /// In a favourite or an album: someone sorted this copy already.
    public let isFiled: Bool
    let addedMillis: Int64

    /// Never selected for the user.
    public var isSpared: Bool { isKept || isProtected }
}

/// Copies with exactly the same content. `keeper` stays; nothing else is ever left out of the suggestion.
public struct DuplicateGroup: Identifiable, Hashable, Sendable {
    public let id: String
    public let items: [SmartItem]
    public let keeper: Int64

    public func removable(keeping keeper: Int64? = nil) -> [SmartItem] { items.filter { $0.id != keeper ?? self.keeper && !$0.isSpared } }
}

public struct SimilarGroup: Identifiable, Hashable, Sendable {
    public let id: Int64
    public let items: [SmartItem]
    /// The sharpest.
    public let best: Int64

    public var allButBest: [SmartItem] { items.filter { $0.id != best && !$0.isSpared } }
}

public struct ScoredItem: Hashable, Sendable {
    public let item: SmartItem
    public let score: Double
    let detail: Double?
}

/// Maps the 0...1 sliders to limits. More sensitive flags more.
public enum Sensitivity {
    public static let blurDefault = 0.4
    public static let darkDefault = 0.33

    /// On a log scale, because the score spans orders of magnitude.
    static func blurLimit(_ s: Double) -> Double { 10 * pow(40, min(1, max(0, s))) }
    static func darkLimit(_ s: Double) -> Double { 5 + min(1, max(0, s)) * 60 }
    /// A dark photo must also be nearly featureless. Brightness alone would flag white text on black.
    static func darkDetailLimit(_ s: Double) -> Double { 50 * pow(100, min(1, max(0, s))) }
}

public enum AgeRule: String, CaseIterable, Sendable {
    case days30, months6, year1

    func cutoff(_ now: Date) -> Int64 {
        let calendar = Calendar.decks
        let date = switch self {
        case .days30: calendar.date(byAdding: .day, value: -30, to: now)
        case .months6: calendar.date(byAdding: .month, value: -6, to: now)
        case .year1: calendar.date(byAdding: .year, value: -1, to: now)
        }
        return (date ?? now).millis
    }
}

/// Everything the cleanup screens show, from one read. Items on the delete list are left out everywhere. Kept and
/// protected items only appear inside groups, never selected.
public struct SmartSnapshot: Equatable, Sendable {
    public static let largeVideoBytes: Int64 = 50_000_000
    public static let listLimit = 50
    /// Darkness, not blur, explains a low score below this.
    private static let blurMinLuminance = 20.0

    public var photoCount = 0
    public var photosAnalysed = 0
    public var duplicates: [DuplicateGroup] = []
    /// Could be duplicates, but the originals are only in iCloud.
    public var duplicatesUnchecked = 0
    public var similar: [SimilarGroup] = []
    var bySharpness: [ScoredItem] = []
    var byLuminance: [ScoredItem] = []
    /// Oldest first.
    public var screenshots: [SmartItem] = []
    public var recordings: [SmartItem] = []
    /// Largest first.
    public var largeVideos: [SmartItem] = []
    /// Largest first; only with a known size.
    public var livePhotos: [SmartItem] = []
    /// Most certain first.
    public var categories: [PhotoCategory: [ScoredItem]] = [:]

    public init() {}

    public var isComplete: Bool { photosAnalysed >= photoCount }

    public func blurry(_ sensitivity: Double = Sensitivity.blurDefault) -> [SmartItem] {
        bySharpness.prefix { $0.score < Sensitivity.blurLimit(sensitivity) }.map(\.item)
    }

    public func dark(_ sensitivity: Double = Sensitivity.darkDefault) -> [SmartItem] {
        byLuminance.prefix { $0.score < Sensitivity.darkLimit(sensitivity) }.filter { ($0.detail ?? 0) < Sensitivity.darkDetailLimit(sensitivity) }.map(\.item)
    }

    public static func older(_ items: [SmartItem], than rule: AgeRule, now: Date = .now) -> [SmartItem] {
        let cutoff = rule.cutoff(now)
        return items.filter { $0.createdMillis < cutoff }
    }

    struct Row: Sendable {
        var item: SmartItem
        var kind: Kind
        var isLive = false
        var isStaged = false
        var isAnalysed = false
        var hash: UInt64?
        var sharpness: Double?
        var luminance: Double?
        var category: PhotoCategory?
        var categoryScore: Double?
        var fullHash: String?
        var isHashInCloud = false

        enum Kind: Sendable { case photo, screenshot, recording, video, other }
    }

    /// At least this share of the best sharpness counts as equally sharp.
    private static let sameSharpness = 0.9

    init(_ rows: [Row]) {
        let live = rows.filter { !$0.isStaged }
        let byID = Dictionary(uniqueKeysWithValues: live.map { ($0.item.id, $0) })

        var sameHash: [String: [SmartItem]] = [:]
        for row in live { if let hash = row.fullHash { sameHash[hash, default: []].append(row.item) } }
        duplicates = sameHash.filter { $0.value.count > 1 }.map { hash, items in
            DuplicateGroup(id: hash, items: items.sorted { $0.id < $1.id }, keeper: Self.keeper(of: items))
        }.filter { !$0.removable().isEmpty }.sorted { Self.bytes($0.removable()) == Self.bytes($1.removable()) ? $0.id < $1.id : Self.bytes($0.removable()) > Self.bytes($1.removable()) }
        duplicatesUnchecked = live.count { $0.isHashInCloud }

        let photos = live.filter { $0.kind == .photo }
        photoCount = photos.count
        photosAnalysed = photos.count(where: \.isAnalysed)
        // Extra copies of one file belong to the duplicates list, not here as well.
        let extras = Set(duplicates.flatMap { group in group.items.map(\.id).filter { $0 != group.keeper } })
        let signatures = photos.compactMap { row in row.hash.map { PhotoSignature(id: row.item.id, hash: $0, millis: row.item.createdMillis) } }.filter { !extras.contains($0.id) }
        similar = SimilarityClusterer().cluster(signatures).map { ids in
            let members = ids.compactMap { byID[$0] }
            // Scores this close say nothing, while a smaller copy of a photo really has less detail: among nearly equally sharp
            // ones the most pixels win, then the sharper one. A photo without a score ranks last.
            let equallySharp = (members.map { $0.sharpness ?? -1 }.max() ?? -1) * Self.sameSharpness
            func rank(_ row: Row) -> (Int, Int, Double, Int64) {
                let sharpness = row.sharpness ?? -1
                return (sharpness >= equallySharp ? 0 : 1, -Int(row.item.pixels), -sharpness, row.item.id)
            }
            let best = members.min { rank($0) < rank($1) }
            return SimilarGroup(id: ids[0], items: members.map(\.item), best: best?.item.id ?? ids[0])
        }.reversed()

        // Lists offer items for removal, so kept and protected ones never appear in them.
        let listable = live.filter { !$0.item.isSpared }
        func ranked(_ score: (Row) -> Double?, _ detail: (Row) -> Double? = { _ in nil }) -> [ScoredItem] {
            listable.filter { $0.kind == .photo && $0.isAnalysed }
                .compactMap { row in score(row).map { ScoredItem(item: row.item, score: $0, detail: detail(row)) } }
                .sorted { ($0.score, $0.item.id) < ($1.score, $1.item.id) }
        }
        bySharpness = ranked { ($0.luminance ?? 0) >= Self.blurMinLuminance ? $0.sharpness : nil }
        byLuminance = ranked { $0.luminance } _: { $0.sharpness }
        func oldest(_ kind: Row.Kind) -> [SmartItem] {
            listable.filter { $0.kind == kind }.map(\.item).sorted { ($0.createdMillis, $0.id) < ($1.createdMillis, $1.id) }
        }
        screenshots = oldest(.screenshot)
        recordings = oldest(.recording)
        func largest(_ rows: [Row]) -> [SmartItem] { rows.map(\.item).sorted { ($0.sizeBytes ?? 0, $1.id) > ($1.sizeBytes ?? 0, $0.id) } }
        largeVideos = Array(largest(listable.filter { $0.item.isVideo && ($0.item.sizeBytes ?? 0) >= Self.largeVideoBytes }).prefix(Self.listLimit))
        livePhotos = largest(listable.filter { $0.isLive && $0.item.sizeBytes != nil })
        for row in listable where row.kind == .photo {
            if let category = row.category, let score = row.categoryScore { categories[category, default: []].append(ScoredItem(item: row.item, score: score, detail: nil)) }
        }
        for key in categories.keys { categories[key]?.sort { ($0.score, $0.item.createdMillis) > ($1.score, $1.item.createdMillis) } }
    }

    /// A protected copy if there is one, then one in an album, then the one that came first.
    static func keeper(of items: [SmartItem]) -> Int64 {
        items.min { a, b in
            (a.isProtected ? 0 : 1, a.isFiled ? 0 : 1, a.addedMillis, a.createdMillis, a.id) < (b.isProtected ? 0 : 1, b.isFiled ? 0 : 1, b.addedMillis, b.createdMillis, b.id)
        }?.id ?? 0
    }

    public static func bytes(_ items: [SmartItem]) -> Int64 { items.reduce(0) { $0 + ($1.sizeBytes ?? 0) } }
}

/// The guided first clean-up: extra copies, and the biggest videos.
public struct QuickWin: Equatable, Sendable {
    /// Less than this is not worth a guided flow.
    public static let minimumBytes: Int64 = 100_000_000
    static let videoLimit = 20

    public let duplicates: [DuplicateGroup]
    public let videos: [SmartItem]

    public init(_ snapshot: SmartSnapshot) {
        duplicates = snapshot.duplicates
        // A video that has copies is left to its group, so a keeper can never be selected from the other list.
        let grouped = Set(duplicates.flatMap { $0.items.map(\.id) })
        videos = Array(snapshot.largeVideos.filter { !grouped.contains($0.id) }.prefix(Self.videoLimit))
    }

    public var extras: [SmartItem] { duplicates.flatMap { $0.removable() } }
    public var bytes: Int64 { SmartSnapshot.bytes(extras + videos) }
    public var isWorthwhile: Bool { bytes >= Self.minimumBytes }
}
