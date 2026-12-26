import CryptoKit
import SlideCore
import UIKit
import WidgetKit

/// Keeps the widgets' snapshot up to date, and asks for a redraw only when something really changed.
final class WidgetFeed {
    private static let daysAhead = 14
    private let swipes: SwipeStore
    private let stats: StatsStore
    private var pending: Task<Void, Never>?
    /// While a deck is open: making pictures and redrawing widgets would cost the swiping frames.
    var isPaused = false { didSet { if isPaused { pending?.cancel() } else if oldValue { changed() } } }

    init(swipes: SwipeStore, stats: StatsStore) {
        self.swipes = swipes
        self.stats = stats
    }

    /// Several changes in a row become one update.
    func changed() {
        pending?.cancel()
        guard !isPaused else { return }
        pending = Task {
            try? await Task.sleep(for: .seconds(2))
            if !Task.isCancelled { await update() }
        }
    }

    func update() async {
        guard WidgetSnapshot.folder != nil else { return }
        do {
            var next = WidgetSnapshot()
            let progress = try await stats.currentProgress()
            next.lifetimeItems = progress.lifetimeItems
            next.lifetimeBytes = progress.lifetimeBytes
            next.goalBytes = progress.goal?.targetBytes
            next.goalDoneBytes = progress.goal == nil ? 0 : progress.towardsGoal
            next.days = await Self.withCovers(try await swipes.onThisDay(days: Self.daysAhead))
            guard !Task.isCancelled, next != WidgetSnapshot.read() else { return }
            try next.write()
            WidgetCenter.shared.reloadAllTimelines()
        } catch { print("Widgets not updated: \(error)") }
    }

    /// Small copies of one photo a day, only from what is on this device. Old ones are removed.
    @concurrent private static func withCovers(_ days: [DayPreview]) async -> [WidgetSnapshot.Day] {
        guard let folder = WidgetSnapshot.covers else { return [] }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var result: [WidgetSnapshot.Day] = []
        for day in days {
            var cover: String?
            if let id = day.coverAssetID {
                let name = SHA256.hash(data: Data(id.utf8)).prefix(12).map { String(format: "%02x", $0) }.joined() + ".jpg"
                let file = folder.appending(path: name)
                if FileManager.default.fileExists(atPath: file.path(percentEncoded: false)) {
                    cover = name
                } else if let picture = await ImageLoader.small(id, pixels: 1000), let data = UIImage(cgImage: picture).jpegData(compressionQuality: 0.8),
                          (try? data.write(to: file, options: .atomic)) != nil {
                    cover = name
                }
            }
            result.append(WidgetSnapshot.Day(date: day.day, count: day.undecided, cover: cover))
        }
        let used = Set(result.compactMap(\.cover))
        for name in (try? FileManager.default.contentsOfDirectory(atPath: folder.path(percentEncoded: false))) ?? [] where !used.contains(name) {
            try? FileManager.default.removeItem(at: folder.appending(path: name))
        }
        return result
    }
}
