import SlideCore
import SwiftUI

struct ToolsView: View {
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences

    var body: some View {
        @Bindable var preferences = preferences
        NavigationStack {
            Form {
                Section("Swiping") {
                    NavigationLink { SwipeActionsView() } label: { Label("Swipe actions", systemImage: "hand.draw") }
                    Toggle(isOn: $preferences.showsButtons) { Label("Buttons under the card", systemImage: "circle.grid.2x1.fill") }
                    Toggle(isOn: $preferences.soundsOn) { Label("Swipe sounds", systemImage: "speaker.wave.2") }
                    Button { preferences.tutorialSeen = false } label: { Label("Show the tutorial again", systemImage: "questionmark.circle") }
                        .disabled(!preferences.tutorialSeen)
                }
                Section {
                    Toggle(isOn: $preferences.protectsFavorites) { Label("Protect favourites", systemImage: "heart") }
                } footer: {
                    Text("Favourites never appear in a deck and can't be put on the delete list.")
                }
            }
            .navigationTitle("Tools")
            .onChange(of: preferences.protectsFavorites) { _, on in Task { try? await model.library.setProtectFavorites(on) } }
        }
    }
}

struct SwipeActionsView: View {
    @Environment(Preferences.self) private var preferences

    var body: some View {
        Form {
            Section {
                ForEach(SwipeDirection.allCases, id: \.self) { direction in
                    Picker(selection: binding(direction)) {
                        Text("Nothing").tag(SwipeAction?.none)
                        // Shrinking needs the compressor, which arrives in a later build stage.
                        ForEach(SwipeAction.allCases.filter { $0 != .shrink }, id: \.self) { action in
                            Label { Text(action.title) } icon: { Image(systemName: action.symbol) }.tag(Optional(action))
                        }
                    } label: {
                        Label { Text(direction.title) } icon: { Image(systemName: direction.symbol) }
                    }
                }
            } footer: {
                Text("Choosing an action that another direction already has swaps the two.")
            }
            Button("Reset to defaults") { preferences.actions = .standard }
                .disabled(preferences.actions == .standard)
        }
        .navigationTitle("Swipe actions")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func binding(_ direction: SwipeDirection) -> Binding<SwipeAction?> {
        Binding { preferences.actions.action(for: direction) } set: { preferences.actions = preferences.actions.assigning($0, to: direction) }
    }
}
