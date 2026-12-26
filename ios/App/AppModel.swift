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
    let preferences = Preferences()

    private(set) var access = PhotoLibrary.access
    private(set) var summary = LibrarySummary()
    private(set) var staged = StagedTotal()
    private(set) var progress = CleanupProgress()
    /// Nil until it has been read once.
    private(set) var shelf: DeckShelf?
    /// While a deck covers the lists, they wait: counting and redrawing them would cost the swiping frames.
    var isDeckOpen = false {
        didSet { if isDeckOpen { shelfTask?.cancel() } else if oldValue { observeShelf() } }
    }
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

    func requestAccess() async {
        access = await PhotoLibrary.requestAccess()
        await start()
    }

    /// Called at launch and whenever the app comes back: access may have been changed in Settings.
    func start() async {
        access = PhotoLibrary.access
        guard canUseLibrary else { return }
        observe()
        // "On this day" moves on at midnight.
        if !isDeckOpen, !Calendar.current.isDateInToday(shelfDay) { observeShelf() }
        if sync == nil {
            sync = LibrarySync(store: library) { [weak self] in await self?.didSync() }
        }
        await sync?.start()
    }

    func syncNow() async { await sync?.sync() }

    private func didSync() {
        hasSynced = true
        libraryVersion += 1
    }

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
            do { for try await value in stats.progress() { progress = value } } catch { print("Progress stopped: \(error)") }
        }
        observeShelf()
    }

    private func observeShelf() {
        shelfTask?.cancel()
        shelfDay = .now
        shelfTask = Task {
            do { for try await value in swipes.shelves() { if !Task.isCancelled { shelf = value } } } catch { print("Decks stopped: \(error)") }
        }
    }
}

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
    var tutorialSeen: Bool { didSet { store.set(tutorialSeen, forKey: "swipe.tutorialSeen") } }
    var protectsFavorites: Bool { didSet { store.set(protectsFavorites, forKey: "protect.favorites") } }
    /// The album "Add to album" uses, as a PhotoKit identifier.
    var albumID: String? { didSet { store.set(albumID, forKey: "swipe.albumID") } }

    @ObservationIgnored private let store = UserDefaults.standard

    init() {
        store.register(defaults: ["swipe.buttons": true, "protect.favorites": true, "round.size": 25])
        actions = SwipeActionMap(decoding: store.string(forKey: "swipe.actions"))
        soundsOn = store.bool(forKey: "swipe.sounds")
        videoSoundOn = store.bool(forKey: "video.sound")
        showsButtons = store.bool(forKey: "swipe.buttons")
        deckSort = DeckSort(rawValue: store.string(forKey: "decks.sort") ?? "") ?? .standard
        hidesFinished = store.bool(forKey: "decks.hideFinished")
        roundSize = store.integer(forKey: "round.size")
        tutorialSeen = store.bool(forKey: "swipe.tutorialSeen")
        protectsFavorites = store.bool(forKey: "protect.favorites")
        albumID = store.string(forKey: "swipe.albumID")
    }
}
