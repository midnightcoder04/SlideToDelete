import Foundation

public struct FoundFile: Identifiable, Hashable, Sendable {
    public let url: URL
    public let bytes: Int64
    public let modified: Date
    public var id: URL { url }
    public var name: String { url.lastPathComponent }
}

/// Identical files and the biggest ones in a folder the user picked. Looks only; never changes anything.
public struct FolderReport: Equatable, Sendable {
    public struct Copies: Identifiable, Hashable, Sendable {
        public let id: String
        /// The oldest first: the one that stays unless the user says otherwise.
        public let files: [FoundFile]
        public var wasted: Int64 { files.dropFirst().reduce(0) { $0 + $1.bytes } }
    }

    static let largeLimit = 50
    static let largeBytes: Int64 = 20_000_000

    public var fileCount = 0
    public var totalBytes: Int64 = 0
    public var copies: [Copies] = []
    public var largest: [FoundFile] = []
    /// Files kept only in iCloud or that could not be opened. Nothing is downloaded for this.
    public var unreadCount = 0

    public init() {}

    @concurrent public static func scan(_ folder: URL, progress: @escaping @Sendable (Int) -> Void = { _ in }) async throws -> FolderReport {
        var report = FolderReport(), files: [FoundFile] = []
        for url in list(folder) {
            try Task.checkCancellation()
            guard let v = try? url.resourceValues(forKeys: keys), v.isRegularFile == true, v.isSymbolicLink != true else { continue }
            if v.isUbiquitousItem == true, v.ubiquitousItemDownloadingStatus == .notDownloaded {
                report.unreadCount += 1
                continue
            }
            files.append(FoundFile(url: url, bytes: Int64(v.fileSize ?? 0), modified: v.contentModificationDate ?? .distantPast))
            if files.count % 200 == 0 { progress(files.count) }
        }
        report.fileCount = files.count
        report.totalBytes = files.reduce(0) { $0 + $1.bytes }
        report.largest = Array(files.filter { $0.bytes >= largeBytes }.sorted { ($0.bytes, $1.url.path) > ($1.bytes, $0.url.path) }.prefix(largeLimit))
        // Only files of one size can be the same, so only those are read.
        for group in Dictionary(grouping: files.filter { $0.bytes > 0 }, by: \.bytes).values where group.count > 1 {
            var same: [String: [FoundFile]] = [:]
            for file in group {
                try Task.checkCancellation()
                guard let hash = try? VerifiedCopy.hash(file.url) else {
                    report.unreadCount += 1
                    continue
                }
                same[hash.description, default: []].append(file)
            }
            report.copies += same.filter { $0.value.count > 1 }.map { Copies(id: $0.key, files: $0.value.sorted { ($0.modified, $0.url.path) < ($1.modified, $1.url.path) }) }
        }
        report.copies.sort { ($0.wasted, $1.id) > ($1.wasted, $0.id) }
        return report
    }

    private static let keys: Set<URLResourceKey> = [.isRegularFileKey, .isSymbolicLinkKey, .fileSizeKey, .contentModificationDateKey, .isUbiquitousItemKey, .ubiquitousItemDownloadingStatusKey]

    private static func list(_ folder: URL) -> [URL] {
        guard let all = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: Array(keys), options: [.skipsHiddenFiles, .skipsPackageDescendants]) else { return [] }
        return all.compactMap { $0 as? URL }
    }

    /// Before a file goes: it must still be what was found, and with `keeping` that copy must still be there and equal.
    public static func isSafeToDelete(_ file: FoundFile, keeping: FoundFile?) -> Bool {
        guard VerifiedCopy.size(file.url) == file.bytes else { return false }
        guard let keeping else { return true }
        guard keeping.url.resolvingSymlinksInPath() != file.url.resolvingSymlinksInPath(), let a = try? VerifiedCopy.hash(file.url), let b = try? VerifiedCopy.hash(keeping.url) else { return false }
        return a == b
    }

    public mutating func remove(_ gone: Set<URL>) {
        largest.removeAll { gone.contains($0.url) }
        copies = copies.compactMap { group in
            let left = group.files.filter { !gone.contains($0.url) }
            return left.count > 1 ? Copies(id: group.id, files: left) : nil
        }
    }
}
