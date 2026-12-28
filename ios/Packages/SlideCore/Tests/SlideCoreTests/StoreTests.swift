import Foundation
import Testing
@testable import SlideCore

struct StoreTests {
    let database: AppDatabase
    let library: LibraryStore
    let swipes: SwipeStore
    let all = DeckID.all.definition()

    init() throws {
        database = try AppDatabase.inMemory()
        library = LibraryStore(database)
        swipes = SwipeStore(database)
    }

    /// Items "a0", "a1", ... one second apart; ids are 1, 2, ...
    func fill(_ count: Int, change: (Int, inout AssetRecord) -> Void = { _, _ in }) async throws {
        try await library.upsert((0..<count).map { i in
            var r = AssetRecord(assetID: "a\(i)", type: .image, createdMillis: Int64(i) * 1000, addedMillis: 0, modifiedMillis: 1, width: 10, height: 10)
            change(i, &r)
            return r
        })
    }

    func queue(_ deck: DeckDefinition? = nil) async throws -> [String] {
        try await swipes.queue(deck ?? all, seed: 5, limit: 1000).map(\.assetID)
    }

    func stagedIDs() async throws -> Set<String> { Set(try await swipes.staged().map(\.assetID)) }

    @Test func decisionsLeaveTheQueueAndUndoBringsThemBackInReverse() async throws {
        try await fill(60)
        let items = try await swipes.queue(all, seed: 0, limit: 100)
        let kinds: [SwipeDecision] = [.delete, .keep, .later, .favorite, .shrink]
        for (i, item) in items.enumerated() { _ = try await swipes.record(kinds[i % 5], item: item.id, deck: .all) }
        #expect(try await queue().isEmpty)
        #expect(try await swipes.staged().count == 12)
        var undone: [Int64] = []
        while let u = try await swipes.undo(.all) { undone.append(u.item.id) }
        #expect(undone == items.map(\.id).reversed())
        #expect(try await queue().count == 60)
        #expect(try await swipes.staged().isEmpty)
        #expect(try await swipes.queue(all, seed: 0, limit: 100).allSatisfy { !$0.isFavorite })
    }

    @Test func undoIsPerDeckAndLaterOnlyHidesInItsOwnDeck() async throws {
        try await fill(3)
        _ = try await swipes.record(.later, item: 1, deck: .all)
        _ = try await swipes.record(.delete, item: 2, deck: .random)
        #expect(try await queue() == ["a2"])
        #expect(try await queue(DeckID.random.definition()).sorted() == ["a0", "a2"])
        #expect(try await swipes.undo(.all)?.item.id == 1)
        #expect(try await swipes.undo(.all) == nil)
        #expect(try await stagedIDs() == ["a1"])
    }

    @Test func undoSkipsItemsThatLeftTheLibrary() async throws {
        try await fill(3)
        for id in [1, 2, 3] as [Int64] { _ = try await swipes.record(.delete, item: id, deck: .all) }
        try await library.remove(assetIDs: ["a1", "a2"])
        #expect(try await swipes.undo(.all)?.item.assetID == "a0")
        #expect(try await swipes.staged().isEmpty)
    }

    @Test func leavingTheChosenAlbumsRemembersKeepsButNotTheDeleteList() async throws {
        try await fill(4)
        _ = try await swipes.record(.keep, item: 1, deck: .all)
        _ = try await swipes.record(.delete, item: 2, deck: .all)
        _ = try await swipes.record(.keep, item: 3, deck: .all)
        // a0 and a1 are in other albums now, a2 was deleted in Photos.
        #expect(try await library.removeAll(except: ["a3"], outside: ["a0", "a1"]) == 3)
        #expect(try await queue() == ["a3"])
        #expect(try await swipes.staged().isEmpty)
        try await fill(4)
        #expect(try await queue().sorted() == ["a1", "a2", "a3"])
        #expect(try await swipes.staged().isEmpty)
    }

    @Test func undoNeverTakesAwayAnEarlierFavourite() async throws {
        try await library.setProtectFavorites(false)
        try await fill(2) { i, r in r.isFavorite = i == 0 }
        #expect(try await swipes.record(.favorite, item: 1, deck: .all).changedLibrary == false)
        #expect(try await swipes.undo(.all)?.changedLibrary == false)
        #expect(try await swipes.record(.favorite, item: 2, deck: .all).changedLibrary)
        let undone = try #require(try await swipes.undo(.all))
        #expect(undone.changedLibrary)
        #expect(try await swipes.queue(all, seed: 0, limit: 9).map(\.isFavorite) == [false, true])
    }

    @Test func albumSwipeAddsOnceAndUndoRemovesOnlyWhatItAdded() async throws {
        try await fill(2)
        try await library.replaceAlbums([AlbumRecord(collectionID: "c", title: "Trip", assetIDs: ["a0"])])
        let deck = DeckID.album(1).definition()
        #expect(try await swipes.record(.album, item: 1, deck: .all, collectionID: "c").changedLibrary == false)
        #expect(try await swipes.record(.album, item: 2, deck: .all, collectionID: "c").changedLibrary)
        #expect(try await swipes.stats(deck).itemCount == 2)
        _ = try await swipes.undo(.all)
        _ = try await swipes.undo(.all)
        #expect(try await queue(deck) == ["a0"])
    }

