import Foundation
import SlideCore

/// The albums the app is limited to, as chosen from the title of Browse. Everything else never enters the index, so no
/// screen has to know about it.
nonisolated enum AlbumScope {
    /// Stands for the photos that are in no album.
    static let loose = "loose"
    private static let key = "library.albums"

    /// Nil: all photos.
    static var stored: Set<String>? {
        get { UserDefaults.standard.stringArray(forKey: key).map(Set.init) }
        set {
            if let newValue { UserDefaults.standard.set(newValue.sorted(), forKey: key) } else { UserDefaults.standard.removeObject(forKey: key) }
        }
    }

    /// Tells whether a photo belongs to the chosen albums.
    static func filter(_ chosen: Set<String>, albums: [AlbumRecord]) -> (String) -> Bool {
        let inside = Set(albums.filter { chosen.contains($0.collectionID) }.flatMap(\.assetIDs))
        guard chosen.contains(loose) else { return { inside.contains($0) } }
        let filed = Set(albums.flatMap(\.assetIDs))
        return { inside.contains($0) || !filed.contains($0) }
    }
}
