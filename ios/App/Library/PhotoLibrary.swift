import Photos
import SlideCore

/// Every change this app makes to the photo library goes through here. Nothing is deleted anywhere else.
nonisolated enum PhotoLibrary {
    enum DeleteOutcome: Equatable {
        case deleted([String])
        case cancelled
    }

    static var access: PHAuthorizationStatus { PHPhotoLibrary.authorizationStatus(for: .readWrite) }

    @concurrent static func requestAccess() async -> PHAuthorizationStatus {
        await PHPhotoLibrary.requestAuthorization(for: .readWrite)
    }

    static func asset(_ id: String) -> PHAsset? {
        PHAsset.fetchAssets(withLocalIdentifiers: [id], options: nil).firstObject
    }

    /// Asks iOS to move the assets to Recently Deleted. iOS shows its own confirmation, once for the whole batch.
    /// The outcome is judged by looking again afterwards, not by the reply alone.
    @concurrent static func delete(_ ids: [String]) async throws -> DeleteOutcome {
        do {
            try await PHPhotoLibrary.shared().performChanges {
                PHAssetChangeRequest.deleteAssets(PHAsset.fetchAssets(withLocalIdentifiers: ids, options: nil))
            }
        } catch let error as PHPhotosError where error.code == .userCancelled {
            return .cancelled
        }
        let left = await existing(ids)
        return .deleted(ids.filter { !left.contains($0) })
    }

    @concurrent static func existing(_ ids: [String]) async -> Set<String> {
        var found = Set<String>()
        PHAsset.fetchAssets(withLocalIdentifiers: ids, options: nil).enumerateObjects { asset, _, _ in found.insert(asset.localIdentifier) }
        return found
    }

    @concurrent static func setFavorite(_ on: Bool, assetID: String) async throws {
        try await PHPhotoLibrary.shared().performChanges {
            guard let asset = asset(assetID) else { return }
            PHAssetChangeRequest(for: asset).isFavorite = on
        }
    }

    @concurrent static func setMembership(_ inAlbum: Bool, assetID: String, albumID: String) async throws {
        try await PHPhotoLibrary.shared().performChanges {
            guard let album = PHAssetCollection.fetchAssetCollections(withLocalIdentifiers: [albumID], options: nil).firstObject,
                  let request = PHAssetCollectionChangeRequest(for: album) else { return }
            let assets = PHAsset.fetchAssets(withLocalIdentifiers: [assetID], options: nil)
            if inAlbum { request.addAssets(assets) } else { request.removeAssets(assets) }
        }
    }

    /// Creates an album and returns its identifier.
    @concurrent static func createAlbum(named title: String) async throws -> String {
        try await withCheckedThrowingContinuation { continuation in
            nonisolated(unsafe) var id = ""
            PHPhotoLibrary.shared().performChanges {
                id = PHAssetCollectionChangeRequest.creationRequestForAssetCollection(withTitle: title).placeholderForCreatedAssetCollection.localIdentifier
            } completionHandler: { success, error in
                if success { continuation.resume(returning: id) } else { continuation.resume(throwing: error ?? CocoaError(.fileWriteUnknown)) }
            }
        }
    }

    static func userAlbums() -> [AlbumRecord] {
        var albums: [AlbumRecord] = []
        PHAssetCollection.fetchAssetCollections(with: .album, subtype: .albumRegular, options: nil).enumerateObjects { album, _, _ in
            var ids: [String] = []
            PHAsset.fetchAssets(in: album, options: nil).enumerateObjects { asset, _, _ in ids.append(asset.localIdentifier) }
            albums.append(AlbumRecord(collectionID: album.localIdentifier, title: album.localizedTitle ?? "", assetIDs: ids))
        }
        return albums
    }

    /// Writes the files people would expect to share (the edited version if there is one) to a temporary folder.
    /// Downloads them from iCloud if needed: only call this for something the user asked for.
    @concurrent static func exportForSharing(_ ids: [String]) async throws -> [URL] {
        let folder = URL.temporaryDirectory.appending(path: "share", directoryHint: .isDirectory)
        try? FileManager.default.removeItem(at: folder)
        var urls: [URL] = []
        for (i, id) in ids.enumerated() {
            try Task.checkCancellation()
            // A folder each, because two photos can have the same name.
            urls.append(try await export(id, to: folder.appending(path: "\(i)", directoryHint: .isDirectory)))
        }
        return urls
    }

    private static func export(_ id: String, to folder: URL) async throws -> URL {
        guard let asset = asset(id) else { throw CocoaError(.fileNoSuchFile) }
        let resources = PHAssetResource.assetResources(for: asset)
        let wanted: [PHAssetResourceType] = asset.mediaType == .video ? [.fullSizeVideo, .video] : [.fullSizePhoto, .photo]
        guard let resource = wanted.lazy.compactMap({ type in resources.first { $0.type == type } }).first ?? resources.first else {
            throw CocoaError(.fileNoSuchFile)
        }
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let url = folder.appending(path: resource.filename ?? "item")
        let options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = true
        try await PHAssetResourceManager.default().writeData(for: resource, toFile: url, options: options)
        return url
    }

    /// The untouched main file, or nil when the item was edited: a single copy could not keep both versions.
    static func plainOriginal(_ asset: PHAsset) -> PHAssetResource? {
        let resources = PHAssetResource.assetResources(for: asset)
        let edits: Set<PHAssetResourceType> = [.adjustmentData, .fullSizePhoto, .fullSizeVideo, .fullSizePairedVideo]
        guard !resources.contains(where: { edits.contains($0.type) }) else { return nil }
        return resources.first { $0.type == (asset.mediaType == .video ? .video : .photo) }
    }

    static func write(_ resource: PHAssetResource, to url: URL, mayDownload: Bool) async throws {
        let options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = mayDownload
        try await PHAssetResourceManager.default().writeData(for: resource, toFile: url, options: options)
    }

    /// Adds `file` as a new item with the original's date, place, favourite mark and albums. Returns its identifier.
    static func addCopy(of asset: PHAsset, file: URL, name: String) async throws -> String {
        let albums = PHAssetCollection.fetchAssetCollectionsContaining(asset, with: .album, options: nil)
        return try await withCheckedThrowingContinuation { continuation in
            nonisolated(unsafe) var id = ""
            PHPhotoLibrary.shared().performChanges {
                let request = PHAssetCreationRequest.forAsset()
                let options = PHAssetResourceCreationOptions()
                options.originalFilename = name
                request.addResource(with: asset.mediaType == .video ? .video : .photo, fileURL: file, options: options)
                request.creationDate = asset.creationDate
                request.location = asset.location
                request.isFavorite = asset.isFavorite
                guard let placeholder = request.placeholderForCreatedAsset else { return }
                id = placeholder.localIdentifier
                albums.enumerateObjects { album, _, _ in
                    if album.canPerform(.addContent) { PHAssetCollectionChangeRequest(for: album)?.addAssets([placeholder] as NSArray) }
                }
            } completionHandler: { success, error in
                if success, !id.isEmpty { continuation.resume(returning: id) } else { continuation.resume(throwing: error ?? CocoaError(.fileWriteUnknown)) }
            }
        }
    }

    /// Size of everything stored for the asset (photo, Live Photo clip, edits). Nil unless every part reports one.
    static func details(_ asset: PHAsset) -> LibraryStore.Details {
        let resources = PHAssetResource.assetResources(for: asset)
        let sizes = resources.map(\.dataSize)
        let total = sizes.isEmpty || sizes.contains(nil) ? nil : sizes.compactMap(\.self).reduce(0) { $0 + Int64($1) }
        let main = resources.first { $0.type == .photo || $0.type == .video } ?? resources.first
        return .init(assetID: asset.localIdentifier, sizeBytes: total, fileName: main?.filename)
    }
}

extension AssetRecord {
    nonisolated init(_ asset: PHAsset) {
        let created = asset.creationDate ?? asset.addedDate ?? asset.modificationDate ?? .distantPast
        self.init(
            assetID: asset.localIdentifier,
            type: asset.mediaType == .video ? .video : .image,
            createdMillis: created.millis,
            addedMillis: (asset.addedDate ?? created).millis,
            modifiedMillis: (asset.modificationDate ?? created).millis,
            width: asset.pixelWidth,
            height: asset.pixelHeight,
            durationMillis: asset.mediaType == .video ? Int64(asset.duration * 1000) : nil
        )
        isScreenshot = asset.mediaSubtypes.contains(.photoScreenshot)
        isScreenRecording = asset.mediaSubtypes.contains(.videoScreenRecording)
        isLivePhoto = asset.mediaSubtypes.contains(.photoLive)
        isAnimated = asset.playbackStyle == .imageAnimated
        isFavorite = asset.isFavorite
        burstID = asset.burstIdentifier
    }
}
