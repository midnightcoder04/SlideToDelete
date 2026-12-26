import Foundation
import Testing
@testable import SlideCore

private var berlin: Calendar {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = TimeZone(identifier: "Europe/Berlin")!
    c.firstWeekday = 2
    return c
}

private func at(_ month: Int, _ day: Int, _ hour: Int = 9, _ minute: Int = 0, year: Int = 2026) -> Date {
    berlin.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute))!
}

struct ReminderTests {
    var settings = ReminderSettings()
    let state = ReminderState()

    func plan(_ s: ReminderSettings, _ state: ReminderState = .init(), now: Date) -> ReminderState { ReminderPlanner.plan(s, state, now: now, calendar: berlin) }

    @Test func offMeansNothing() { #expect(plan(ReminderSettings(), now: at(3, 4)).planned.isEmpty) }

    @Test mutating func weeklyKeepsItsTimeAcrossClockChanges() {
        settings.weekly = true // Sundays at 10
        let dates = plan(settings, now: at(3, 15, 10)).planned.map(\.date)
        #expect(dates.count == ReminderPlanner.weeksAhead)
        #expect(dates.prefix(3) == [at(3, 22, 10), at(3, 29, 10), at(4, 5, 10)]) // the clocks change on the 29th
    }

    @Test mutating func atMostOneADay() {
        settings.weekly = true
        settings.monthly = true
        // 1 November 2026 is a Sunday.
        let planned = plan(settings, now: at(10, 28)).planned
        #expect(planned.first == PlannedReminder(kind: .weekly, date: at(11, 1, 10)))
        #expect(planned.contains(PlannedReminder(kind: .monthly, date: at(11, 2, 10))))
        #expect(zip(planned, planned.dropFirst()).allSatisfy { $1.date.timeIntervalSince($0.date) >= ReminderPlanner.minGap })
        // One that was just shown counts too.
        var shown = state
        shown.lastShown = at(11, 1, 8)
        #expect(plan(settings, shown, now: at(11, 1, 9)).planned.first == PlannedReminder(kind: .monthly, date: at(11, 2, 10)))
    }

    @Test mutating func twoDismissalsGiveFourQuietWeeks() {
        settings.weekly = true
        var s = ReminderPlanner.dismissed(.weekly, state, now: at(3, 1))
        #expect(s.pausedUntil.isEmpty)
        #expect(ReminderPlanner.welcomed(.weekly, s).dismissals.isEmpty)
        s = ReminderPlanner.dismissed(.weekly, s, now: at(3, 8, 11))
        #expect(plan(settings, s, now: at(3, 8, 11)).planned.first?.date == at(4, 12, 10))
        #expect(plan(settings, ReminderPlanner.welcomed(.weekly, s), now: at(3, 8, 11)).planned.first?.date == at(3, 15, 10))
    }

    @Test mutating func lowStorageWarnsOncePerShortage() {
        settings.lowStorage = true
        let gb: Int64 = 1_000_000_000
        func check(_ s: ReminderState, _ free: Int64, _ now: Date) -> (warns: Bool, state: ReminderState) { ReminderPlanner.checkStorage(settings, s, free: free, now: now) }
        #expect(!check(state, 6 * gb, at(3, 1)).warns)
        let first = check(state, 4 * gb, at(3, 1))
        #expect(first.warns)
        #expect(!check(first.state, 3 * gb, at(3, 5)).warns)
        let nearly = check(first.state, 5_200_000_000, at(3, 6)).state
        #expect(!check(nearly, 4 * gb, at(3, 7)).warns)
        let recovered = check(nearly, 6 * gb, at(3, 8)).state
        #expect(check(recovered, 4 * gb, at(3, 9)).warns)
        // Not on the day another reminder came.
        var busy = state
        busy.planned = [PlannedReminder(kind: .weekly, date: at(3, 1, 8))]
        #expect(!check(busy, 4 * gb, at(3, 1, 12)).warns)
        #expect(check(busy, 4 * gb, at(3, 2, 12)).warns)
    }

    @Test func aClockSetBackDoesNotSilenceEverything() {
        var s = state, on = ReminderSettings()
        on.weekly = true
        s.lastShown = at(3, 1, year: 2030)
        #expect(plan(on, s, now: at(3, 4)).planned.count == ReminderPlanner.weeksAhead)
    }

    @Test func survivesSaving() throws {
        var s = state
        s.pausedUntil[.monthly] = at(3, 1)
        s.dismissals[.lowStorage] = 1
        #expect(try JSONDecoder().decode(ReminderState.self, from: JSONEncoder().encode(s)) == s)
    }
}

struct CleanupStatsTests {
    let database: AppDatabase
    let library: LibraryStore
    let stats: StatsStore

