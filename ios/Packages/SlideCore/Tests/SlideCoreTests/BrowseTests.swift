import Foundation
import Testing
@testable import SlideCore

struct BrowseTests {
    let library: LibraryStore
    let swipes: SwipeStore
    let browse: BrowseStore
    let now = Date(timeIntervalSince1970: 1_790_000_000)

    init() throws {
        let database = try AppDatabase.inMemory()
        library = LibraryStore(database)
        swipes = SwipeStore(database)
        browse = BrowseStore(database)
    }

    func add(_ items: [(inout AssetRecord) -> Void], sizes: [Int64?] = [], names: [String?] = []) async throws {
        try await library.upsert(items.enumerated().map { i, change in
            var r = AssetRecord(assetID: "a\(i + 1)", type: .image, createdMillis: now.millis - Int64(i) * 1000, addedMillis: 0, modifiedMillis: 1, width: 3000, height: 4000)
            change(&r)
            return r
        })
        try await library.setDetails(items.indices.map { i in
            .init(assetID: "a\(i + 1)", sizeBytes: sizes.indices.contains(i) ? sizes[i] : 1000, fileName: names.indices.contains(i) ? names[i] : nil)
        })
    }

    func ids(_ order: DeckOrder = .newest, _ change: (inout BrowseFilter) -> Void = { _ in }) async throws -> [Int64] {
        var filter = BrowseFilter()
        change(&filter)
        return try await browse.currentRows(BrowseQuery(filter: filter, order: order), now: now).map(\.id)
    }

    @Test func kindsAreExclusiveExceptLivePhotos() async throws {
        try await add([
            { _ in }, { $0.isScreenshot = true }, { $0.isLivePhoto = true }, { $0.isAnimated = true },
            { $0.type = .video; $0.durationMillis = 5000 }, { $0.type = .video; $0.isScreenRecording = true; $0.durationMillis = 70_000 },
        ])
        #expect(try await ids { $0.kinds = [.photo] } == [1, 3])
        #expect(try await ids { $0.kinds = [.live] } == [3])
        #expect(try await ids { $0.kinds = [.video] } == [5])
        #expect(try await ids { $0.kinds = [.screenshot, .screenRecording, .animated] } == [2, 4, 6])
        #expect(try await ids { $0.maxDuration = 10_000 } == [5])
        #expect(try await ids { $0.minDuration = 60_000 } == [6])
        #expect(try await ids(.longest).prefix(2) == [6, 5])
    }

    @Test func unknownSizesMatchNoSizeRuleAndComeLast() async throws {
        try await add([{ _ in }, { _ in }, { _ in }], sizes: [20_000_000, nil, 5], names: ["b.jpg", "a%c_1.HEIC", nil])
        #expect(try await ids { $0.minSize = 10_000_000 } == [1])
        #expect(try await ids { $0.maxSize = 10_000_000 } == [3])
        #expect(try await ids(.largest) == [1, 3, 2])
        #expect(try await ids(.smallest) == [3, 1, 2])
        #expect(try await ids(.name) == [2, 1, 3])
        #expect(try await ids { $0.name = " heic " } == [2])
        #expect(try await ids { $0.name = "%" } == [2])
        #expect(try await ids { $0.name = "_1" } == [2])
        #expect(try await ids { $0.name = "\\" } == [])
    }

    @Test func datesIncludeBothDays() async throws {
        let calendar = Calendar.decks
        func day(_ y: Int, _ m: Int, _ d: Int, _ h: Int = 0) -> Date { calendar.date(from: DateComponents(year: y, month: m, day: d, hour: h))! }
        let dates = [day(2024, 5, 1), day(2024, 5, 3, 23), day(2024, 5, 4), day(2023, 12, 31, 23), now.addingTimeInterval(-86_400 * 3)]
        try await add(dates.map { date in { $0.createdMillis = date.millis } })
        #expect(try await ids(.oldest) { $0.date = .days(from: .init(day(2024, 5, 1)), to: .init(day(2024, 5, 3))) } == [1, 2])
        #expect(try await ids { $0.date = .days(from: nil, to: .init(day(2023, 12, 31))) } == [4])
        #expect(try await ids(.oldest) { $0.date = .year(2024) } == [1, 2, 3])
        #expect(try await ids { $0.date = .preset(.last7Days) } == [5])
        #expect(try await ids(.oldest) { $0.date = .preset(.olderThan1Year) } == [4, 1, 2, 3])
        #expect(try await browse.years() == [2026, 2024, 2023])
    }

