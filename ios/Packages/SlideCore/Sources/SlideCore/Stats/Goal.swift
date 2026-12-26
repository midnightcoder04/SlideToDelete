import Foundation
public import GRDB

/// A "clear N GB" goal. `baselineBytes` is the lifetime total when it was set, so earlier deletions never count.
public struct Goal: Equatable, Codable, Sendable {
    public let targetBytes: Int64
    public let setAtMillis: Int64
    public let baselineBytes: Int64
    /// The celebration plays once per goal.
    public var celebrated = false

    static let gigabyte: Int64 = 1_000_000_000
    public static let presets: [Int64] = [1, 2, 5, 10].map { $0 * gigabyte }
    /// 1 TB; anything bigger is a typo.
    public static let largest = 1000 * gigabyte

    public init(targetBytes: Int64, lifetimeBytes: Int64, at date: Date = .now) {
        self.targetBytes = min(max(1, targetBytes), Self.largest)
        setAtMillis = date.millis
        baselineBytes = max(0, lifetimeBytes)
    }

    /// Reads an amount typed in GB, with a point or a comma. Nil unless it is a positive number in range.
    public static func bytes(fromGigabytes text: String) -> Int64? {
        let text = text.trimmingCharacters(in: .whitespaces).replacing(",", with: ".")
        guard let value = Double(text), value.isFinite, value > 0 else { return nil }
        let bytes = value * Double(gigabyte)
        return bytes >= 1 && bytes <= Double(largest) ? Int64(bytes) : nil
    }
}

/// Everything deleted through the app so far, and the goal if one is set.
public struct CleanupProgress: Equatable, Sendable {
    public var lifetimeBytes: Int64 = 0
    public var lifetimeItems = 0
    public var goal: Goal?

    public init(lifetimeBytes: Int64 = 0, lifetimeItems: Int = 0, goal: Goal? = nil) {
        self.lifetimeBytes = lifetimeBytes
        self.lifetimeItems = lifetimeItems
        self.goal = goal
    }

    public var towardsGoal: Int64 { max(0, lifetimeBytes - (goal?.baselineBytes ?? 0)) }
    public var remaining: Int64 { max(0, (goal?.targetBytes ?? 0) - towardsGoal) }
    public var fraction: Double { goal.map { min(1, Double(towardsGoal) / Double($0.targetBytes)) } ?? 0 }
    public var isGoalReached: Bool { goal.map { towardsGoal >= $0.targetBytes } ?? false }
}

public struct StatsStore: Sendable {
    private let database: AppDatabase

    public init(_ database: AppDatabase) { self.database = database }

    public func recordCleanup(itemCount: Int, bytes: Int64, source: CleanupSource = .swiping, at date: Date = .now) async throws {
        try await database.writer.write { db in
            try db.execute(sql: "INSERT INTO cleanup_event (at_millis, item_count, bytes, source) VALUES (?, ?, ?, ?)", arguments: [date.millis, itemCount, bytes, source.rawValue])
        }
    }

    func reader<T: Sendable>(_ read: @escaping @Sendable (Database) throws -> T) async throws -> T { try await database.writer.read(read) }

    public func progress() -> AsyncValueObservation<CleanupProgress> {
        ValueObservation.tracking { try Self.fetch($0) }.removeDuplicates().values(in: database.writer)
    }

    public func currentProgress() async throws -> CleanupProgress { try await database.writer.read { try Self.fetch($0) } }

    /// Starts a new goal from now, or removes it when `targetBytes` is nil.
    public func setGoal(_ targetBytes: Int64?, at date: Date = .now) async throws {
        try await database.writer.write { db in
            let lifetime = try Self.fetch(db).lifetimeBytes
            try Self.save(targetBytes.map { Goal(targetBytes: $0, lifetimeBytes: lifetime, at: date) }, db)
        }
    }

    /// True the first time it is called for a goal that has been reached.
    public func claimCelebration() async throws -> Bool {
        try await database.writer.write { db in
            let progress = try Self.fetch(db)
            guard var goal = progress.goal, progress.isGoalReached, !goal.celebrated else { return false }
            goal.celebrated = true
            try Self.save(goal, db)
            return true
        }
    }

    private static func fetch(_ db: Database) throws -> CleanupProgress {
        let row = try Row.fetchOne(db, sql: "SELECT COALESCE(SUM(bytes), 0) AS bytes, COALESCE(SUM(item_count), 0) AS items FROM cleanup_event")
        let json = try String.fetchOne(db, sql: "SELECT value FROM setting WHERE name = 'goal'")
        return CleanupProgress(
            lifetimeBytes: row?["bytes"] ?? 0,
            lifetimeItems: row?["items"] ?? 0,
            goal: json.flatMap { try? JSONDecoder().decode(Goal.self, from: Data($0.utf8)) }
        )
    }

    private static func save(_ goal: Goal?, _ db: Database) throws {
        guard let goal else { return try db.execute(sql: "DELETE FROM setting WHERE name = 'goal'") }
        let json = String(decoding: try JSONEncoder().encode(goal), as: UTF8.self)
        try db.execute(sql: "INSERT OR REPLACE INTO setting (name, value) VALUES ('goal', ?)", arguments: [json])
    }
}