    @Test func shrinkAlreadyQueuedIsAPlainKeepAndStartedShrinkSaysSo() async throws {
        try await fill(1)
        #expect(try await swipes.record(.shrink, item: 1, deck: .all).decision == .shrink)
        #expect(try await swipes.record(.shrink, item: 1, deck: .random).decision == .keep)
        #expect(try await swipes.undo(.random)?.decision == .keep)
        try await database.writer.write { try $0.execute(sql: "UPDATE shrink_request SET started = 1") }
        #expect(try await swipes.undo(.all)?.effectKept == true)
    }

    @Test func protectedItemsNeverReachTheDeleteList() async throws {
        try await fill(3) { i, r in r.isFavorite = i == 0 }
        try await library.replaceAlbums([AlbumRecord(collectionID: "c", title: "Safe", assetIDs: ["a1"])])
        try await database.writer.write { try $0.execute(sql: "INSERT INTO protected_album VALUES (1)") }
        #expect(try await queue() == ["a2"])
        for id in [1, 2] as [Int64] { #expect(try await swipes.record(.delete, item: id, deck: .all).decision == .keep) }
        #expect(try await swipes.staged().isEmpty)
        // Becoming a favourite later (in Photos) takes an item off the list.
        _ = try await swipes.record(.delete, item: 3, deck: .all)
        #expect(try await swipes.staged().count == 1)
        try await fill(3) { i, r in r.isFavorite = i != 1 }
        #expect(try await swipes.staged().isEmpty)
    }

    @Test func reindexingKeepsDecisionsAndRereadsChangedSizes() async throws {
        try await fill(2)
        _ = try await swipes.record(.delete, item: 1, deck: .all)
        try await library.setDetails(["a0", "a1"].map { .init(assetID: $0, sizeBytes: 100, fileName: $0) })
        try await fill(2) { i, r in r.modifiedMillis = i == 1 ? 2 : 1 }
        #expect(try await library.needingDetails(limit: 9) == ["a1"])
        #expect(try await stagedIDs() == ["a0"])
        #expect(try await library.removeAll(except: ["a1"]) == 1)
        #expect(try await swipes.staged().isEmpty)
    }

    @Test func unknownSizesSortLastAndAreCounted() async throws {
        try await fill(3)
        try await library.setDetails([.init(assetID: "a0", sizeBytes: 5, fileName: nil), .init(assetID: "a1", sizeBytes: 9, fileName: nil), .init(assetID: "a2", sizeBytes: nil, fileName: nil)])
        #expect(try await queue(DeckID.largest.definition()) == ["a1", "a0", "a2"])
        #expect(try await library.needingDetails(limit: 9).isEmpty)
        for id in [1, 3] as [Int64] { _ = try await swipes.record(.delete, item: id, deck: .all) }
        var totals = swipes.stagedTotals().makeAsyncIterator()
        let total = try #require(try await totals.next())
        #expect(total.count == 2 && total.bytes == 5 && total.unknownSizeCount == 1)
        try await library.retryUnknownSizes()
        #expect(try await library.needingDetails(limit: 9) == ["a2"])
    }

    @Test func recapCountsLastDecisionAndSurvivesUndo() async throws {
        try await fill(4)
        try await library.setDetails((0..<4).map { .init(assetID: "a\($0)", sizeBytes: 10, fileName: nil) })
        _ = try await swipes.record(.delete, item: 1, deck: .all)
        _ = try await swipes.record(.delete, item: 2, deck: .all)
        _ = try await swipes.record(.keep, item: 3, deck: .all)
        _ = try await swipes.record(.later, item: 4, deck: .all)
        var recap = try await swipes.recap(.all)
        #expect(recap.kept == 1 && recap.listed == 2 && recap.listedBytes == 20)
        try await swipes.keepInstead([1])
        recap = try await swipes.recap(.all)
        #expect(recap.listed == 1 && recap.listedBytes == 10)
        try await swipes.restartSession(for: .all)
        #expect(try await queue() == ["a3"])
        #expect(try await swipes.historyCount(.all) == 0)
    }

    @Test func undoAfterKeepingInReviewBringsTheCardBack() async throws {
        try await fill(1)
        _ = try await swipes.record(.delete, item: 1, deck: .all)
        try await swipes.keepInstead([1])
        #expect(try await swipes.undo(.all)?.item.id == 1)
        #expect(try await queue() == ["a0"])
    }

    @Test func randomOrderIsStableCompleteAndDiffersPerSeed() async throws {
        try await fill(200)
        let deck = DeckID.random.definition()
        let first = try await swipes.queue(deck, seed: 1, limit: 500).map(\.id)
        #expect(try await swipes.queue(deck, seed: 1, limit: 500).map(\.id) == first)
        #expect(Set(first).count == 200)
        #expect(try await swipes.queue(deck, seed: 2, limit: 500).map(\.id) != first)
    }

    @Test func monthDeckUsesItsOwnBounds() async throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Kolkata")!
        let start = calendar.date(from: DateComponents(year: 2024, month: 2, day: 1))!.millis
        let end = calendar.date(from: DateComponents(year: 2024, month: 3, day: 1))!.millis
        try await fill(4) { i, r in r.createdMillis = [start - 1, start, end - 1, end][i] }
        #expect(try await queue(DeckID.month(year: 2024, month: 2).definition(calendar: calendar)) == ["a1", "a2"])
    }

    @Test func largeLibraryStaysFast() async throws {
        try await fill(50_000)
        let clock = ContinuousClock()
        let queueTime = try await clock.measure { _ = try await swipes.queue(all, seed: 1, limit: 30) }
        let statsTime = try await clock.measure { _ = try await swipes.stats(all) }
        print("50,000 items: queue \(queueTime), stats \(statsTime)")
        #expect(queueTime < .milliseconds(250) && statsTime < .milliseconds(1000))
    }
}
