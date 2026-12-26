import Photos
import SlideCore

/// Copies originals to a folder outside Photos, usually on a USB drive. Every file is read back from the drive
/// before it counts. Nothing is removed from the library here.
@Observable
final class DriveCopier {
    struct Item: Sendable { let id: Int64, assetID: String, bytes: Int64 }
    enum End: Equatable { case finished, stopped, driveGone, full }

    private(set) var isRunning = false
    private(set) var done = 0
    private(set) var total = 0
    private(set) var fraction = 0.0
    private(set) var copied: [Int64] = []
    private(set) var failedCount = 0
    private(set) var end: End?

    @ObservationIgnored private var task: Task<Void, Never>?
    @ObservationIgnored private var background: BackgroundWork?

    func start(_ items: [Item], to folder: URL) {
        guard !isRunning, !items.isEmpty else { return }
        (isRunning, done, total, fraction, copied, failedCount, end) = (true, 0, items.count, 0, [], 0, nil)
        background = BackgroundWork(String(localized: "Copying to your drive")) { [weak self] in self?.stop() }
        task = Task {
            let isOpen = folder.startAccessingSecurityScopedResource()
            let result = await run(items, to: folder)
            if isOpen { folder.stopAccessingSecurityScopedResource() }
            end = result
            isRunning = false
            background?.end()
            background = nil
        }
    }

    func stop() { task?.cancel() }

    func clear() { if !isRunning { (end, copied, failedCount) = (nil, [], 0) } }

    private func run(_ items: [Item], to folder: URL) async -> End {
        let all = max(1, items.reduce(0) { $0 + $1.bytes })
        var bytes: Int64 = 0
        for item in items {
            if Task.isCancelled { return .stopped }
            do {
                try await Self.copy(item.assetID, to: folder)
                copied.append(item.id)
            } catch is CancellationError { return .stopped } catch {
                if (error as? CocoaError)?.code == .fileWriteOutOfSpace || (error as? POSIXError)?.code == .ENOSPC { return .full }
                guard (try? folder.checkResourceIsReachable()) == true else { return .driveGone }
                print("Not copied: \(error)")
                failedCount += 1
            }
            done += 1
            bytes += item.bytes
            fraction = Double(bytes) / Double(all)
            background?.update(fraction, String(localized: "\(done) of \(total)"))
        }
        return .finished
    }

    /// The photo or video, the clip of a Live Photo, and the edited version next to the original.
    @concurrent private static func copy(_ assetID: String, to folder: URL) async throws {
        guard let asset = PhotoLibrary.asset(assetID) else { throw CocoaError(.fileNoSuchFile) }
        let resources = PHAssetResource.assetResources(for: asset)
        let main = resources.first { $0.type == .photo || $0.type == .video }
        let base = ((main?.filename ?? "item") as NSString).deletingPathExtension
        let target = folder.appending(path: VerifiedCopy.subfolder(for: asset.creationDate), directoryHint: .isDirectory)
        for resource in resources {
            try Task.checkCancellation()
            let name = resource.filename ?? base
            let wanted: String? = switch resource.type {
            case .photo, .video, .pairedVideo, .alternatePhoto: name
            case .fullSizePhoto, .fullSizeVideo, .fullSizePairedVideo: "\(base) edited.\((name as NSString).pathExtension)"
            default: nil
            }
            guard let wanted else { continue }
            nonisolated(unsafe) let copy = try VerifiedCopy(folder: target, name: wanted)
            do {
                try await OriginalReader.stream(resource, mayDownload: true) { try copy.write($0) }
                _ = try copy.finish(date: asset.creationDate)
            } catch {
                copy.discard()
                throw error
            }
        }
        guard main != nil else { throw CocoaError(.fileNoSuchFile) }
    }
}
