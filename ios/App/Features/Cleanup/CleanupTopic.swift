import SlideCore
import SwiftUI

/// One kind of thing worth clearing.
enum CleanupTopic: Hashable {
    case duplicates, similar, largeVideos, screenshots, recordings, blurry, dark
    case category(PhotoCategory)

    static let main: [CleanupTopic] = [.duplicates, .similar, .largeVideos, .screenshots, .recordings, .blurry, .dark]

    var key: String {
        switch self {
        case .duplicates: "duplicates"
        case .similar: "similar"
        case .largeVideos: "large_videos"
        case .screenshots: "screenshots"
        case .recordings: "recordings"
        case .blurry: "blurry"
        case .dark: "dark"
        case .category(let category): "category:" + category.rawValue
        }
    }

    var title: LocalizedStringResource {
        switch self {
        case .duplicates: "Exact duplicates"
        case .similar: "Similar photos"
        case .largeVideos: "Large videos"
        case .screenshots: "Old screenshots"
        case .recordings: "Screen recordings"
        case .blurry: "Blurry photos"
        case .dark: "Dark photos"
        case .category(.documents): "Documents and receipts"
        case .category(.food): "Food"
        case .category(.animals): "Animals"
        case .category(.people): "People"
        case .category(.scenery): "Scenery"
        case .category(.vehicles): "Vehicles"
        }
    }

    var hint: LocalizedStringResource {
        switch self {
        case .duplicates: "Every copy but one is ticked. Hold a picture to keep that one instead."
        case .similar: "Taken moments apart. Compare them, or keep only the sharpest."
        case .largeVideos: "Your biggest videos, largest first."
        case .screenshots, .recordings: "Oldest first."
        case .blurry: "The least sharp come first. It is an estimate, so have a look."
        case .dark: "Nearly black shots, often taken by accident."
        case .category: "Sorted by your device. It can be wrong, so have a look."
        }
    }

    var symbol: String {
        switch self {
        case .duplicates: "square.on.square.fill"
        case .similar: "photo.stack.fill"
        case .largeVideos: "film.fill"
        case .screenshots: "camera.viewfinder"
        case .recordings: "record.circle.fill"
        case .blurry: "camera.filters"
        case .dark: "moon.fill"
        case .category(.documents): "doc.text.fill"
        case .category(.food): "fork.knife"
        case .category(.animals): "pawprint.fill"
        case .category(.people): "person.2.fill"
        case .category(.scenery): "mountain.2.fill"
        case .category(.vehicles): "car.fill"
        }
    }

    var color: Color {
        switch self {
        case .duplicates: Color(hex: 0x3A57D5)
        case .similar: Color(hex: 0x6A4FB3)
        case .largeVideos: Color(hex: 0xC2185B)
        case .screenshots: Color(hex: 0x00796B)
        case .recordings: Color(hex: 0xE53935)
        case .blurry: Color(hex: 0x3D8BEB)
        case .dark: Color(hex: 0x37474F)
        case .category: Color(hex: 0xB26A00)
        }
    }

    /// Whether the answer depends on the photos having been looked at.
    var needsAnalysis: Bool {
        switch self {
        case .largeVideos, .screenshots, .recordings: false
        default: true
        }
    }

    /// What the overview counts, at the default settings.
    func items(in snapshot: SmartSnapshot) -> [SmartItem] {
        switch self {
        case .duplicates: snapshot.duplicates.flatMap { $0.removable() }
        case .similar: snapshot.similar.flatMap(\.allButBest)
        case .largeVideos: snapshot.largeVideos
        case .screenshots: SmartSnapshot.older(snapshot.screenshots, than: .days30)
        case .recordings: SmartSnapshot.older(snapshot.recordings, than: .days30)
        case .blurry: snapshot.blurry()
        case .dark: snapshot.dark()
        case .category(let category): snapshot.categories[category]?.map(\.item) ?? []
        }
    }
}
