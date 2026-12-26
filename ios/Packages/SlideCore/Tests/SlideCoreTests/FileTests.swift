import Foundation
import Testing
@testable import SlideCore

struct FileTests {
    let folder: URL

    init() throws {
        folder = URL.temporaryDirectory.appending(path: "files-" + UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    }

    private func put(_ name: String, _ text: String, age: TimeInterval = 0) throws {
        let url = folder.appending(path: name)
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try Data(text.utf8).write(to: url)
        try FileManager.default.setAttributes([.modificationDate: Date.now.addingTimeInterval(-age)], ofItemAtPath: url.path)
    }

    private var names: [String] { ((try? FileManager.default.subpathsOfDirectory(atPath: folder.path)) ?? []).sorted() }

    private func send(_ name: String, _ text: String, expecting: Int64? = nil) throws -> String {
        let copy = try VerifiedCopy(folder: folder, name: name)
        for part in text { try copy.write(Data(String(part).utf8)) }
        return try copy.finish(expecting: expecting).lastPathComponent
    }

    @Test func namesNeverOverwrite() throws {
        #expect(try send("a.jpg", "one") == "a.jpg")
        #expect(try send("a.jpg", "one") == "a.jpg")
        #expect(try send("a.jpg", "two") == "a (2).jpg")
        #expect(try send("a.jpg", "two") == "a (2).jpg")
        #expect(names == ["a (2).jpg", "a.jpg"])
        #expect(try String(contentsOf: folder.appending(path: "a.jpg"), encoding: .utf8) == "one")
        #expect(try send("x:y?.mov", "z") == "x_y_.mov")
    }

    @Test func anUnfinishedCopyLeavesNothing() throws {
        #expect(throws: VerifiedCopy.Failure.wrongSize) { try send("a.jpg", "one", expecting: 9) }
        do {
            let copy = try VerifiedCopy(folder: folder, name: "b.jpg")
            try copy.write(Data("half".utf8))
        }
        #expect(names.isEmpty)
    }

    @Test func damageOnTheDriveIsNoticed() throws {
        let copy = try VerifiedCopy(folder: folder, name: "a.jpg")
        try copy.write(Data("good".utf8))
        let partial = try #require(names.first)
        let handle = try FileHandle(forUpdating: folder.appending(path: partial))
        try handle.write(contentsOf: Data("bad!".utf8))
        try handle.close()
        #expect(throws: VerifiedCopy.Failure.notIdentical) { try copy.finish() }
        copy.discard()
        #expect(names.isEmpty)
    }

    @Test func scanFindsRealCopiesOnly() async throws {
        try put("old/report.pdf", "same content", age: 1000)
        try put("report copy.pdf", "same content", age: 10)
        try put("other.pdf", "SAME CONTENT")
        try put("empty1", "")
        try put("empty2", "")
        try put(".hidden", "same content")
        let report = try await FolderReport.scan(folder)
        #expect(report.fileCount == 5 && report.copies.count == 1)
        let group = try #require(report.copies.first)
        #expect(group.files.map(\.name) == ["report.pdf", "report copy.pdf"] && group.wasted == 12)
        #expect(FolderReport.isSafeToDelete(group.files[1], keeping: group.files[0]))
        #expect(!FolderReport.isSafeToDelete(group.files[0], keeping: group.files[0]))
        try put("old/report.pdf", "SAME content")
        #expect(!FolderReport.isSafeToDelete(group.files[1], keeping: group.files[0]))
        var after = report
        after.remove([group.files[1].url])
        #expect(after.copies.isEmpty)
    }

    @Test func foldersByMonth() {
        #expect(VerifiedCopy.subfolder(for: Date(timeIntervalSince1970: 1_715_000_000)) == "2024/2024-05")
        #expect(VerifiedCopy.subfolder(for: nil) == "Undated")
    }
}
