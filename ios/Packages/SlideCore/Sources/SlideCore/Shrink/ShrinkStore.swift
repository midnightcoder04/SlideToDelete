import Foundation
public import GRDB

public struct ShrinkJob: Identifiable, Equatable, Sendable, FetchableRecord {
    public enum State: String, Sendable { case queued, running, done, skipped, failed, cancelled }

    public let id: Int64
    public let mediaID: Int64
    public let assetID: String
    public let kind: ShrinkKind
    public let videoPreset: VideoPreset
    public let photoPreset: PhotoPreset
    public let startSeconds: Double?
    public let endSeconds: Double?
    public let mayDownload: Bool
    public let listsOriginal: Bool
    public let isAutomatic: Bool
    public let originalBytes: Int64
    public let state: State
    public let skipReason: SkipReason?
    public let failReason: FailReason?
    public let copyAssetID: String?
    public let copyBytes: Int64?
    /// The original is still in the library.
    public let hasOriginal: Bool

    public init(row: Row) {
        id = row["id"]
        mediaID = row["media_id"]
        assetID = row["asset_id"]
        kind = ShrinkKind(rawValue: row["kind"]) ?? .photo
        videoPreset = VideoPreset(rawValue: row["video_preset"]) ?? .balanced
        photoPreset = PhotoPreset(rawValue: row["photo_preset"]) ?? .identical
        startSeconds = row["start_seconds"]
        endSeconds = row["end_seconds"]
        mayDownload = row["may_download"]
        listsOriginal = row["lists_original"]
        isAutomatic = row["is_automatic"]
        originalBytes = row["original_bytes"]
        state = State(rawValue: row["state"]) ?? .failed
        let reason: String? = row["reason"]
        skipReason = reason.flatMap(SkipReason.init)
        failReason = reason.flatMap(FailReason.init)
        copyAssetID = row["copy_asset_id"]
        copyBytes = row["copy_bytes"]
        hasOriginal = row["has_original"]
    }

    public var savedBytes: Int64 { state == .done ? max(0, originalBytes - (copyBytes ?? originalBytes)) : 0 }
}

/// How a batch is made.
public struct ShrinkSettings: Equatable, Sendable {
    public var video = VideoPreset.balanced
    public var photo = PhotoPreset.identical
    /// Fetch originals from iCloud. Never for automatic runs.
    public var mayDownload = true
    /// Put each original on the delete list once its copy has been checked.
    public var listsOriginals = true

    public init() {}
}

public struct ShrinkQueue: Equatable, Sendable {
    public var running: ShrinkJob?
    public var queuedCount = 0
    /// Finished, skipped and failed ones, newest first.
    public var recent: [ShrinkJob] = []
    /// From copies whose original is gone.
    public var savedBytes: Int64 = 0
    /// From copies whose original is still here.
    public var waitingBytes: Int64 = 0

    public init() {}

    public var isBusy: Bool { running != nil || queuedCount > 0 }
}

public struct ShrinkCandidate: Identifiable, Hashable, Sendable {
    public let item: SmartItem
    public let estimate: Int64
    public var id: Int64 { item.id }
    public var saving: Int64 { max(0, (item.sizeBytes ?? 0) - estimate) }
}

/// The queue of copies to make. A job's original can only reach the delete list in `finish`, in the same step that
/// records its checked copy.
public struct ShrinkStore: Sendable {
    static let maxAttempts = 2
    private let database: AppDatabase

    public init(_ database: AppDatabase) { self.database = database }

    private static let jobs = "SELECT j.*, EXISTS (SELECT 1 FROM media_item m WHERE m.id = j.media_id) AS has_original FROM shrink_job j"

    // MARK: Adding

    /// Returns how many were added. Items already waiting, on the delete list or without a known size are left out.
    @discardableResult
    public func add(_ ids: [Int64], kind: ShrinkKind, settings: ShrinkSettings, range: ClosedRange<Double>? = nil, isAutomatic: Bool = false, at date: Date = .now) async throws -> Int {
        try await database.writer.write { db in try ids.reduce(0) { try $0 + (Self.add($1, kind, settings, range, isAutomatic, date, db) ? 1 : 0) } }
    }

