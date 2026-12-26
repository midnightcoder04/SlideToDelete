import Foundation

/// Stored by name, so never rename a case.
public enum ReminderKind: String, CaseIterable, Codable, Sendable { case lowStorage, weekly, monthly }

/// What the user chose. Everything is off to begin with.
public struct ReminderSettings: Equatable, Codable, Sendable {
    public var lowStorage = false
    public var lowBytes: Int64 = 5_000_000_000
    public var weekly = false
    /// As in `Calendar`: 1 is Sunday.
    public var weekday = 1
    public var monthly = false
    /// For the weekly and the monthly one, in minutes after midnight.
    public var minute = 10 * 60

    public static let lowPresets: [Int64] = [2, 5, 10, 20].map { $0 * 1_000_000_000 }

    public init() {}

    public var isAnyOn: Bool { lowStorage || weekly || monthly }

    public func isOn(_ kind: ReminderKind) -> Bool {
        switch kind {
        case .lowStorage: lowStorage
        case .weekly: weekly
        case .monthly: monthly
        }
    }
}

public struct PlannedReminder: Equatable, Codable, Sendable {
    public let kind: ReminderKind
    public let date: Date
}

/// What keeps reminders rare.
public struct ReminderState: Equatable, Codable, Sendable {
    /// Handed to iOS. The ones in the past have been shown.
    public var planned: [PlannedReminder] = []
    public var lastShown: Date?
    /// False after a warning, until there is clearly enough space again.
    public var isLowArmed = true
    /// In a row, without opening one.
    public var dismissals: [ReminderKind: Int] = [:]
    public var pausedUntil: [ReminderKind: Date] = [:]

    public init() {}
}

/// Rules that keep reminders from nagging: at most one a day, low storage once per shortage, and four quiet weeks for
/// a kind that was dismissed twice in a row. iOS shows the weekly and monthly ones by itself, so they are planned
/// ahead. Only for a while: an app that is never opened falls silent.
public enum ReminderPlanner {
    /// A little less than a day, because a day can have 23 hours.
    static let minGap: TimeInterval = 20 * 3600
    static let dismissalsToPause = 2
    static let pause: TimeInterval = 28 * 24 * 3600
    static let weeksAhead = 8
    static let monthsAhead = 6

    /// Replaces the plan with one that starts now.
    public static func plan(_ settings: ReminderSettings, _ state: ReminderState, now: Date, calendar: Calendar) -> ReminderState {
        var next = settled(state, now: now)
        func isFree(_ date: Date, _ kind: ReminderKind, besides others: [PlannedReminder]) -> Bool {
            if let until = next.pausedUntil[kind], date < until { return false }
            if let last = next.lastShown, date.timeIntervalSince(last) < minGap { return false }
            return others.allSatisfy { abs($0.date.timeIntervalSince(date)) >= minGap }
        }
        var time = DateComponents(hour: settings.minute / 60, minute: settings.minute % 60)
        var plan: [PlannedReminder] = []
        if settings.weekly {
            time.weekday = settings.weekday
            plan = dates(time, after: max(now, next.pausedUntil[.weekly] ?? now), count: weeksAhead, calendar)
                .filter { isFree($0, .weekly, besides: []) }.map { PlannedReminder(kind: .weekly, date: $0) }
        }
        if settings.monthly {
            time.weekday = nil
            time.day = 1
            for first in dates(time, after: max(now, next.pausedUntil[.monthly] ?? now), count: monthsAhead, calendar) {
                // A day later when the weekly one falls on the same day.
                let days = [0, 1].compactMap { calendar.date(byAdding: .day, value: $0, to: first) }
                if let date = days.first(where: { isFree($0, .monthly, besides: plan) }) { plan.append(PlannedReminder(kind: .monthly, date: date)) }
            }
        }
        next.planned = plan.sorted { $0.date < $1.date }
        return next
    }

    /// Whether to warn about low storage now, and what to remember.
    public static func checkStorage(_ settings: ReminderSettings, _ state: ReminderState, free: Int64, now: Date) -> (warns: Bool, state: ReminderState) {
        var next = settled(state, now: now)
        if Double(free) >= Double(settings.lowBytes) * 1.1 { next.isLowArmed = true }
        guard settings.lowStorage, next.isLowArmed, free < settings.lowBytes, (next.pausedUntil[.lowStorage] ?? .distantPast) <= now,
              next.lastShown.map({ now.timeIntervalSince($0) >= minGap }) ?? true else { return (false, next) }
        next.isLowArmed = false
        next.lastShown = now
        return (true, next)
    }

    public static func dismissed(_ kind: ReminderKind, _ state: ReminderState, now: Date) -> ReminderState {
        var next = state
        next.dismissals[kind, default: 0] += 1
        if next.dismissals[kind, default: 0] >= dismissalsToPause {
            next.dismissals[kind] = nil
            next.pausedUntil[kind] = now.addingTimeInterval(pause)
        }
        return next
    }

    /// Opening a reminder, or turning it on again, clears what was held against it.
    public static func welcomed(_ kind: ReminderKind, _ state: ReminderState) -> ReminderState {
        var next = state
        next.dismissals[kind] = nil
        next.pausedUntil[kind] = nil
        return next
    }

    private static func settled(_ state: ReminderState, now: Date) -> ReminderState {
        var next = state
        let shown = state.planned.map(\.date).filter { $0 <= now }.max()
        // The clock may have been set back.
        next.lastShown = [state.lastShown, shown].compactMap(\.self).filter { $0 <= now }.max()
        next.planned.removeAll { $0.date <= now }
        return next
    }

    private static func dates(_ match: DateComponents, after start: Date, count: Int, _ calendar: Calendar) -> [Date] {
        var found: [Date] = [], from = start
        while found.count < count, let date = calendar.nextDate(after: from, matching: match, matchingPolicy: .nextTime) {
            found.append(date)
            from = date
        }
        return found
    }
}
