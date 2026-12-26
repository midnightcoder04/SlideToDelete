import SlideCore
import SwiftUI

extension Color {
    init(hex: UInt32) {
        self.init(.sRGB, red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255)
    }
}

extension Color {
    /// Behind white text. The accent colour itself is pale in dark mode, for text on black.
    static let brandFill = Color(hex: 0x3A57D5)
}

/// How each action looks and reads. Colours match the Android app and stay the same in light and dark, because they
/// are drawn on photos.
extension SwipeAction {
    var color: Color {
        switch self {
        case .delete: Color(hex: 0xE53935)
        case .keep: Color(hex: 0x2E9D4F)
        case .later: Color(hex: 0x3D8BEB)
        case .share: Color(hex: 0x546E7A)
        case .favorite: Color(hex: 0xC2185B)
        case .album: Color(hex: 0x6A4FB3)
        case .shrink: Color(hex: 0x00796B)
        }
    }

    var symbol: String {
        switch self {
        case .delete: "trash.fill"
        case .keep: "checkmark"
        case .later: "clock.fill"
        case .share: "square.and.arrow.up"
        case .favorite: "heart.fill"
        case .album: "rectangle.stack.badge.plus"
        case .shrink: "arrow.down.right.and.arrow.up.left"
        }
    }

    var title: LocalizedStringResource {
        switch self {
        case .delete: "Delete"
        case .keep: "Keep"
        case .later: "Decide later"
        case .share: "Share"
        case .favorite: "Add to Favourites"
        case .album: "Add to album"
        case .shrink: "Shrink"
        }
    }

    var stamp: LocalizedStringResource {
        switch self {
        case .delete: "DELETE"
        case .keep: "KEEP"
        case .later: "LATER"
        case .share: "SHARE"
        case .favorite: "FAVOURITE"
        case .album: "TO ALBUM"
        case .shrink: "SHRINK"
        }
    }

    /// Completes "Swipe left to ...".
    var hint: LocalizedStringResource {
        switch self {
        case .delete: "put it on the delete list"
        case .keep: "keep it"
        case .later: "decide later"
        case .share: "share it"
        case .favorite: "add it to Favourites"
        case .album: "add it to an album"
        case .shrink: "keep a smaller copy"
        }
    }
}

extension SwipeDirection {
    var title: LocalizedStringResource {
        switch self {
        case .left: "Left"
        case .up: "Up"
        case .down: "Down"
        case .right: "Right"
        }
    }

    var symbol: String { "arrow.\(rawValue)" }

    var key: KeyEquivalent {
        switch self {
        case .left: .leftArrow
        case .up: .upArrow
        case .down: .downArrow
        case .right: .rightArrow
        }
    }

    /// Unit vector on screen.
    var vector: CGSize {
        switch self {
        case .left: CGSize(width: -1, height: 0)
        case .right: CGSize(width: 1, height: 0)
        case .up: CGSize(width: 0, height: -1)
        case .down: CGSize(width: 0, height: 1)
        }
    }
}

extension DeckID {
    var title: LocalizedStringResource {
        switch self {
        case .all: "All photos and videos"
        case .screenshots: "Screenshots"
        case .videos: "Videos"
        case .largest: "Largest first"
        case .random: "Random"
        case .biggestHere: "Biggest on this device"
        case .round: "Quick round"
        case .onThisDay: "On this day"
        case .custom: "Filter"
        case .album: "Album"
        case .month(let year, let month): "\(Self.date(year, month).formatted(.dateTime.month(.wide).year()))"
        }
    }

    var symbol: String {
        switch self {
        case .all: "photo.on.rectangle.angled"
        case .screenshots: "camera.viewfinder"
        case .videos: "video.fill"
        case .largest: "arrow.up.left.and.arrow.down.right"
        case .random: "shuffle"
        case .biggestHere: "iphone"
        case .album: "rectangle.stack"
        case .round: "bolt.fill"
        case .onThisDay: "calendar.badge.clock"
        case .custom: "line.3.horizontal.decrease.circle"
        case .month: "calendar"
        }
    }
}

extension DeckID {
    /// The middle of the month, so no time zone can move it into the next one.
    static func date(_ year: Int, _ month: Int) -> Date {
        Calendar.decks.date(from: DateComponents(year: year, month: month, day: 15)) ?? .now
    }
}

extension DeckEntry {
    var title: String {
        if let name, !name.isEmpty { return name }
        if case .album = id { return String(localized: "Untitled album") }
        return String(localized: id.title)
    }

    var statusText: LocalizedStringResource {
        if itemCount == 0 { return "Empty" }
        return isFinished ? "All sorted" : "\(undecidedCount) left"
    }
}

extension Int64 {
    var sizeText: String { formatted(.byteCount(style: .file, spellsOutZero: false)) }
}

extension MediaItem {
    var sizeText: String { sizeBytes?.sizeText ?? String(localized: "Size unknown") }

    var durationText: String? {
        durationMillis.map { Duration.milliseconds($0).formatted(.time(pattern: $0 >= 3_600_000 ? .hourMinuteSecond : .minuteSecond)) }
    }

    var kindText: String {
        if type == .video { return String(localized: isScreenRecording ? "Screen recording" : "Video") }
        return String(localized: isScreenshot ? "Screenshot" : isLivePhoto ? "Live Photo" : "Photo")
    }

    var spokenText: String {
        [kindText, date.formatted(date: .long, time: .omitted), durationText, sizeText].compactMap(\.self).joined(separator: ", ")
    }
}

extension StagedTotal {
    /// "120 MB", or "120 MB+" while some sizes are unknown.
    var sizeText: String { bytes.sizeText + (unknownSizeCount > 0 ? "+" : "") }
}