    private static func add(_ id: Int64, _ kind: ShrinkKind, _ settings: ShrinkSettings, _ range: ClosedRange<Double>?, _ isAutomatic: Bool, _ date: Date, _ db: Database) throws -> Bool {
        try db.execute(sql: """
            INSERT INTO shrink_job (media_id, asset_id, kind, video_preset, photo_preset, start_seconds, end_seconds, may_download, lists_original, is_automatic, original_bytes, state, updated_at_millis)
            SELECT m.id, m.asset_id, ?, ?, ?, ?, ?, ?, ?, ?, m.size_bytes, 'queued', ? FROM media_item m
            WHERE m.id = ? AND m.size_bytes > 0
              AND NOT EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id)
              AND NOT EXISTS (SELECT 1 FROM shrink_job j WHERE j.media_id = m.id AND j.state IN ('queued', 'running'))
            """, arguments: [kind.rawValue, settings.video.rawValue, settings.photo.rawValue, range?.lowerBound, range?.upperBound, settings.mayDownload && !isAutomatic, settings.listsOriginals, isAutomatic, date.millis, id])
        return db.changesCount > 0
    }

    /// Turns what was swiped to "Shrink" into jobs. From here on, undo only brings the card back.
    @discardableResult
    public func takeSwiped(_ settings: ShrinkSettings, at date: Date = .now) async throws -> Int {
        try await database.writer.write { db in
            let rows = try Row.fetchAll(db, sql: """
                SELECT m.id AS id, m.media_type = 'VIDEO' AS video, m.is_live AS live FROM shrink_request r JOIN media_item m ON m.id = r.media_id
                WHERE r.started = 0 ORDER BY r.queued_at_millis, m.id
                """)
            try db.execute(sql: "UPDATE shrink_request SET started = 1 WHERE started = 0")
            return try rows.reduce(0) { count, row in
                let kind: ShrinkKind = row["video"] ? .video : row["live"] ? .still : .photo
                return try count + (Self.add(row["id"], kind, settings, nil, false, date, db) ? 1 : 0)
            }
        }
    }

    // MARK: Working

    /// Marks the next job as running. Nil when none is waiting.
    public func startNext(at date: Date = .now) async throws -> ShrinkJob? {
        try await database.writer.write { db in
            guard let id = try Int64.fetchOne(db, sql: "SELECT id FROM shrink_job WHERE state = 'queued' ORDER BY id LIMIT 1") else { return nil }
            try db.execute(sql: "UPDATE shrink_job SET state = 'running', reason = NULL, attempts = attempts + 1, updated_at_millis = ? WHERE id = ?", arguments: [date.millis, id])
            return try ShrinkJob.fetchOne(db, sql: Self.jobs + " WHERE j.id = ?", arguments: [id])
        }
    }

    /// The only way an original gets onto the delete list: together with its checked copy, which counts as kept.
    /// Protected originals stay, because the database refuses them.
    public func finish(_ job: ShrinkJob, _ outcome: ShrinkOutcome, at date: Date = .now) async throws {
        try await database.writer.write { db in
            let state: ShrinkJob.State, reason: String?
            var copy: (id: String, bytes: Int64)?
            switch outcome {
            case .done(let id, let bytes): (state, reason, copy) = (.done, nil, (id, bytes))
            case .skipped(let why): (state, reason) = (.skipped, why.rawValue)
            case .failed(let why): (state, reason) = (.failed, why.rawValue)
            }
            try db.execute(
                sql: "UPDATE shrink_job SET state = ?, reason = ?, copy_asset_id = ?, copy_bytes = ?, updated_at_millis = ? WHERE id = ? AND state = 'running'",
                arguments: [state.rawValue, reason, copy?.id, copy?.bytes, date.millis, job.id]
            )
            guard db.changesCount > 0, let copy else { return }
            try db.execute(sql: "INSERT OR IGNORE INTO keep_decision SELECT id, ?, 'shrink' FROM media_item WHERE asset_id = ?", arguments: [date.millis, copy.id])
            guard job.listsOriginal else { return }
            try db.execute(sql: "INSERT OR IGNORE INTO staged_deletion SELECT id, ?, 'shrink' FROM media_item WHERE id = ?", arguments: [date.millis, job.mediaID])
            try db.execute(sql: "DELETE FROM keep_decision WHERE media_id = ? AND EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = keep_decision.media_id)", arguments: [job.mediaID])
        }
    }

