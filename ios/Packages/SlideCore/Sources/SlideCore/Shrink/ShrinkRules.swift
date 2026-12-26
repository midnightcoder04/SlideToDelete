import Foundation

/// What a job makes. Stored by name; never rename.
public enum ShrinkKind: String, CaseIterable, Sendable {
    /// A smaller HEIC of a JPEG or PNG.
    case photo
    /// A smaller HEVC video.
    case video
    /// A Live Photo's still picture, untouched, without the clip.
    case still
    /// Part of a video, without encoding it again.
    case trim
}

/// Stored by name; never rename. `balanced` keeps the resolution, the others cap the short side.
public enum VideoPreset: String, CaseIterable, Sendable {
    case balanced, smaller, smallest

    var maxShortSide: Int? {
        switch self {
        case .balanced: nil
        case .smaller: 1080
        case .smallest: 720
        }
    }

    /// HEVC bits per pixel per frame.
    var bitsPerPixel: Double {
        switch self {
        case .balanced: 0.075
        case .smaller: 0.065
        case .smallest: 0.055
        }
    }

    /// So an already efficient file is still made clearly smaller, or skipped.
    var maxSourceFraction: Double {
        switch self {
        case .balanced: 0.6
        case .smaller: 0.5
        case .smallest: 0.4
        }
    }
}

/// Stored by name; never rename.
public enum PhotoPreset: String, CaseIterable, Sendable {
    /// Kept only when `Similarity` finds no visible difference.
    case identical
    /// One encode at a lower quality and size, not compared.
    case smaller

    var qualities: [Double] { self == .identical ? [0.8, 0.88] : [0.6] }
    var maxLongSide: Int? { self == .identical ? nil : 3072 }
}

/// Why an item was left as it is. Stored by name; never rename.
public enum SkipReason: String, Error, Sendable {
    case gone, changed, edited, onlyInCloud, format, animated, transparent, hdrPhoto, deepColor, tooLarge
    case alreadySmall, notWorthIt, notIdentical, slowMotion, spatial, unsupportedVideo, unreadable, badRange, notLive
}

/// Stored by name; never rename.
public enum FailReason: String, Error, Sendable { case encoder, verification, write, interrupted, unexpected }

public enum ShrinkOutcome: Equatable, Sendable {
    case done(copyAssetID: String, copyBytes: Int64)
    case skipped(SkipReason)
    case failed(FailReason)
}

public enum ShrinkPolicy {
    /// An estimate has to promise this much before a file is tried.
    static let plannedSaving = 0.20
    /// A result stays only when it is at least this much smaller.
    static let requiredSaving = 0.10
    static let minVideoSaving: Int64 = 2_000_000
    static let minPhotoSaving: Int64 = 200_000
    static let minPhotoBytes: Int64 = 1_000_000
    static let freeSpaceReserve: Int64 = 500_000_000

    static func isWorthTrying(_ original: Int64, _ estimate: Int64, minSaving: Int64) -> Bool {
        original - estimate >= minSaving && Double(original - estimate) >= Double(original) * plannedSaving
    }

    public static func isSmallEnough(_ original: Int64, _ result: Int64) -> Bool {
        result > 0 && Double(result) <= Double(original) * (1 - requiredSaving)
    }

    /// The downloaded original, the new file and its copy in the library exist at the same time.
    public static func hasRoom(free: Int64, for original: Int64) -> Bool { free >= 3 * original + freeSpaceReserve }
}

public struct VideoFacts: Equatable, Sendable {
    var bytes: Int64
    var width: Int
    var height: Int
    var seconds: Double
    var frameRate: Double?
    var videoBitrate: Double?
    var audioBitrate: Double

    public init(bytes: Int64, width: Int, height: Int, seconds: Double, frameRate: Double? = nil, videoBitrate: Double? = nil, audioBitrate: Double = 128_000) {
        self.bytes = bytes
        self.width = width
        self.height = height
        self.seconds = seconds
        self.frameRate = frameRate
        self.videoBitrate = videoBitrate
        self.audioBitrate = audioBitrate
    }
}

public struct VideoPlan: Equatable, Sendable {
    public let width: Int
    public let height: Int
    public let bitrate: Int
    public let estimate: Int64

    private static let overshoot = 1.25
    private static let container = 1.02

    /// Nil when it would not become clearly smaller.
    public init?(_ v: VideoFacts, _ preset: VideoPreset) {
        guard v.width > 0, v.height > 0, v.seconds > 0, v.bytes > 0 else { return nil }
        let short = min(v.width, v.height)
        let scale = preset.maxShortSide.map { min(1, Double($0) / Double(short)) } ?? 1
        func even(_ n: Double) -> Int { max(2, Int(n.rounded()) / 2 * 2) }
        width = even(Double(v.width) * scale)
        height = even(Double(v.height) * scale)
        let fps = min(60, max(24, v.frameRate ?? 30))
        let source = v.videoBitrate.flatMap { $0 > 0 ? $0 : nil } ?? (Double(v.bytes) * 8 / v.seconds - v.audioBitrate)
        var target = Double(width * height) * fps * preset.bitsPerPixel
        if source > 0 { target = min(target, source * preset.maxSourceFraction) }
        bitrate = Int(max(400_000, target))
        estimate = Int64((Double(bitrate) * Self.overshoot + v.audioBitrate) * v.seconds / 8 * Self.container)
        guard ShrinkPolicy.isWorthTrying(v.bytes, estimate, minSaving: ShrinkPolicy.minVideoSaving) else { return nil }
    }
}

/// Estimates from the index alone, to rank candidates. The finished file decides.
public enum ShrinkEstimate {
    /// Expected size, or nil when it is not worth trying.
    public static func photo(bytes: Int64, width: Int, height: Int, fileName: String?, preset: PhotoPreset) -> Int64? {
        guard bytes >= ShrinkPolicy.minPhotoBytes, width > 0, height > 0, let name = fileName?.lowercased() else { return nil }
        let isPNG = name.hasSuffix(".png")
        guard isPNG || name.hasSuffix(".jpg") || name.hasSuffix(".jpeg") else { return nil }
        let pixels = Double(width * height)
        let scale = preset.maxLongSide.map { min(1, Double($0) / Double(max(width, height))) } ?? 1
        // Measured on camera JPEGs: 45 to 63 % of the original at the first quality, down to 0.16 bytes per pixel.
        if !isPNG, Double(bytes) / pixels < 0.14 { return nil }
        let estimate = Int64(min(pixels * scale * scale * (preset == .identical ? 0.20 : 0.10), Double(bytes) * (preset == .identical ? 0.6 : 0.4)))
        return ShrinkPolicy.isWorthTrying(bytes, estimate, minSaving: ShrinkPolicy.minPhotoSaving) ? estimate : nil
    }

    /// The still of a Live Photo is roughly half of it.
    public static func still(bytes: Int64) -> Int64 { bytes / 2 }
}