    init() throws {
        database = try AppDatabase.inMemory()
        library = LibraryStore(database)
        stats = StatsStore(database)
    }

    @Test func weeksAreCalendarWeeks() {
        // Sunday 29 March has 23 hours; Monday starts a new week.
        let events: [(at: Date, bytes: Int64)] = [(at(3, 29, 23), 5), (at(3, 30, 0), 7), (at(4, 3), 1), (at(1, 1), 100), (at(4, 20), 50)]
        let weeks = CleanupStats.weeks(events, now: at(4, 5), calendar: berlin, count: 3)
        #expect(weeks == [WeekTotal(start: at(3, 16, 0), bytes: 0), WeekTotal(start: at(3, 23, 0), bytes: 5), WeekTotal(start: at(3, 30, 0), bytes: 8)])
    }

    @Test func splitsBySourceAndTakesCopiesOff() async throws {
        try await library.upsert((1...4).map { AssetRecord(assetID: "a\($0)", type: .image, createdMillis: 0, addedMillis: 0, modifiedMillis: 1, width: 10, height: 10) })
        try await database.writer.write { db in
            try db.execute(sql: "UPDATE media_item SET size_bytes = 100")
            for (id, key) in [(1, "month:2024-05"), (2, "cleanup"), (3, "shrink")] { try db.execute(sql: "INSERT INTO staged_deletion VALUES (?, 1, ?)", arguments: [id, key]) }
            try db.execute(sql: """
                INSERT INTO shrink_job (media_id, asset_id, kind, video_preset, photo_preset, may_download, lists_original, is_automatic, original_bytes, state, copy_bytes, updated_at_millis)
                VALUES (3, 'a3', 'photo', '', '', 0, 1, 0, 100, 'done', 40, 1)
                """)
        }
        let items = try await SwipeStore(database).staged()
        let origins = try await stats.origins(of: items.map(\.id))
        // The library may have dropped them before the cleanup is noted.
        try await library.remove(assetIDs: items.map(\.assetID))
        try await stats.recordCleanup(of: items, origins: origins, at: at(3, 1))
        let details = try await stats.details(now: at(3, 2), calendar: berlin)
        #expect(details.sources.map(\.source) == [.cleanup, .swiping, .shrinking])
        #expect(details.sources.map(\.bytes) == [100, 100, 60])
        #expect(details.since == at(3, 1) && details.weeks.count == 12)
        #expect(try await stats.currentProgress().lifetimeBytes == 260)
    }

    @Test func widgetKnowsTheComingDays() async throws {
        func record(_ id: String, _ date: Date, _ change: (inout AssetRecord) -> Void = { _ in }) -> AssetRecord {
            var r = AssetRecord(assetID: id, type: .image, createdMillis: date.millis, addedMillis: 0, modifiedMillis: 1, width: 10, height: 10)
            change(&r)
            return r
        }
        try await library.upsert([
            record("shot", at(5, 4, year: 2020)) { $0.isScreenshot = true }, record("photo", at(5, 4, year: 2023)),
            record("next", at(5, 5, year: 2022)), record("this year", at(5, 4)),
        ])
        let days = try await SwipeStore(database).onThisDay(from: at(5, 4, 22), days: 3, calendar: berlin)
        #expect(days.map(\.undecided) == [2, 1, 0])
        #expect(days.map(\.coverAssetID) == ["photo", "next", nil])
        #expect(days[1].day == at(5, 5, 0))
    }
}
