import Foundation
import Testing
@testable import SlideCore

/// Rounds, "On this day", albums, months, arranging and goals.
struct DeckTests {
    let database: AppDatabase
    let library: LibraryStore
    let swipes: SwipeStore
    let stats: StatsStore
    let calendar = Calendar.decks

    init() throws {
        database = try AppDatabase.inMemory()
        library = LibraryStore(database)
        swipes = SwipeStore(database)
        stats = StatsStore(database)
    }

    func day(_ year: Int, _ month: Int, _ day: Int, _ hour: Int = 12, _ minute: Int = 0, _ calendar: Calendar = .decks) -> Date {
        calendar.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute))!
    }

    func add(_ dates: [Date], change: (Int, inout AssetRecord) -> Void = { _, _ in }) async throws {
        try await library.upsert(dates.enumerated().map { i, date in
            var r = AssetRecord(assetID: "a\(i + 1)", type: .image, createdMillis: date.millis, addedMillis: 0, modifiedMillis: 1, width: 10, height: 10)
            change(i + 1, &r)
            return r
        })
    }

    func onThisDay(_ today: Date, _ calendar: Calendar = .decks) async throws -> [Int64] {
        try await swipes.queue(DeckID.onThisDay.definition(calendar: calendar, today: today), seed: 0, limit: 100).map(\.id)
    }

    // MARK: Keys

    @Test func newKeysAreStable() {
        #expect(DeckID.round.key == "round")
        #expect(DeckID.later.key == "later" && DeckID.laterSetKey == "later")
        #expect(DeckID.onThisDay.key == "on_this_day")
        #expect(DeckID(key: "round") == .round)
        #expect(DeckID(key: "on_this_day") == .onThisDay)
    }

    // MARK: The "Decide later" pile

    private func pile() async throws -> [Int64] { try await swipes.queue(DeckID.later.definition(), seed: 0, limit: 100).map(\.id).sorted() }

    @Test func skippedItemsLandOnThePileAndStayInOtherDecks() async throws {
        try await add((1...4).map { day(2024, 1, $0) })
        #expect(try await swipes.shelf().builtIns.contains { $0.id == .later } == false)
        for id in [1, 2] as [Int64] { _ = try await swipes.record(.later, item: id, deck: .all) }
        _ = try await swipes.record(.later, item: 2, deck: .largest)
        #expect(try await pile() == [1, 2])
        #expect(try await swipes.shelf().builtIns.first { $0.id == .later }?.undecidedCount == 2)
        #expect(try await swipes.queue(DeckID.all.definition(), seed: 0, limit: 100).map(\.id).sorted() == [3, 4])
        #expect(try await swipes.queue(DeckID.largest.definition(), seed: 0, limit: 100).map(\.id).sorted() == [1, 3, 4])
        // On it until every deck undid it.
        _ = try await swipes.undo(.all)
        #expect(try await pile() == [1, 2])
        _ = try await swipes.undo(.largest)
        #expect(try await pile() == [1])
        // "Bring back skipped" in the first deck does not empty the pile.
        try await swipes.restartSession(for: .all)
        #expect(try await pile() == [1])
    }

    @Test func openingThePileOffersAllThatIsUndecided() async throws {
        try await add((1...3).map { day(2024, 1, $0) })
        for id in [1, 2, 3] as [Int64] { _ = try await swipes.record(.later, item: id, deck: .all) }
        _ = try await swipes.session(for: .later)
        _ = try await swipes.record(.later, item: 1, deck: .later)
        _ = try await swipes.record(.keep, item: 2, deck: .later)
        #expect(try await pile() == [3])
        _ = try await swipes.session(for: .later)
        #expect(try await pile() == [1, 3])
        #expect(try await swipes.stats(DeckID.later.definition()).itemCount == 2)
        // Undo still brings the kept one back to the pile.
        #expect(try await swipes.undo(.later)?.item.id == 2)
        #expect(try await pile() == [1, 2, 3])
        // The pile is not a way out of it: undoing a second skip leaves the item there.
        try await swipes.restartSession(for: .all)
        _ = try await swipes.record(.later, item: 1, deck: .later)
        _ = try await swipes.undo(.later)
        #expect(try await pile() == [1, 2, 3])
    }

    // MARK: Rounds

    @Test func aRoundTakesOnlyUndecidedItemsAndNeverMoreThanAsked() async throws {
        try await add((1...30).map { day(2024, 1, $0) }) { id, r in r.isFavorite = id == 3 }
        _ = try await swipes.record(.keep, item: 1, deck: .all)
        _ = try await swipes.record(.delete, item: 2, deck: .all)
        #expect(try await swipes.startRound(size: 10) == 10)
        let first = try await swipes.queue(DeckID.round.definition(), seed: 1, limit: 100).map(\.id)
        #expect(Set(first).count == 10 && Set(first).isDisjoint(with: [1, 2, 3]))
        #expect(try await swipes.startRound(size: 100) == 27)
        #expect(try await swipes.queue(DeckID.round.definition(), seed: 1, limit: 100).count == 27)
    }

    @Test func aNewRoundStartsItsSessionOverButKeepsDecisions() async throws {
        try await add((1...12).map { day(2024, 1, $0) })
        _ = try await swipes.startRound(size: 5)
        let items = try await swipes.queue(DeckID.round.definition(), seed: 1, limit: 100)
        for item in items { _ = try await swipes.record(.delete, item: item.id, deck: .round) }
        #expect(try await swipes.recap(.round).listed == 5)
        #expect(try await swipes.startRound(size: 5) == 5)
        #expect(try await swipes.historyCount(.round) == 0)
        #expect(try await swipes.staged().count == 5)
        #expect(Set(try await swipes.queue(DeckID.round.definition(), seed: 1, limit: 100).map(\.id)).isDisjoint(with: items.map(\.id)))
    }

    @Test func aRoundWithNothingLeftIsZero() async throws {
        try await add([day(2024, 1, 1)])
        _ = try await swipes.record(.keep, item: 1, deck: .all)
        #expect(try await swipes.startRound(size: 10) == 0)
    }

    // MARK: On this day

    @Test func earlierYearsOnlyOldestFirst() async throws {
        try await add([
            day(2025, 12, 26, 10), day(2019, 12, 26, 23, 59), day(2026, 12, 26, 8), day(2024, 12, 25, 23, 59), day(2024, 12, 27, 0), day(2024, 12, 26, 0),
        ])
        #expect(try await onThisDay(day(2026, 12, 26)) == [2, 6, 1])
    }

    @Test func theDayIsTheLocalOne() async throws {
        var utc = Calendar(identifier: .gregorian), berlin = utc
        utc.timeZone = TimeZone(identifier: "UTC")!
        berlin.timeZone = TimeZone(identifier: "Europe/Berlin")!
        try await add([day(2024, 7, 1, 23, 30, utc)]) // 2 July in Berlin
        #expect(try await onThisDay(day(2026, 7, 2, 12, 0, berlin), berlin) == [1])
        #expect(try await onThisDay(day(2026, 7, 1, 12, 0, berlin), berlin) == [])
        #expect(try await onThisDay(day(2026, 7, 1, 12, 0, utc), utc) == [1])
    }

    @Test func leapDayJoinsTheDayBeforeInOtherYears() async throws {
        try await add([day(2024, 2, 29), day(2023, 2, 28), day(2023, 3, 1, 0)])
        #expect(try await onThisDay(day(2026, 2, 28)) == [2, 1])
        #expect(try await onThisDay(day(2026, 3, 1)) == [3])
        #expect(try await onThisDay(day(2028, 2, 28)) == [2])
        #expect(try await onThisDay(day(2028, 2, 29)) == [1])
    }

    @Test func onlyOnThisDayStartsOverTheNextDay() async throws {
        try await add([day(2024, 12, 26), day(2024, 12, 27)])
        for deck in [DeckID.onThisDay, .all] {
            let evening = try await swipes.session(for: deck, now: day(2026, 12, 26, 23, 59))
            _ = try await swipes.record(.later, item: 1, deck: deck)
            #expect(try await swipes.session(for: deck, now: day(2026, 12, 26, 23, 59)) == evening)
            _ = try await swipes.session(for: deck, now: day(2026, 12, 27, 0, 1))
            #expect(try await swipes.historyCount(deck) == (deck == .onThisDay ? 0 : 1))
        }
    }

    // MARK: Shelf

    @Test func monthsMatchTheirDecksAtTheEdges() async throws {
        try await add([day(2024, 4, 30, 23, 59), day(2024, 5, 1, 0), day(2024, 5, 31, 23, 59), day(2024, 6, 1, 0), .distantPast])
        let months = try await swipes.shelf().months
        #expect(months.map(\.id) == [.month(year: 2024, month: 6), .month(year: 2024, month: 5), .month(year: 2024, month: 4)])
        #expect(months.map(\.itemCount) == [1, 2, 1])
        #expect(months[1].coverAssetID == "a3")
        for month in months { #expect(try await swipes.stats(month.id.definition()).itemCount == month.itemCount) }
    }

    @Test func newPhotosReopenAFinishedMonth() async throws {
        try await add([day(2024, 5, 1), day(2024, 5, 2)])
        _ = try await swipes.record(.keep, item: 1, deck: .all)
        _ = try await swipes.record(.delete, item: 2, deck: .all)
        #expect(try await swipes.shelf().months.map(\.isFinished) == [true])
        try await add([day(2024, 5, 1), day(2024, 5, 2), day(2024, 5, 3)])
        #expect(try await swipes.shelf().months.map(\.undecidedCount) == [1])
    }

    @Test func albumsLargestFirstWithoutEmptyOnes() async throws {
        try await add([day(2024, 1, 1), day(2024, 1, 2), day(2024, 1, 3)])
        try await library.setDetails([10, 200, 5].enumerated().map { .init(assetID: "a\($0 + 1)", sizeBytes: $1, fileName: nil) })
        try await library.replaceAlbums([
            .init(collectionID: "x", title: "Small", assetIDs: ["a1", "a3"]),
            .init(collectionID: "y", title: "Big", assetIDs: ["a2"]),
            .init(collectionID: "z", title: "Empty", assetIDs: []),
        ])
        let shelf = try await swipes.shelf()
        #expect(shelf.albums.map(\.name) == ["Big", "Small"])
        #expect(shelf.albums.map(\.totalBytes) == [200, 15])
        #expect(shelf.albums[1].coverAssetID == "a3")
        #expect(shelf.builtIns.map(\.id) == DeckID.builtIns)
        #expect(shelf.builtIns.first?.totalBytes == 215)
    }

    @Test func continuesTheLastDeckWhileSomethingIsLeft() async throws {
        try await add([day(2024, 5, 1), day(2024, 5, 2), day(2024, 6, 1)])
        #expect(try await swipes.shelf().unfinished == nil)
        let may = DeckID.month(year: 2024, month: 5)
        _ = try await swipes.record(.keep, item: 1, deck: may)
        #expect(try await swipes.shelf().unfinished?.id == may)
        _ = try await swipes.record(.keep, item: 2, deck: may)
        #expect(try await swipes.shelf().unfinished == nil)
        _ = try await swipes.startRound(size: 10)
        _ = try await swipes.record(.later, item: 3, deck: .round)
        #expect(try await swipes.shelf().unfinished?.id == .round)
    }

    // MARK: Arranging

    private var shelf: DeckShelf {
        func album(_ id: Int64, _ name: String, _ bytes: Int64, _ left: Int, _ newest: Int64) -> DeckEntry {
            DeckEntry(id: .album(id), name: name, itemCount: 10, undecidedCount: left, totalBytes: bytes, newestMillis: newest)
        }
        func month(_ year: Int, _ month: Int, _ bytes: Int64, _ left: Int) -> DeckEntry {
            DeckEntry(id: .month(year: year, month: month), itemCount: 10, undecidedCount: left, totalBytes: bytes, newestMillis: Int64(year * 100 + month))
        }
        var shelf = DeckShelf()
        shelf.builtIns = [DeckEntry(id: .all, itemCount: 40, undecidedCount: 9)]
        shelf.albums = [album(1, "Camera", 500, 0, 5), album(2, "Café trip", 300, 7, 9), album(3, "beach", 100, 2, 7)]
        shelf.months = [month(2024, 5, 10, 3), month(2024, 2, 40, 0), month(2023, 12, 20, 6)]
        return shelf
    }

    private func arrange(_ query: String = "", _ sort: DeckSort = .standard, hide: Bool = false) -> ArrangedDecks {
        DeckArranger.arrange(shelf, query: query, sort: sort, hideFinished: hide) { deck in
            guard case .month(let year, let month) = deck.id else { return deck.name ?? "All photos and videos" }
            return "\(["January", "February", "March", "April", "May"].indices.contains(month - 1) ? ["January", "February", "March", "April", "May"][month - 1] : "December") \(year)"
        }
    }

    @Test func standardKeepsTheOrderAndGroupsMonthsByYear() {
        let out = arrange()
        #expect(out.albums == shelf.albums)
        #expect(out.months.map(\.year) == [2024, 2023])
        #expect(out.months.map(\.done) == [1, 0] && out.months.map(\.total) == [2, 1])
        #expect(out.monthsDone == 1 && out.monthsTotal == 3)
    }

    @Test func sorts() {
        func albums(_ sort: DeckSort) -> [String] { arrange("", sort).albums.map(\.id.key) }
        func months(_ sort: DeckSort) -> [String] { arrange("", sort).months.flatMap(\.months).map(\.id.key) }
        #expect(albums(.date) == ["album:2", "album:3", "album:1"])
        #expect(albums(.name) == ["album:3", "album:2", "album:1"])
        #expect(albums(.size) == ["album:1", "album:2", "album:3"])
        #expect(albums(.left) == ["album:2", "album:3", "album:1"])
        #expect(months(.date) == ["month:2024-05", "month:2024-02", "month:2023-12"])
        #expect(months(.size) == ["month:2024-02", "month:2023-12", "month:2024-05"])
        #expect(months(.left) == ["month:2023-12", "month:2024-05", "month:2024-02"])
        #expect(arrange("", .size).months.map(\.year) == [nil])
    }

    @Test func searchIgnoresCaseAccentsAndWordOrder() {
        #expect(arrange("CAFE").albums.map(\.name) == ["Café trip"])
        #expect(arrange("2024 may").months.flatMap(\.months).map(\.id) == [.month(year: 2024, month: 5)])
        #expect(arrange("2024 may").builtIns.isEmpty)
        #expect(arrange("nothing like it").isEmpty)
    }

    @Test func hidingFinishedDecksKeepsTheCounts() {
        let out = arrange(hide: true)
        #expect(out.albums.map(\.id.key) == ["album:2", "album:3"])
        #expect(out.months.map(\.months.count) == [1, 1])
        #expect(out.months[0].done == 1 && out.months[0].total == 2)
        #expect(out.monthsDone == 1 && out.monthsTotal == 3)
    }

    @Test func surpriseIsAnyUnfinishedMonthOrAlbum() {
        var generator = SystemRandomNumberGenerator()
        let picked = Set((0..<400).compactMap { _ in DeckArranger.surprise(shelf, using: &generator)?.id })
        #expect(picked == [.album(2), .album(3), .month(year: 2024, month: 5), .month(year: 2023, month: 12)])
        var empty = DeckShelf()
        empty.builtIns = shelf.builtIns
        #expect(DeckArranger.surprise(empty, using: &generator) == nil)
    }

    // MARK: Goals

    @Test func aGoalCountsOnlyWhatIsDeletedLater() async throws {
        let gb = Goal.gigabyte
        try await stats.recordCleanup(itemCount: 3, bytes: 7 * gb)
        try await stats.setGoal(5 * gb)
        #expect(try await stats.currentProgress().towardsGoal == 0)
        try await stats.recordCleanup(itemCount: 1, bytes: 2 * gb)
        let later = try await stats.currentProgress()
        #expect(later.towardsGoal == 2 * gb && later.fraction == 0.4 && later.remaining == 3 * gb && later.lifetimeItems == 4)
        #expect(try await stats.claimCelebration() == false)
        try await stats.recordCleanup(itemCount: 1, bytes: 9 * gb)
        let done = try await stats.currentProgress()
        #expect(done.isGoalReached && done.fraction == 1 && done.remaining == 0)
        #expect(try await stats.claimCelebration())
        #expect(try await stats.claimCelebration() == false)
        try await stats.setGoal(gb)
        #expect(try await stats.currentProgress().towardsGoal == 0)
        try await stats.setGoal(nil)
        #expect(try await stats.currentProgress().goal == nil)
    }

    @Test func readsCustomGigabytes() {
        #expect(Goal.bytes(fromGigabytes: "3") == 3_000_000_000)
        #expect(Goal.bytes(fromGigabytes: " 2,5 ") == 2_500_000_000)
        for bad in ["0", "-1", "abc", "5000", "NaN", "inf", ""] { #expect(Goal.bytes(fromGigabytes: bad) == nil) }
    }

    /// Open screens hear about a new goal and about album changes, not only about swipes.
    @Test(.timeLimit(.minutes(1))) func screensHearAboutGoalsAndAlbums() async throws {
        try await add([day(2024, 1, 1)])
        var goals = stats.progress().makeAsyncIterator()
        #expect(try await goals.next()?.goal == nil)
        try await stats.setGoal(Goal.gigabyte)
        #expect(try await goals.next()?.goal?.targetBytes == Goal.gigabyte)
        var shelves = swipes.shelves().makeAsyncIterator()
        #expect(try await shelves.next()?.albums.isEmpty == true)
        try await library.replaceAlbums([.init(collectionID: "x", title: "Trip", assetIDs: ["a1"])])
        var albums: [DeckEntry] = []
        while albums.isEmpty, let next = try await shelves.next() { albums = next.albums }
        #expect(albums.map(\.name) == ["Trip"])
    }

    /// With 50,000 items in 100 months and 20 albums the overview must stay quick: it runs after every decision.
    @Test func theShelfIsQuickForALargeLibrary() async throws {
        try await add((0..<50_000).map { day(2016, 1, 1).addingTimeInterval(Double($0) * 5300) })
        try await library.replaceAlbums((0..<20).map { a in .init(collectionID: "c\(a)", title: "\(a)", assetIDs: (0..<500).map { "a\(a * 500 + $0 + 1)" }) })
        let clock = ContinuousClock()
        let time = try await clock.measure { _ = try await swipes.shelf() }
        print("shelf of 50,000: \(time)")
        #expect(time < .seconds(1.5))
    }
}