    @Test func resolutionAndAlbums() async throws {
        try await add([
            { $0.width = 6000; $0.height = 4000 }, { $0.width = 500; $0.height = 500 },
            { $0.type = .video; $0.width = 2160; $0.height = 3840 }, { $0.type = .video; $0.width = 1920; $0.height = 1080 },
        ])
        #expect(try await ids { $0.resolution = .largePhoto } == [1])
        #expect(try await ids { $0.resolution = .smallImage } == [2])
        #expect(try await ids { $0.resolution = .video4K } == [3])
        try await library.replaceAlbums([.init(collectionID: "x", title: "X", assetIDs: ["a1", "a2"]), .init(collectionID: "y", title: "Y", assetIDs: ["a2", "a3"])])
        #expect(try await ids { $0.albumIDs = [1] } == [1, 2])
        #expect(try await ids { $0.albumIDs = [1, 2] } == [1, 2, 3])
    }

    @Test func bulkChangesCanBeTakenBackExactly() async throws {
        try await add((0..<5).map { i in { $0.isFavorite = i == 4 } })
        _ = try await browse.keep([1])
        _ = try await browse.stage([2])
        let change = try await browse.stage([1, 2, 3, 5, 99])
        #expect(change.changed == [1, 3])
        #expect(change.protectedCount == 1)
        #expect(Set(try await swipes.staged().map(\.id)) == [1, 2, 3])
        #expect(try await ids { $0.hidesStaged = true } == [4, 5])
        try await browse.undo(change)
        #expect(try await swipes.staged().map(\.id) == [2])
        #expect(try await ids { $0.hidesKept = true } == [2, 3, 4, 5])
        #expect(try await browse.reset([1, 2]).changed == [1, 2])
        #expect(try await swipes.staged().isEmpty)
    }

    @Test func protectingAnAlbumEmptiesItFromTheListAndTheDecks() async throws {
        try await add([{ _ in }, { _ in }])
        try await library.replaceAlbums([.init(collectionID: "x", title: "X", assetIDs: ["a1"])])
        _ = try await browse.stage([1, 2])
        #expect(try await browse.setProtected(true, album: 1) == 1)
        #expect(try await swipes.staged().map(\.id) == [2])
        #expect(try await browse.stage([1]).protectedCount == 1)
        #expect(try await swipes.record(.delete, item: 1, deck: .all).decision == .keep)
        #expect(try await browse.currentRows(BrowseQuery()).first { $0.id == 1 }?.isProtected == true)
        try await browse.setProtected(false, album: 1)
        #expect(try await browse.stage([1]).changed == [1])
    }

    @Test func savedFiltersAreDecks() async throws {
        try await add([{ $0.isScreenshot = true }, { _ in }, { $0.isScreenshot = true }])
        var filter = BrowseFilter()
        filter.kinds = [.screenshot]
        let saved = try await browse.save(BrowseQuery(filter: filter, order: .oldest), name: " Old shots ")
        #expect(DeckID(key: saved.id.key) == saved.id)
        var shelf = try await swipes.shelf()
        #expect(shelf.saved.map(\.name) == ["Old shots"])
        #expect(shelf.saved.map(\.undecidedCount) == [2])
        let deck = try await swipes.definition(of: saved.id)
        #expect(try await swipes.queue(deck, seed: 0, limit: 9).map(\.id) == [3, 1])
        _ = try await swipes.record(.keep, item: 3, deck: saved.id)
        try await browse.rename(saved.id, to: "Shots")
        shelf = try await swipes.shelf()
        #expect(shelf.unfinished?.name == "Shots")
        try await browse.delete(saved.id)
        #expect(try await swipes.shelf().saved.isEmpty)
        #expect(try await swipes.queue(swipes.definition(of: saved.id), seed: 0, limit: 9).isEmpty)
        #expect(try await ids { $0.hidesKept = true } == [1, 2])
    }

    @Test func equalQueriesShareADeck() async throws {
        var a = BrowseFilter(), b = BrowseFilter()
        a.kinds = [.photo, .video, .animated]
        b.kinds = [.animated, .video, .photo]
        b.hidesKept = true
        b.name = " "
        let first = try await browse.deck(for: BrowseQuery(filter: a))
        #expect(try await browse.deck(for: BrowseQuery(filter: b)) == first)
        #expect(try await browse.deck(for: BrowseQuery(filter: a, order: .largest)) != first)
        #expect(BrowseQuery(json: try BrowseQuery(filter: a).json)?.filter == a)
    }

    @Test func aLargeLibraryOpensQuickly() async throws {
        try await library.upsert((0..<50_000).map { AssetRecord(assetID: "a\($0)", type: .image, createdMillis: Int64($0) * 1_000_000, addedMillis: 0, modifiedMillis: 1, width: 1, height: 1) })
        let time = try await ContinuousClock().measure { _ = try await browse.currentRows(BrowseQuery()) }
        print("browse 50,000: \(time)")
        #expect(time < .seconds(2))
    }
}
