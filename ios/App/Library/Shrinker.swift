import BackgroundTasks
import Photos
import SlideCore
import UIKit

/// Works through the queue of smaller copies, one at a time. iOS shows the progress on the Lock Screen and in the
/// Dynamic Island, and lets the work go on when the app is left.
@Observable
final class Shrinker {
    private(set) var queue = ShrinkQueue()
    /// Of the running item, 0 to 1.
    private(set) var progress = 0.0
    private(set) var isOutOfSpace = false

    @ObservationIgnored let store: ShrinkStore
    @ObservationIgnored private let library: LibraryStore
    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private var current: Task<ShrinkOutcome, any Error>?
    @ObservationIgnored private var background: BGContinuedProcessingTask?
    @ObservationIgnored private var finished = 0
    @ObservationIgnored private var isStarted = false
    @ObservationIgnored private var isRecovered = false

    init(store: ShrinkStore, library: LibraryStore) {
        self.store = store
        self.library = library
    }

    /// Picks up what was left. The first time after a launch, jobs that were cut off are sorted out before any work.
    func start(_ settings: ShrinkSettings) async {
        guard !isStarted else {
            if isRecovered { run() }
            return
        }
        isStarted = true
        try? FileManager.default.removeItem(at: Self.folder)
        Task {
            do { for try await value in store.queue() { queue = value } } catch { print("Shrink queue stopped: \(error)") }
        }
        try? await store.recover()
        isRecovered = true
        _ = try? await store.takeSwiped(settings)
        run()
    }

    func add(_ ids: [Int64], kind: ShrinkKind, settings: ShrinkSettings, range: ClosedRange<Double>? = nil) async throws {
        try await store.add(ids, kind: kind, settings: settings, range: range)
        run()
    }

    func takeSwiped(_ settings: ShrinkSettings) async {
        if (try? await store.takeSwiped(settings)) ?? 0 > 0 { run() }
    }

    func stop() async {
        try? await store.cancelWaiting()
        current?.cancel()
    }

    /// Carries on where it was, after making room or coming back.
    func run(automatic: Bool = false) {
        guard work == nil, isRecovered else { return }
        isOutOfSpace = false
        work = Task {
            finished = 0
            var hasAsked = automatic
            while !Task.isCancelled, let job = try? await store.startNext() {
                guard ShrinkPolicy.hasRoom(free: Self.freeBytes, for: job.originalBytes) else {
                    try? await store.interrupt(job)
                    isOutOfSpace = true
                    break
                }
                if !hasAsked {
                    hasAsked = true
                    askForBackground()
                }
                progress = 0
                report()
                let task = Task {
                    try await Self.make(job) { value in Task { @MainActor in self.moved(to: value) } }
                }
                current = task
                do {
                    let outcome = try await withTaskCancellationHandler { try await task.value } onCancel: { task.cancel() }
                    await save(outcome, of: job)
                    finished += 1
                } catch {
                    // Stopped, or the app was put to sleep: it waits, unless the user cancelled it.
                    try? await store.interrupt(job)
                    break
                }
            }
            progress = 0
            current = nil
            background?.setTaskCompleted(success: true)
            background = nil
            work = nil
        }
    }

    func waitUntilDone() async { await work?.value }

    func pause() {
        work?.cancel()
        current?.cancel()
    }

    private func moved(to value: Double) {
        guard value > progress else { return }
        progress = value
        report()
    }

    private func save(_ outcome: ShrinkOutcome, of job: ShrinkJob) async {
        do {
            if case .done(let id, _) = outcome, let asset = PhotoLibrary.asset(id) {
                // So the copy is known, and counts as kept, before the next library scan.
                try await library.upsert([AssetRecord(asset)])
                try await library.setDetails([PhotoLibrary.details(asset)])
            }
            try await store.finish(job, outcome)
        } catch { print("Could not record a copy: \(error)") }
    }

    // MARK: Going on in the background

    private func askForBackground() {
        let id = "\(Bundle.main.bundleIdentifier ?? "").shrink.\(UUID().uuidString)"
        BGTaskScheduler.shared.register(forTaskWithIdentifier: id, using: .main) { [weak self] task in
            nonisolated(unsafe) let task = task
            MainActor.assumeIsolated {
                guard let self, let task = task as? BGContinuedProcessingTask, self.work != nil else { return task.setTaskCompleted(success: true) }
                task.expirationHandler = { [weak self] in Task { @MainActor in self?.pause() } }
                self.background = task
                self.report()
            }
        }
        let request = BGContinuedProcessingTaskRequest(identifier: id, title: String(localized: "Making smaller copies"), subtitle: String(localized: "Starting"))
        request.strategy = .fail
        // Not available everywhere. Without it the work goes on while the app is open.
        Task { do { try await BGTaskScheduler.shared.submitTaskRequest(request) } catch { print("No background time: \(error)") } }
    }

    private func report() {
        guard let background else { return }
        let total = finished + queue.queuedCount + 1
        background.progress.totalUnitCount = Int64(total * 100)
        background.progress.completedUnitCount = Int64((Double(finished) + progress) * 100)
        background.updateTitle(String(localized: "Making smaller copies"), subtitle: String(localized: "\(min(total, finished + 1)) of \(total)"))
    }

