import Foundation
import Photos
import SlideCore

/// Keeps the index in step with the photo library. A full scan runs once; afterwards only PhotoKit's list of changes
/// is read. Runs off the main thread, one pass at a time.
actor LibrarySync {
    private let store: LibraryStore
    private let onChange: @Sendable () async -> Void
    private var observer: ChangeObserver?
    private var running = false
    private var again = false
    private var retriedSizes = false

    private static let tokenKey = "library.changeToken"
    /// The last full scan left out what is not in the chosen albums.
    private static let partialKey = "library.scannedPartly"
    private static let batch = 500

    init(store: LibraryStore, onChange: @escaping @Sendable () async -> Void) {
        self.store = store
        self.onChange = onChange
    }

    func start() async {
        if observer == nil {
            let observer = ChangeObserver { [weak self] in Task { await self?.sync() } }
            PHPhotoLibrary.shared().register(observer)
            self.observer = observer
        }
        await sync()
    }

    func sync() async {
        if running {
            again = true
            return
        }
        running = true
        defer { running = false }
        repeat {
            again = false
            do {
                // With limited access or chosen albums the visible set can change without a recorded change to a photo,
                // so look at everything. Once more after going back to all photos.
                let isPartial = PhotoLibrary.access == .limited || AlbumScope.stored != nil || UserDefaults.standard.bool(forKey: Self.partialKey)
                let incremental = isPartial ? false : try await applyChanges()
                if !incremental { try await fullScan() }
                await onChange()
                if !retriedSizes {
                    retriedSizes = true
                    try await store.retryUnknownSizes()
                }
                try await readDetails()
            } catch {
                // The next change or launch tries again; the index stays as it was.
                print("Library sync failed: \(error)")
            }
        } while again
    }

    private func fullScan() async throws {
        let token = PHPhotoLibrary.shared().currentChangeToken
        let options = PHFetchOptions()
        options.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: true)]
        let assets = PHAsset.fetchAssets(with: options)
        let albums = PhotoLibrary.userAlbums()
        // With limited access iOS already decides what is visible, and hides the albums.
        let chosen = PhotoLibrary.access == .limited ? nil : AlbumScope.stored
        let isInside = chosen.map { AlbumScope.filter($0, albums: albums) }
        var seen = Set<String>(minimumCapacity: assets.count)
        var outside = Set<String>()
        for start in stride(from: 0, to: assets.count, by: Self.batch) {
            let records = autoreleasepool {
                (start..<min(start + Self.batch, assets.count)).compactMap { i -> AssetRecord? in
                    let asset = assets.object(at: i)
                    guard asset.mediaType == .image || asset.mediaType == .video else { return nil }
                    if let isInside, !isInside(asset.localIdentifier) {
                        outside.insert(asset.localIdentifier)
                        return nil
                    }
                    return AssetRecord(asset)
                }
            }
            records.forEach { seen.insert($0.assetID) }
            try await store.upsert(records)
        }
        try await store.removeAll(except: seen, outside: outside)
        try await store.replaceAlbums(albums)
        UserDefaults.standard.set(chosen != nil, forKey: Self.partialKey)
        save(token)
    }

    /// False when there is no usable history (first run, or iOS has dropped it) and a full scan is needed.
    private func applyChanges() async throws -> Bool {
        guard let data = UserDefaults.standard.data(forKey: Self.tokenKey),
              let token = try? NSKeyedUnarchiver.unarchivedObject(ofClass: PHPersistentChangeToken.self, from: data),
              let changes = try? PHPhotoLibrary.shared().fetchPersistentChanges(since: token) else { return false }
        var touched = Set<String>()
        var albumsChanged = false
        var latest = token
        for change in changes {
            guard let assets = try? change.changeDetails(for: .asset) else { return false }
            touched.formUnion(assets.insertedLocalIdentifiers)
            touched.formUnion(assets.updatedLocalIdentifiers)
            touched.formUnion(assets.deletedLocalIdentifiers)
            if let albums = try? change.changeDetails(for: .assetCollection),
               !(albums.insertedLocalIdentifiers.isEmpty && albums.updatedLocalIdentifiers.isEmpty && albums.deletedLocalIdentifiers.isEmpty) {
                albumsChanged = true
            }
            latest = change.changeToken
        }
        let ids = Array(touched)
        for start in stride(from: 0, to: ids.count, by: Self.batch) {
            let slice = Array(ids[start..<min(start + Self.batch, ids.count)])
            var records: [AssetRecord] = []
            PHAsset.fetchAssets(withLocalIdentifiers: slice, options: nil).enumerateObjects { asset, _, _ in
                if !asset.isHidden, asset.mediaType == .image || asset.mediaType == .video { records.append(AssetRecord(asset)) }
            }
            try await store.upsert(records)
            // Not returned any more: deleted, or hidden by the user.
            let present = Set(records.map(\.assetID))
            try await store.remove(assetIDs: slice.filter { !present.contains($0) })
        }
        if albumsChanged || !touched.isEmpty { try await store.replaceAlbums(PhotoLibrary.userAlbums()) }
        save(latest)
        return true
    }

    private func save(_ token: PHPersistentChangeToken) {
        if let data = try? NSKeyedArchiver.archivedData(withRootObject: token, requiringSecureCoding: true) {
            UserDefaults.standard.set(data, forKey: Self.tokenKey)
        }
    }

    private func readDetails() async throws {
        while !again {
            let ids = try await store.needingDetails(limit: 100)
            if ids.isEmpty { return }
            var details: [LibraryStore.Details] = []
            autoreleasepool {
                PHAsset.fetchAssets(withLocalIdentifiers: ids, options: nil).enumerateObjects { asset, _, _ in
                    details.append(PhotoLibrary.details(asset))
                }
            }
            let found = Set(details.map(\.assetID))
            details += ids.filter { !found.contains($0) }.map { .init(assetID: $0, sizeBytes: nil, fileName: nil) }
            try await store.setDetails(details)
        }
    }

    private final class ChangeObserver: NSObject, PHPhotoLibraryChangeObserver {
        let action: @Sendable () -> Void
        init(_ action: @escaping @Sendable () -> Void) { self.action = action }
        func photoLibraryDidChange(_ change: PHChange) { action() }
    }
}
