import Photos
import SlideCore
import SwiftUI

/// What the whole app shares: the stores, photo access and the live totals.
@Observable
final class AppModel {
    let library: LibraryStore
    let swipes: SwipeStore
    let stats: StatsStore
    let browse: BrowseStore
    let smartStore: SmartStore
    let shrinker: Shrinker
    let copier = DriveCopier()
    let preferences = Preferences()
    let reminders = Reminders()
    let widgets: WidgetFeed

    private(set) var access = PhotoLibrary.access
    private(set) var summary = LibrarySummary()
    private(set) var staged = StagedTotal()
    private(set) var progress = CleanupProgress()
    /// Nil until it has been read once.
    private(set) var shelf: DeckShelf?
    /// What the analysis found. Nil until it has been read once.
    private(set) var smart: SmartSnapshot?
    private(set) var analysis = AnalysisState()
    var isReviewing = false
    var isChoosingAlbums = false
    /// While a deck covers the lists, they wait: counting and redrawing them would cost the swiping frames.
    var isDeckOpen = false {
        didSet {
            guard isDeckOpen != oldValue else { return }
            widgets.isPaused = isDeckOpen
            if isDeckOpen { [shelfTask, smartTask].forEach { $0?.cancel() } } else {
                observeLists()
                // Not while swiping, so undo can still take it back.
                Task { await shrinker.takeSwiped(preferences.shrinkSettings) }
            }
            Task { [isDeckOpen] in await analyzer?.setPaused(isDeckOpen) }
        }
    }
    @ObservationIgnored private var smartTask: Task<Void, Never>?
    @ObservationIgnored private var analyzer: LibraryAnalyzer?
    @ObservationIgnored private var shelfTask: Task<Void, Never>?
    @ObservationIgnored private var shelfDay = Date.now
    /// Goes up after every sync, so open screens can drop items that are gone.
    private(set) var libraryVersion = 0
    private(set) var hasSynced = false

    @ObservationIgnored private var sync: LibrarySync?
    @ObservationIgnored private var observing = false

    init(database: AppDatabase) {
        library = LibraryStore(database)
        swipes = SwipeStore(database)
        stats = StatsStore(database)
        browse = BrowseStore(database)
        smartStore = SmartStore(database)
        shrinker = Shrinker(store: ShrinkStore(database), library: library)
        widgets = WidgetFeed(swipes: swipes, stats: stats)
    }

    static func live() -> AppModel {
        let folder = URL.applicationSupportDirectory
        let path = folder.appending(path: "library.sqlite").path(percentEncoded: false)
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-resetForTests") {
            for suffix in ["", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
            UserDefaults.standard.removePersistentDomain(forName: Bundle.main.bundleIdentifier ?? "")
        }
        #endif
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            return AppModel(database: try AppDatabase(path: path))
        } catch {
            fatalError("The app's database could not be opened: \(error)")
        }
    }

    var canUseLibrary: Bool { access == .authorized || access == .limited }

    func requestAccess(thenChooseAlbums: Bool = false) async {
        access = await PhotoLibrary.requestAccess()
        // With only some photos shared there is nothing left to choose.
        if thenChooseAlbums, access == .authorized { isChoosingAlbums = true }
        await start()
    }

    /// Called at launch and whenever the app comes back: access may have been changed in Settings.
    func start() async {
        access = PhotoLibrary.access
        guard canUseLibrary else { return }
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-seedStats") { await seedStats() }
        #endif
        observe()
        BackgroundRefresh.schedule()
        await reminders.refresh()
        // "On this day" moves on at midnight.
        if !isDeckOpen, !Calendar.current.isDateInToday(shelfDay) { observeLists() }
        if sync == nil {
            sync = LibrarySync(store: library) { [weak self] in await self?.didSync() }
        }
        if !isDeckOpen { await shrinker.start(preferences.shrinkSettings) }
        Shrinker.scheduleNightly(preferences.shrinksAtNight)
        await sync?.start()
    }

    /// Runs from iOS's own schedule, usually without a window.
    func runNightly() async {
        guard canUseLibrary, preferences.shrinksAtNight else { return }
        await start()
        await shrinker.runNightly(olderThan: Calendar.decks.date(byAdding: .year, value: -1, to: .now) ?? .distantPast)
    }

    /// A short look from iOS's own schedule.
    func runRefresh() async {
        await reminders.checkStorage()
        await reminders.refresh()
        if canUseLibrary { await widgets.update() }
    }

    func syncNow() async { await sync?.sync() }

    private func didSync() {
        hasSynced = true
        libraryVersion += 1
        widgets.changed()
        if analyzer == nil { analyzer = LibraryAnalyzer(store: smartStore) { [weak self] in await self?.didReport($0) } }
        Task(priority: .utility) { [analyzer] in await analyzer?.run() }
    }

    private func didReport(_ state: AnalysisState) { if analysis != state { analysis = state } }

    private func observe() {
        guard !observing else { return }
        observing = true
        Task {
            do { for try await value in library.summaries() { summary = value } } catch { print("Summary stopped: \(error)") }
        }
        Task {
            do { for try await value in swipes.stagedTotals() { staged = value } } catch { print("Totals stopped: \(error)") }
        }
        Task {
            do { for try await value in stats.progress() { progress = value; widgets.changed() } } catch { print("Progress stopped: \(error)") }
        }
        observeLists()
    }

    private func observeLists() {
        smartTask?.cancel()
        smartTask = Task {
            do {
                for try await value in smartStore.snapshots() {
                    if Task.isCancelled { return }
                    smart = value
                    // The analysis saves often, and each look goes through the whole library.
                    try await Task.sleep(for: .seconds(1))
                }
            } catch is CancellationError {} catch { print("Findings stopped: \(error)") }
        }
        shelfTask?.cancel()
        shelfDay = .now
        shelfTask = Task {
            do { for try await value in swipes.shelves() { if !Task.isCancelled { shelf = value } } } catch { print("Decks stopped: \(error)") }
        }
    }
}