    // MARK: At night

    private static var nightlyID: String { "\(Bundle.main.bundleIdentifier ?? "").nightly" }

    /// Must be called while the app launches.
    static func registerNightly(_ run: @escaping @MainActor () async -> Void, stop: @escaping @MainActor () -> Void) {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: nightlyID, using: .main) { task in
            nonisolated(unsafe) let task = task
            MainActor.assumeIsolated {
                task.expirationHandler = { Task { @MainActor in stop() } }
                Task {
                    await run()
                    task.setTaskCompleted(success: true)
                }
            }
        }
    }

    /// About once a day, while charging. iOS picks the moment.
    static func scheduleNightly(_ isOn: Bool) {
        guard isOn else { return BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: nightlyID) }
        let request = BGProcessingTaskRequest(identifier: nightlyID)
        request.requiresExternalPower = true
        request.earliestBeginDate = .now.addingTimeInterval(12 * 3600)
        Task { do { try await BGTaskScheduler.shared.submitTaskRequest(request) } catch { print("Nightly run not planned: \(error)") } }
    }

    /// Old items only, already on this device, with the careful settings. Originals wait in Review as always.
    func runNightly(olderThan date: Date) async {
        do {
            let settings = ShrinkSettings()
            for kind in [ShrinkKind.photo, .video] {
                let picked = AutoShrink.pick(try await store.candidates(kind, settings: settings, before: date), free: Self.freeBytes)
                try await store.add(picked.map(\.id), kind: kind, settings: settings, isAutomatic: true)
            }
            run(automatic: true)
            await waitUntilDone()
        } catch { print("Nightly run failed: \(error)") }
    }

    // MARK: One item

    nonisolated static var freeBytes: Int64 {
        (try? URL.homeDirectory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]).volumeAvailableCapacityForImportantUsage).flatMap(\.self) ?? 0
    }

    nonisolated private static var folder: URL { URL.temporaryDirectory.appending(path: "shrink", directoryHint: .isDirectory) }

    /// The original is only ever read. A copy counts once the library's own file is proven to be the checked one.
    /// Throws only when the work was stopped.
    @concurrent private static func make(_ job: ShrinkJob, progress: @escaping @Sendable (Double) -> Void) async throws -> ShrinkOutcome {
        let folder = folder.appending(path: "\(job.id)", directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: folder) }
        do {
            guard let asset = PhotoLibrary.asset(job.assetID) else { return .skipped(.gone) }
            guard let original = PhotoLibrary.plainOriginal(asset) else { return .skipped(.edited) }
            if job.kind == .still, !asset.mediaSubtypes.contains(.photoLive) { return .skipped(.notLive) }
            if job.kind == .video, asset.mediaSubtypes.contains(.videoHighFrameRate) { return .skipped(.slowMotion) }
            if job.kind == .video || job.kind == .trim, !asset.mediaSubtypes.isDisjoint(with: [.videoCinematic, .spatialMedia]) { return .skipped(.spatial) }
            let version = asset.modificationDate

            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            let name = original.filename ?? "item"
            let input = folder.appending(path: "in-" + name)
            do { try await PhotoLibrary.write(original, to: input, mayDownload: job.mayDownload) } catch let error as PHPhotosError where error.code == .networkAccessRequired { return .skipped(.onlyInCloud) }
            try Task.checkCancellation()

            let base = (name as NSString).deletingPathExtension
            var output = folder.appending(path: base + ".mov"), title = base + ".mov"
            switch job.kind {
            case .still: (output, title) = (input, name)
            case .photo:
                (output, title) = (folder.appending(path: base + ".heic"), base + ".HEIC")
                _ = try PhotoShrinker.shrink(input, to: output, preset: job.photoPreset)
            case .video:
                _ = try await VideoShrinker.shrink(input, to: output, preset: job.videoPreset) { progress($0 * 0.95) }
            case .trim:
                _ = try await VideoShrinker.trim(input, to: output, from: job.startSeconds ?? 0, until: job.endSeconds ?? 0) { progress($0 * 0.95) }
            }
            try Task.checkCancellation()
            guard let now = PhotoLibrary.asset(job.assetID) else { return .skipped(.gone) }
            guard now.modificationDate == version else { return .skipped(.changed) }

            // From here it is finished, not stopped: a copy in the library has to be recorded.
            let bytes = Int64(try output.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0)
            let id: String
            do { id = try await PhotoLibrary.addCopy(of: now, file: output, name: title) } catch { return .failed(.write) }
            guard await OriginalReader.isStored(output, as: id) else { return .failed(.verification) }
            return .done(copyAssetID: id, copyBytes: bytes)
        } catch let reason as SkipReason { return .skipped(reason) } catch let reason as FailReason {
            // Putting the app to sleep takes the encoder away.
            if reason == .encoder, await UIApplication.shared.applicationState == .background { throw CancellationError() }
            return .failed(reason)
        } catch is CancellationError { throw CancellationError() } catch { return .failed(.unexpected) }
    }
}
