import SlideCore
import SwiftUI

/// One card on the pile. Holds its own movement, so dragging redraws this card and nothing else.
@Observable
final class CardState: Identifiable {
    let item: MediaItem
    var offset: CGSize = .zero
    var zoom: CGFloat = 1
    var pan: CGSize = .zero
    var isLeaving = false
    /// Under the finger: slightly lifted off the pile.
    var isHeld = false
    /// Where an undone card flies in from.
    var entersFrom: CGSize?

    var id: Int64 { item.id }

    init(_ item: MediaItem) { self.item = item }
}

/// One open deck: the pile of cards, decisions and undo.
@Observable
final class SwipeModel {
    enum Phase { case loading, swiping, finished }

    let deck: DeckID
    let title: String
    let video = VideoController()
    private(set) var phase = Phase.loading
    private(set) var cards: [CardState] = []
    private(set) var leaving: [CardState] = []
    private(set) var stats = DeckStats()
    private(set) var recap = SessionRecap()
    private(set) var canUndo = false
    /// The deck was just finished by a swipe made here. Once per session: opening a finished deck, or swiping the last
    /// card again after an undo, is no occasion.
    private(set) var celebrates = false
    @ObservationIgnored private var hasSwiped = false
    @ObservationIgnored private var hasCelebrated = false
    /// Counts up per decision or undo; drive the taps you feel.
    private(set) var deleteCount = 0
    private(set) var otherCount = 0
    private(set) var undoCount = 0
    /// The action last carried out and a count, so its button can hop.
    private(set) var lastAction: SwipeAction?
    private(set) var actionCount = 0

    var isFullScreen = false
    var showsUndoHint = false
    var isPickingAlbum = false
    var sharing: MediaItem?
    var readingText: MediaItem?
    var notice: String?
    var tutorialIndex = 0

    /// Cards that are drawn; the last ones only load ahead.
    static let visible = 4
    private static let page = 30

    @ObservationIgnored private let app: AppModel
    @ObservationIgnored private var seed: Int64 = 0
    /// Looked up on opening: a deck from Browse has its filter in the database.
    @ObservationIgnored private var definition: DeckDefinition
    @ObservationIgnored private var tail: Task<Void, Never>?
    @ObservationIgnored private var hintTask: Task<Void, Never>?
    @ObservationIgnored private var refilling = false
    @ObservationIgnored private var placesTask: Task<Void, Never>?
    /// Swiped, but not written to the database yet.
    @ObservationIgnored private var unsaved: Set<Int64> = []
    @ObservationIgnored private let sounds = SwipeSounds()

    var preferences: Preferences { app.preferences }
    var actions: SwipeActionMap { app.preferences.actions }
    var top: CardState? { cards.first }
    /// Leaving cards stay on top until they are off the screen. A new card is only added at the bottom once they are
    /// gone, because building one during the swipe costs a frame.
    var pile: [CardState] { leaving + cards.prefix(max(2, Self.visible - leaving.count)) }
    var tutorialSteps: [TutorialStep] { SwipeTutorial.steps(for: actions) }
    var showsTutorial: Bool { !preferences.tutorialSeen && top != nil }

    init(deck: DeckID, title: String, app: AppModel) {
        self.deck = deck
        self.title = title
        definition = deck.definition()
        self.app = app
    }

    func open() async {
        do {
            definition = try await app.swipes.definition(of: deck)
            seed = try await app.swipes.session(for: deck).seed
            if deck == .biggestHere { await findPlaces() }
            await load()
        } catch { fail(error) }
    }

    /// Looks where the biggest originals are: the first ones before the deck opens, the others while it is used.
    private func findPlaces() async {
        let start = Date.now.addingTimeInterval(-24 * 3600)
        let store = app.smartStore
        func check(_ limit: Int) async throws -> Bool {
            let targets = try await store.needingPlace(limit: limit, notSince: start)
            var places: [Int64: SmartStore.Place] = [:]
            for target in targets { places[target.id] = await OriginalReader.place(target.assetID) }
            try await store.save(places)
            return !targets.isEmpty
        }
        _ = try? await check(40)
        placesTask = Task(priority: .utility) { while !Task.isCancelled, (try? await check(10)) == true {} }
    }

