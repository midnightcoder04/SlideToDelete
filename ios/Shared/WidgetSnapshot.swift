import Foundation

/// What the app leaves for its widgets, in a folder both can read. The library's index itself stays with the app.
nonisolated struct WidgetSnapshot: Codable, Equatable, Sendable {
    struct Day: Codable, Equatable, Sendable {
        /// Midnight at its start.
        var date: Date
        var count: Int
        /// A file in `covers`.
        var cover: String?
    }

    /// On this day, for today and the coming days.
    var days: [Day] = []
    var lifetimeItems = 0
    var lifetimeBytes: Int64 = 0
    var goalBytes: Int64?
    var goalDoneBytes: Int64 = 0

    var goalFraction: Double { goalBytes.map { min(1, Double(goalDoneBytes) / Double(max(1, $0))) } ?? 0 }
    var isGoalReached: Bool { goalBytes.map { goalDoneBytes >= $0 } ?? false }

    static let folder: URL? = (Bundle.main.object(forInfoDictionaryKey: "AppGroup") as? String)
        .flatMap { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: $0) }
    static var covers: URL? { folder?.appending(path: "covers", directoryHint: .isDirectory) }
    private static var file: URL? { folder?.appending(path: "widgets.json") }

    static func read() -> WidgetSnapshot? {
        guard let file, let data = try? Data(contentsOf: file) else { return nil }
        return try? JSONDecoder().decode(WidgetSnapshot.self, from: data)
    }

    func write() throws {
        guard let file = Self.file else { return }
        try JSONEncoder().encode(self).write(to: file, options: .atomic)
    }
}