    /// The running job was stopped half way: it waits again.
    public func interrupt(_ job: ShrinkJob) async throws {
        try await database.writer.write { db in
            try db.execute(sql: "UPDATE shrink_job SET state = 'queued', attempts = attempts - 1 WHERE id = ? AND state = 'running'", arguments: [job.id])
        }
    }

    /// At launch: a job still marked as running means the app was closed or crashed. It is tried once more.
    public func recover() async throws {
        try await database.writer.write { db in
            try db.execute(sql: "UPDATE shrink_job SET state = 'failed', reason = ? WHERE state = 'running' AND attempts >= ?", arguments: [FailReason.interrupted.rawValue, Self.maxAttempts])
            try db.execute(sql: "UPDATE shrink_job SET state = 'queued' WHERE state = 'running'")
        }
    }

    public func cancelWaiting() async throws {
        try await database.writer.write { try $0.execute(sql: "UPDATE shrink_job SET state = 'cancelled' WHERE state IN ('queued', 'running')") }
    }

    /// Clears the list of finished ones. Copies are still recognised.
    public func clearRecent() async throws {
        try await database.writer.write { try $0.execute(sql: "UPDATE shrink_job SET is_hidden = 1 WHERE state NOT IN ('queued', 'running')") }
    }

    // MARK: Looking

    public func queue() -> AsyncValueObservation<ShrinkQueue> {
        ValueObservation.tracking { try Self.queue($0) }.removeDuplicates().values(in: database.writer)
    }

    public func currentQueue() async throws -> ShrinkQueue { try await database.writer.read { try Self.queue($0) } }

    private static func queue(_ db: Database) throws -> ShrinkQueue {
        var q = ShrinkQueue()
        q.running = try ShrinkJob.fetchOne(db, sql: jobs + " WHERE j.state = 'running' LIMIT 1")
        q.queuedCount = try Int.fetchOne(db, sql: "SELECT COUNT(*) FROM shrink_job WHERE state = 'queued'") ?? 0
        q.recent = try ShrinkJob.fetchAll(db, sql: jobs + " WHERE j.state IN ('done', 'skipped', 'failed') AND j.is_hidden = 0 ORDER BY j.updated_at_millis DESC, j.id DESC LIMIT 100")
        for row in try Row.fetchAll(db, sql: """
            SELECT EXISTS (SELECT 1 FROM media_item m WHERE m.id = j.media_id) AS here, SUM(MAX(0, original_bytes - copy_bytes)) AS bytes
            FROM shrink_job j WHERE state = 'done' GROUP BY here
            """) {
            if row["here"] { q.waitingBytes = row["bytes"] ?? 0 } else { q.savedBytes = row["bytes"] ?? 0 }
        }
        return q
    }