    func place(of item: MediaItem) async -> SmartStore.Place {
        deck == .biggestHere ? (try? await app.smartStore.place(of: item.id)) ?? .unknown : .unknown
    }

    func close() {
        placesTask?.cancel()
        video.stop()
        hintTask?.cancel()
    }

    private func load() async {
        do {
            await tail?.value
            cards = try await app.swipes.queue(definition, seed: seed, limit: Self.page).map(CardState.init)
            try await refreshCounts()
            phase = cards.isEmpty ? .finished : .swiping
        } catch { fail(error) }
    }

    private func refreshCounts() async throws {
        stats = try await app.swipes.stats(definition)
        canUndo = try await app.swipes.historyCount(deck) > 0
        if cards.isEmpty { recap = try await app.swipes.recap(deck) }
    }

    /// Runs database work in the order it was asked for, so fast swiping and undo never overtake each other.
    private func enqueue(_ work: @escaping () async throws -> Void) {
        let previous = tail
        tail = Task {
            await previous?.value
            do { try await work() } catch { fail(error) }
        }
    }

    private func fail(_ error: any Error) { notice = error.localizedDescription }

    // MARK: Swiping

    /// The user let go of the card, or used a button, key or VoiceOver action.
    func swipe(_ direction: SwipeDirection, velocity: CGSize = .zero, in size: CGSize) {
        guard let card = top, let action = actions.action(for: direction) else { return springBack() }
        if showsTutorial {
            springBack()
            tutorialIndex = SwipeTutorial.index(after: direction, in: tutorialSteps, at: tutorialIndex)
            return
        }
        guard let decision = action.decision else {
            springBack()
            sharing = card.item
            return
        }
        if action == .album, preferences.albumID == nil {
            springBack()
            isPickingAlbum = true
            return
        }
        hasSwiped = true
        lastAction = action
        actionCount += 1
        withAnimation(.spring(response: 0.4, dampingFraction: 0.58)) { _ = cards.removeFirst() }
        send(card, towards: direction, velocity: velocity, in: size)
        if decision == .delete { deleteCount += 1 } else { otherCount += 1 }
        if preferences.soundsOn { sounds.play(decision == .delete ? .delete : .keep) }
        canUndo = true
        stats.remainingCount = max(0, stats.remainingCount - 1)
        showUndoHint()
        record(decision, card.item)
    }

    func leaveFullScreen() {
        top?.zoom = 1
        top?.pan = .zero
        isFullScreen = false
    }

    func springBack() {
        guard let card = top else { return }
        withAnimation(.spring(response: 0.42, dampingFraction: 0.52)) {
            card.offset = .zero
            card.isHeld = false
        }
    }

    private func send(_ card: CardState, towards direction: SwipeDirection, velocity: CGSize, in size: CGSize) {
        card.isLeaving = true
        leaving.append(card)
        let v = direction.vector
        let reach = direction.isVertical ? size.height * 1.25 : size.width * 1.5
        let start = card.offset
        // The sideways drift of the finger carries on.
        let target = CGSize(
            width: v.width != 0 ? v.width * reach : start.width * 1.6,
            height: v.height != 0 ? v.height * reach : start.height * 1.6
        )
        let distance = direction.isVertical ? abs(target.height - start.height) : abs(target.width - start.width)
        let speed = max(1400, direction.isVertical ? abs(velocity.height) : abs(velocity.width))
        withAnimation(.easeOut(duration: min(0.34, max(0.16, distance / speed)))) {
            card.offset = target
            card.zoom = 1
            card.pan = .zero
        } completion: {
            self.leaving.removeAll { $0 === card }
        }
    }