#if DEBUG
extension AppModel {
    /// A made-up history, for screenshots and tests.
    private func seedStats() async {
        guard (try? await stats.currentProgress().lifetimeItems) == 0 else { return }
        let parts: [(Int, Int64, CleanupSource)] = [(75, 900, .swiping), (61, 1400, .cleanup), (54, 300, .swiping), (40, 2600, .shrinking), (33, 700, .browsing), (19, 1900, .swiping), (12, 850, .cleanup), (3, 1200, .swiping)]
        for (days, megabytes, source) in parts {
            try? await stats.recordCleanup(itemCount: Int(megabytes) / 9, bytes: megabytes * 1_000_000, source: source, at: .now.addingTimeInterval(-Double(days) * 86400))
        }
    }
}
#endif

/// Settings kept on this device.
@Observable
final class Preferences {
    var actions: SwipeActionMap { didSet { store.set(actions.encoded, forKey: "swipe.actions") } }
    var soundsOn: Bool { didSet { store.set(soundsOn, forKey: "swipe.sounds") } }
    var videoSoundOn: Bool { didSet { store.set(videoSoundOn, forKey: "video.sound") } }
    var showsButtons: Bool { didSet { store.set(showsButtons, forKey: "swipe.buttons") } }
    var deckSort: DeckSort { didSet { store.set(deckSort.rawValue, forKey: "decks.sort") } }
    var hidesFinished: Bool { didSet { store.set(hidesFinished, forKey: "decks.hideFinished") } }
    var roundSize: Int { didSet { store.set(roundSize, forKey: "round.size") } }
    /// Home's first offer was used or closed.
    var quickWinDone: Bool { didSet { store.set(quickWinDone, forKey: "quickWin.done") } }
    var videoPreset: VideoPreset { didSet { store.set(videoPreset.rawValue, forKey: "shrink.video") } }
    var photoPreset: PhotoPreset { didSet { store.set(photoPreset.rawValue, forKey: "shrink.photo") } }
    var listsOriginals: Bool { didSet { store.set(listsOriginals, forKey: "shrink.listsOriginals") } }
    var shrinksAtNight: Bool { didSet { store.set(shrinksAtNight, forKey: "shrink.nightly") } }
    var tutorialSeen: Bool { didSet { store.set(tutorialSeen, forKey: "swipe.tutorialSeen") } }
    var protectsFavorites: Bool { didSet { store.set(protectsFavorites, forKey: "protect.favorites") } }
    /// The album "Add to album" uses, as a PhotoKit identifier.
    var albumID: String? { didSet { store.set(albumID, forKey: "swipe.albumID") } }
    /// The albums the app is limited to. Nil: all photos.
    var albumScope: Set<String>? { didSet { AlbumScope.stored = albumScope } }

    @ObservationIgnored private let store = UserDefaults.standard

    init() {
        store.register(defaults: ["protect.favorites": true, "round.size": 25, "shrink.listsOriginals": true])
        actions = SwipeActionMap(decoding: store.string(forKey: "swipe.actions"))
        soundsOn = store.bool(forKey: "swipe.sounds")
        videoSoundOn = store.bool(forKey: "video.sound")
        showsButtons = store.bool(forKey: "swipe.buttons")
        deckSort = DeckSort(rawValue: store.string(forKey: "decks.sort") ?? "") ?? .standard
        hidesFinished = store.bool(forKey: "decks.hideFinished")
        roundSize = store.integer(forKey: "round.size")
        quickWinDone = store.bool(forKey: "quickWin.done")
        videoPreset = VideoPreset(rawValue: store.string(forKey: "shrink.video") ?? "") ?? .balanced
        photoPreset = PhotoPreset(rawValue: store.string(forKey: "shrink.photo") ?? "") ?? .identical
        listsOriginals = store.bool(forKey: "shrink.listsOriginals")
        shrinksAtNight = store.bool(forKey: "shrink.nightly")
        tutorialSeen = store.bool(forKey: "swipe.tutorialSeen")
        protectsFavorites = store.bool(forKey: "protect.favorites")
        albumID = store.string(forKey: "swipe.albumID")
        albumScope = AlbumScope.stored
    }

    var shrinkSettings: ShrinkSettings {
        var s = ShrinkSettings()
        s.video = videoPreset
        s.photo = photoPreset
        s.listsOriginals = listsOriginals
        return s
    }
}
