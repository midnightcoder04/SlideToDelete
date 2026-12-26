import SlideCore
import UIKit

struct AnalysisState: Equatable, Sendable {
    enum Phase: Sendable { case idle, pictures, copies, waiting }
    var phase = Phase.idle
}

/// Looks at photos in the background, a few at a time. Every batch is saved before the next, so it can stop anywhere
/// and carry on later. Only reads what is on the device.
actor LibraryAnalyzer {
    private let store: SmartStore
    private let report: @Sendable (AnalysisState) async -> Void
    private var isRunning = false
    private var again = false
    private var isPaused = false
    private var hasRetried = false
    private var canClassify = true

    init(store: SmartStore, report: @escaping @Sendable (AnalysisState) async -> Void) {
        self.store = store
        self.report = report
    }

    /// While a deck is open, all the speed belongs to it.
    func setPaused(_ on: Bool) { isPaused = on }

    func run() async {
        if isRunning {
            again = true
            return
        }
        isRunning = true
        defer { isRunning = false }
        repeat {
            again = false
            do {
                if !hasRetried {
                    hasRetried = true
                    try await store.retryFailures()
                }
                try await lookAtPictures()
                try await findCopies()
            } catch { print("Analysis stopped: \(error)") }
        } while again
        await report(AnalysisState())
    }

    private func breathe(_ phase: AnalysisState.Phase) async throws {
        var told = false
        while isPaused || ProcessInfo.processInfo.isLowPowerModeEnabled || ProcessInfo.processInfo.thermalState.rawValue >= ProcessInfo.ThermalState.serious.rawValue {
            if !told { await report(AnalysisState(phase: .waiting)) }
            told = true
            try await Task.sleep(for: .seconds(1))
        }
        await report(AnalysisState(phase: phase))
    }

    private func lookAtPictures() async throws {
        while true {
            let batch = try await store.needingAnalysis(limit: 16, classifying: canClassify)
            if batch.isEmpty { return }
            try await breathe(.pictures)
            var results: [SmartStore.Result] = []
            for target in batch {
                if isPaused { break }
                results.append(await inspect(target))
            }
            try await store.save(results)
        }
    }

    private func inspect(_ target: SmartStore.Target) async -> SmartStore.Result {
        guard let image = await ImageLoader.small(target.assetID), let gray = GrayImage(image) else {
            return .init(target: target, signals: nil, category: nil)
        }
        var category: (category: PhotoCategory, score: Double)??
        if canClassify {
            do { category = .some(try await PhotoCategory.classify(image)) } catch {
                // Not available here (some simulators). Everything else still works.
                print("Classifier unavailable: \(error)")
                canClassify = false
            }
        }
        return .init(target: target, signals: ImageSignals(gray), category: category)
    }

    private func findCopies() async throws {
        for isFull in [false, true] {
            while true {
                let batch = try await isFull ? store.needingFullHash(limit: 10) : store.needingPartialHash(limit: 20)
                if batch.isEmpty { break }
                for target in batch {
                    try await breathe(.copies)
                    try await store.save(OriginalReader.hash(target.assetID, isFull: isFull), isFull: isFull, for: target)
                }
            }
        }
    }
}
