import AppIntents
import SlideCore

/// The decks Siri and Shortcuts can open.
nonisolated enum DeckChoice: String, AppEnum {
    case onThisDay = "on_this_day", all, screenshots, videos, largest, biggestHere = "biggest_here"

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Deck"
    static let caseDisplayRepresentations: [DeckChoice: DisplayRepresentation] = [
        .onThisDay: "On this day", .all: "All photos and videos", .screenshots: "Screenshots", .videos: "Videos",
        .largest: "Largest first", .biggestHere: "Biggest on this device",
    ]
}

struct OpenDeckIntent: AppIntent {
    static let title: LocalizedStringResource = "Open a deck"
    static let description = IntentDescription("Opens a deck of photos and videos to sort.")
    static let supportedModes: IntentModes = .foreground(.immediate)

    @Parameter(title: "Deck") var deck: DeckChoice

    static var parameterSummary: some ParameterSummary { Summary("Open \(\.$deck)") }

    @MainActor func perform() async throws -> some IntentResult {
        Router.shared.route = .deck(deck.rawValue)
        return .result()
    }
}

struct OpenReviewIntent: AppIntent {
    static let title: LocalizedStringResource = "Review the delete list"
    static let description = IntentDescription("Opens the list of items you marked for deleting. Nothing is deleted until you confirm there.")
    static let supportedModes: IntentModes = .foreground(.immediate)

    @MainActor func perform() async throws -> some IntentResult {
        Router.shared.route = .review
        return .result()
    }
}

nonisolated struct FreeSpaceIntent: AppIntent {
    static let title: LocalizedStringResource = "Get free space"
    static let description = IntentDescription("Says how much space is left on this device, and gives the number of gigabytes to a shortcut.")

    func perform() async throws -> some IntentResult & ReturnsValue<Double> & ProvidesDialog {
        guard let storage = DeviceStorage.read() else { throw StorageError.unreadable }
        return .result(value: (Double(storage.free) / 1e9 * 100).rounded() / 100, dialog: "You have \(storage.free.sizeText) of \(storage.total.sizeText) free.")
    }
}

nonisolated struct CleanupProgressIntent: AppIntent {
    static let title: LocalizedStringResource = "Get cleanup progress"
    static let description = IntentDescription("Says how much you deleted with the app, and how far your goal is.")

    func perform() async throws -> some IntentResult & ReturnsValue<Double> & ProvidesDialog {
        let s = WidgetSnapshot.read() ?? WidgetSnapshot()
        let dialog: IntentDialog = if let goal = s.goalBytes {
            s.isGoalReached ? "You reached your goal of \(goal.sizeText)." : "You cleared \(s.goalDoneBytes.sizeText) of your \(goal.sizeText) goal."
        } else {
            s.lifetimeItems > 0 ? "You deleted \(s.lifetimeItems) items, \(s.lifetimeBytes.sizeText)." : "You haven't deleted anything with the app yet."
        }
        return .result(value: (Double(s.lifetimeBytes) / 1e9 * 100).rounded() / 100, dialog: dialog)
    }
}

nonisolated enum StorageError: Error, CustomLocalizedStringResourceConvertible {
    case unreadable

    var localizedStringResource: LocalizedStringResource { "The free space could not be read." }
}

nonisolated struct SlideShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: StartRoundIntent(), phrases: ["Start a round in \(.applicationName)", "Quick round in \(.applicationName)"], shortTitle: "Quick round", systemImageName: "bolt.fill")
        AppShortcut(intent: OpenDeckIntent(), phrases: ["Open \(\.$deck) in \(.applicationName)", "Sort \(\.$deck) in \(.applicationName)"], shortTitle: "Open a deck", systemImageName: "photo.on.rectangle.angled")
        AppShortcut(intent: OpenReviewIntent(), phrases: ["Review my delete list in \(.applicationName)"], shortTitle: "Review", systemImageName: "trash")
        AppShortcut(intent: FreeSpaceIntent(), phrases: ["How much space is free in \(.applicationName)"], shortTitle: "Free space", systemImageName: "internaldrive")
        AppShortcut(intent: CleanupProgressIntent(), phrases: ["How is my goal in \(.applicationName)", "How much did I delete with \(.applicationName)"], shortTitle: "Progress", systemImageName: "target")
    }

    static let shortcutTileColor = ShortcutTileColor.blue
}