    private func record(_ decision: SwipeDecision, _ item: MediaItem) {
        let album = decision == .album ? preferences.albumID : nil
        unsaved.insert(item.id)
        enqueue { [self] in
            defer { unsaved.remove(item.id) }
            let result = try await app.swipes.record(decision, item: item.id, deck: deck, collectionID: album)
            if result.changedLibrary {
                do {
                    if decision == .favorite { try await PhotoLibrary.setFavorite(true, assetID: item.assetID) }
                    if let album { try await PhotoLibrary.setMembership(true, assetID: item.assetID, albumID: album) }
                } catch {
                    notice = String(localized: "Photos could not change this item. It was kept.")
                }
            }
            if decision == .delete, result.decision == .keep {
                notice = String(localized: "This item is protected, so it was kept.")
            }
            await topUp()
        }
    }

    private func topUp() async {
        guard !refilling else { return }
        refilling = true
        defer { refilling = false }
        do {
            if cards.count < 12 {
                let more = try await app.swipes.queue(definition, seed: seed, limit: Self.page + cards.count + leaving.count)
                let known = Set(cards.map(\.id)).union(leaving.map(\.id))
                // Swipes made in the meantime may not be saved yet, so the answer can still contain them.
                cards += more.filter { !known.contains($0.id) && !unsaved.contains($0.id) }.map(CardState.init)
            }
            try await refreshCounts()
            if cards.isEmpty, phase == .swiping {
                phase = .finished
                isFullScreen = false
                if hasSwiped, !hasCelebrated {
                    hasCelebrated = true
                    celebrates = true
                    if preferences.soundsOn { sounds.play(.finish) }
                }
            }
        } catch { fail(error) }
    }

    // MARK: Undo

    func undo(in size: CGSize) {
        guard canUndo, !showsTutorial else { return }
        enqueue { [self] in
            guard let undone = try await app.swipes.undo(deck) else {
                canUndo = false
                return
            }
            if undone.changedLibrary {
                if undone.decision == .favorite { try? await PhotoLibrary.setFavorite(false, assetID: undone.item.assetID) }
                if let album = undone.collectionID { try? await PhotoLibrary.setMembership(false, assetID: undone.item.assetID, albumID: album) }
            }
            leaving.removeAll { $0.id == undone.item.id }
            cards.removeAll { $0.id == undone.item.id }
            let card = CardState(undone.item)
            let from = (actions.direction(of: undone.decision) ?? .left).vector
            card.entersFrom = CGSize(width: from.width * size.width * 1.4, height: from.height * size.height * 1.2)
            if phase != .swiping {
                // The pile has to be on screen before a card can fly onto it.
                phase = .swiping
                try? await Task.sleep(for: .milliseconds(34))
            }
            withAnimation(.spring(response: 0.5, dampingFraction: 0.62)) { cards.insert(card, at: 0) }
            celebrates = false
            showsUndoHint = false
            undoCount += 1
            try await refreshCounts()
        }
    }

    private func showUndoHint() {
        showsUndoHint = true
        hintTask?.cancel()
        hintTask = Task {
            try? await Task.sleep(for: .seconds(3))
            if !Task.isCancelled { showsUndoHint = false }
        }
    }

    func bringBackSkipped() async {
        await tail?.value
        do {
            seed = try await app.swipes.restartSession(for: deck).seed
            await startOver()
        } catch { fail(error) }
    }

    /// Fills the round deck again. Does nothing when everything is sorted.
    func anotherRound() async {
        await tail?.value
        do {
            guard try await app.swipes.startRound(size: preferences.roundSize) > 0 else {
                notice = String(localized: "Everything is sorted. There is nothing left for another round.")
                return
            }
            seed = try await app.swipes.session(for: deck).seed
            await startOver()
        } catch { fail(error) }
    }

    private func startOver() async {
        hasSwiped = false
        hasCelebrated = false
        celebrates = false
        await load()
    }

    /// The library changed: drop cards whose item is gone or was decided elsewhere, and keep the order of the rest.
    func libraryChanged() async {
        guard phase != .loading else { return }
        await tail?.value
        let present = await PhotoLibrary.existing(cards.map(\.item.assetID))
        if cards.contains(where: { !present.contains($0.item.assetID) }) { cards.removeAll { !present.contains($0.item.assetID) } }
        await topUp()
        if !cards.isEmpty { phase = .swiping }
    }

    func reloadAfterReview() async {
        await tail?.value
        do { try await refreshCounts() } catch { fail(error) }
    }
}