    /// Everything worth shrinking, largest saving first. Leaves out copies made here, items tried before, and
    /// anything protected or on the delete list.
    public func candidates(_ kind: ShrinkKind, settings: ShrinkSettings, before date: Date? = nil) async throws -> [ShrinkCandidate] {
        let type = switch kind {
        case .photo: "m.media_type <> 'VIDEO' AND m.is_live = 0 AND m.is_animated = 0"
        case .still: "m.is_live = 1"
        case .video, .trim: "m.media_type = 'VIDEO'"
        }
        return try await database.writer.read { db in
            let rows = try Row.fetchCursor(db, sql: """
                SELECT m.id AS id, m.asset_id AS asset, m.media_type = 'VIDEO' AS video, m.size_bytes AS bytes, m.created_millis AS created, m.duration_millis AS duration,
                       m.width AS width, m.height AS height, m.file_name AS name, m.added_millis AS added,
                       EXISTS (SELECT 1 FROM keep_decision k WHERE k.media_id = m.id) AS kept
                FROM media_item m
                WHERE \(type) AND m.size_bytes > 0 AND m.created_millis < ? AND NOT (\(DeckQueries.isProtected))
                  AND NOT EXISTS (SELECT 1 FROM staged_deletion s WHERE s.media_id = m.id)
                  AND NOT EXISTS (SELECT 1 FROM shrink_job j WHERE j.copy_asset_id = m.asset_id)
                  AND NOT EXISTS (SELECT 1 FROM shrink_job j WHERE j.media_id = m.id AND j.state <> 'cancelled' AND (j.kind = ? OR j.state IN ('queued', 'running'))
                                  AND NOT (j.state = 'skipped' AND j.reason = 'onlyInCloud'))
                """, arguments: [(date ?? .distantFuture).millis, kind.rawValue])
            var found: [ShrinkCandidate] = []
            while let r = try rows.next() {
                let bytes: Int64 = r["bytes"], width: Int = r["width"], height: Int = r["height"], duration: Int64? = r["duration"]
                let estimate: Int64? = switch kind {
                case .photo: ShrinkEstimate.photo(bytes: bytes, width: width, height: height, fileName: r["name"], preset: settings.photo)
                case .still: ShrinkEstimate.still(bytes: bytes)
                case .video: VideoPlan(VideoFacts(bytes: bytes, width: width, height: height, seconds: Double(duration ?? 0) / 1000), settings.video)?.estimate
                case .trim: Double(duration ?? 0) / 1000 > VideoShrinker.minTrimSeconds * 2 ? bytes : nil
                }
                guard let estimate else { continue }
                found.append(ShrinkCandidate(item: SmartItem(
                    id: r["id"], assetID: r["asset"], isVideo: r["video"], sizeBytes: bytes, createdMillis: r["created"], durationMillis: duration,
                    pixels: Int64(width * height), isKept: r["kept"], isProtected: false, isFiled: false, addedMillis: r["added"]
                ), estimate: estimate))
            }
            return kind == .trim
                ? found.sorted { ($0.item.sizeBytes ?? 0, $1.id) > ($1.item.sizeBytes ?? 0, $0.id) }
                : found.sorted { ($0.saving, $1.id) > ($1.saving, $0.id) }
        }
    }

    /// Originals on their way out and the copy each one relies on.
    public func copies(ofOriginals ids: [Int64]) async throws -> [Int64: [String]] {
        try await database.writer.read { db in
            var found: [Int64: [String]] = [:]
            for id in ids {
                let copies = try String.fetchAll(db, sql: """
                    SELECT j.copy_asset_id FROM shrink_job j JOIN staged_deletion s ON s.media_id = j.media_id AND s.deck_key = 'shrink'
                    WHERE j.media_id = ? AND j.state = 'done' AND j.copy_asset_id IS NOT NULL
                    """, arguments: [id])
                if !copies.isEmpty { found[id] = copies }
            }
            return found
        }
    }
}

/// What a nightly run takes on.
public enum AutoShrink {
    static let maxItems = 50
    static let maxBytes: Int64 = 3_000_000_000

    public static func pick(_ candidates: [ShrinkCandidate], free: Int64) -> [ShrinkCandidate] {
        var picked: [ShrinkCandidate] = [], bytes: Int64 = 0
        for c in candidates.sorted(by: { ($0.saving, $1.id) > ($1.saving, $0.id) }) where picked.count < maxItems {
            let size = c.item.sizeBytes ?? 0
            guard bytes + size <= maxBytes, ShrinkPolicy.hasRoom(free: free, for: size) else { continue }
            picked.append(c)
            bytes += size
        }
        return picked
    }
}
