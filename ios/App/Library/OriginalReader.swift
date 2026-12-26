import CryptoKit
import Photos
import SlideCore

/// Reads original files without ever downloading them.
nonisolated enum OriginalReader {
    /// Enough to tell almost all different files of the same size apart.
    private static let prefix = 256 * 1024

    /// Hash of the start of the main file, or of everything stored for the item.
    @concurrent static func hash(_ assetID: String, isFull: Bool) async -> SmartStore.Hash {
        guard let asset = PhotoLibrary.asset(assetID) else { return .unreadable }
        let all = PHAssetResource.assetResources(for: asset)
        let wanted = isFull ? all.sorted { $0.type.rawValue < $1.type.rawValue } : all.filter { $0.type == .photo || $0.type == .video }.prefix(1).map(\.self)
        guard !wanted.isEmpty else { return .unreadable }
        var digest = SHA256()
        for resource in wanted {
            switch await read(resource, limit: isFull ? nil : prefix) {
            case .success(let part):
                withUnsafeBytes(of: resource.type.rawValue) { digest.update(bufferPointer: $0) }
                part.withUnsafeBytes { digest.update(bufferPointer: $0) }
            case .failure(let error as PHPhotosError) where error.code == .networkAccessRequired: return .onlyInCloud
            case .failure: return .unreadable
            }
        }
        return .found(digest.finalize().map { String(format: "%02x", $0) }.joined())
    }

    /// True when the library's stored file is exactly `file`, byte for byte.
    static func isStored(_ file: URL, as assetID: String) async -> Bool {
        guard let asset = PhotoLibrary.asset(assetID), let resource = PhotoLibrary.plainOriginal(asset),
              let handle = try? FileHandle(forReadingFrom: file) else { return false }
        defer { try? handle.close() }
        var digest = SHA256()
        while let part = try? handle.read(upToCount: 1 << 20), !part.isEmpty { digest.update(data: part) }
        guard case .success(let stored) = await read(resource, limit: nil) else { return false }
        return stored == digest.finalize()
    }

    /// Whether the original is stored here. Photos has no direct answer, so reading is started and stopped at the first bytes.
    @concurrent static func place(_ assetID: String) async -> SmartStore.Place {
        guard let asset = PhotoLibrary.asset(assetID) else { return .unknown }
        guard let main = PHAssetResource.assetResources(for: asset).first(where: { $0.type == .photo || $0.type == .video }) else { return .unknown }
        switch await read(main, limit: 1) {
        case .success: return .here
        case .failure(let error as PHPhotosError) where error.code == .networkAccessRequired: return .cloud
        case .failure: return .unknown
        }
    }

    /// Sends every byte of a resource to `sink`, in order. Stops at the sink's first error.
    static func stream(_ resource: PHAssetResource, mayDownload: Bool, to sink: @escaping @Sendable (Data) throws -> Void) async throws {
        final class Problem: @unchecked Sendable {
            private let lock = NSLock()
            private var error: (any Error)?
            var first: (any Error)? { lock.withLock { error } }
            func note(_ e: any Error) { lock.withLock { error = error ?? e } }
        }
        let problem = Problem()
        let options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = mayDownload
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, any Error>) in
            PHAssetResourceManager.default().requestData(for: resource, options: options) { data in
                guard problem.first == nil else { return }
                do { try sink(data) } catch { problem.note(error) }
            } completionHandler: { error in
                if let error = problem.first ?? error { continuation.resume(throwing: error) } else { continuation.resume() }
            }
        }
    }

    private final class Reading: @unchecked Sendable {
        private let lock = NSLock()
        private var digest = SHA256()
        private var left: Int?
        private var continuation: CheckedContinuation<Result<SHA256Digest, any Error>, Never>?
        private var id: PHAssetResourceDataRequestID?
        private var isDone = false

        init(limit: Int?, _ continuation: CheckedContinuation<Result<SHA256Digest, any Error>, Never>) {
            left = limit
            self.continuation = continuation
        }

        func started(_ id: PHAssetResourceDataRequestID) {
            if lock.withLock({ self.id = id; return isDone }) { PHAssetResourceManager.default().cancelDataRequest(id) }
        }

        func received(_ data: Data) {
            let enough = lock.withLock {
                guard !isDone else { return false }
                digest.update(data: left.map { data.prefix($0) } ?? data)
                left = left.map { max(0, $0 - data.count) }
                return left == 0
            }
            if enough { finish(nil) }
        }

        func finish(_ error: (any Error)?) {
            let (waiting, running, result) = lock.withLock {
                defer { continuation = nil; isDone = true }
                return (continuation, left == 0 ? id : nil, digest.finalize())
            }
            waiting?.resume(returning: error.map { .failure($0) } ?? .success(result))
            if waiting != nil, let running { PHAssetResourceManager.default().cancelDataRequest(running) }
        }
    }

    private static func read(_ resource: PHAssetResource, limit: Int?) async -> Result<SHA256Digest, any Error> {
        await withCheckedContinuation { continuation in
            let reading = Reading(limit: limit, continuation)
            let options = PHAssetResourceRequestOptions()
            options.isNetworkAccessAllowed = false
            reading.started(PHAssetResourceManager.default().requestData(for: resource, options: options) { reading.received($0) } completionHandler: { reading.finish($0) })
        }
    }
}
