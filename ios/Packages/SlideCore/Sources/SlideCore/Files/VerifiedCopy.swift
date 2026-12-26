import CryptoKit
import Foundation

/// Writes one file to another place and proves it arrived: after writing, the file is read back from the drive and
/// compared with what was sent. Until then it has a temporary name, so a pulled cable never leaves a half file that
/// looks finished.
public final class VerifiedCopy {
    public enum Failure: Error, Equatable { case notIdentical, wrongSize }

    private let folder: URL
    private let name: String
    private let partial: URL
    private let handle: FileHandle
    private var digest = SHA256()
    private var count: Int64 = 0
    private var isFinished = false

    public init(folder: URL, name: String) throws {
        self.folder = folder
        self.name = Self.safe(name)
        partial = folder.appending(path: ".\(UUID().uuidString).partial")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try Data().write(to: partial)
        handle = try FileHandle(forWritingTo: partial)
    }

    deinit { discard() }

    public func write(_ data: Data) throws {
        try handle.write(contentsOf: data)
        digest.update(data: data)
        count += Int64(data.count)
    }

    /// Returns where the file is. An identical file that is there already is used instead of making a second one.
    public func finish(expecting bytes: Int64? = nil, date: Date? = nil) throws -> URL {
        if let bytes, bytes != count { throw Failure.wrongSize }
        try handle.synchronize()
        try handle.close()
        let sent = digest.finalize()
        guard try Self.hash(partial) == sent else { throw Failure.notIdentical }
        if let date { try? FileManager.default.setAttributes([.creationDate: date, .modificationDate: date], ofItemAtPath: partial.path(percentEncoded: false)) }
        for n in 1... {
            let target = folder.appending(path: Self.numbered(name, n))
            if FileManager.default.fileExists(atPath: target.path(percentEncoded: false)) {
                if Self.size(target) == count, (try? Self.hash(target)) == sent {
                    discard()
                    return target
                }
                continue
            }
            try FileManager.default.moveItem(at: partial, to: target)
            isFinished = true
            return target
        }
        throw Failure.notIdentical
    }

    public func discard() {
        guard !isFinished else { return }
        isFinished = true
        try? handle.close()
        try? FileManager.default.removeItem(at: partial)
    }

    /// Straight from the drive, not from what the system still remembers of the write.
    static func hash(_ url: URL) throws -> SHA256Digest {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        _ = fcntl(handle.fileDescriptor, F_NOCACHE, 1)
        var digest = SHA256()
        while let part = try handle.read(upToCount: 1 << 20), !part.isEmpty { digest.update(data: part) }
        return digest.finalize()
    }

    static func size(_ url: URL) -> Int64 {
        ((try? FileManager.default.attributesOfItem(atPath: url.path(percentEncoded: false)))?[.size] as? NSNumber)?.int64Value ?? -1
    }

    static func numbered(_ name: String, _ n: Int) -> String {
        guard n > 1 else { return name }
        let parts = name as NSString, base = parts.deletingPathExtension
        return parts.pathExtension.isEmpty ? "\(base) (\(n))" : "\(base) (\(n)).\(parts.pathExtension)"
    }

    /// Drives formatted for Windows refuse some characters.
    static func safe(_ name: String) -> String {
        let clean = String(name.map { "/\\:*?\"<>|".contains($0) || $0.asciiValue.map { $0 < 32 } == true ? "_" : $0 }).trimmingCharacters(in: CharacterSet(charactersIn: ". "))
        return clean.isEmpty ? "item" : clean
    }

    /// "2024/2024-05", so a drive stays easy to look through.
    public static func subfolder(for date: Date?) -> String {
        guard let date else { return "Undated" }
        let parts = Calendar.decks.dateComponents([.year, .month], from: date)
        return String(format: "%04d/%04d-%02d", parts.year ?? 0, parts.year ?? 0, parts.month ?? 0)
    }
}
