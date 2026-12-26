import AppIntents

/// Used by Siri, Shortcuts and the Control Center button.
nonisolated struct StartRoundIntent: AppIntent {
    static let title: LocalizedStringResource = "Start a quick round"
    static let description = IntentDescription("Opens a few random photos and videos to sort.")
    static let supportedModes: IntentModes = .foreground(.immediate)

    @MainActor func perform() async throws -> some IntentResult {
        Router.shared.route = .round
        return .result()
    }
}
