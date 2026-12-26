import AppIntents
import SlideCore
import SwiftUI

struct ToolsView: View {
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences

    var body: some View {
        @Bindable var preferences = preferences
        NavigationStack {
            Form {
                Section {
                    NavigationLink { CleanupView() } label: {
                        Label("Clean up", systemImage: "sparkles")
                            .badge(model.smart.map { s in Text(SmartSnapshot.bytes(CleanupTopic.duplicates.items(in: s) + CleanupTopic.largeVideos.items(in: s)).sizeText) })
                    }
                    .accessibilityIdentifier("cleanup")
                } footer: {
                    Text("Duplicates, similar and blurry photos, old screenshots and large videos.")
                }
                Section {
                    NavigationLink { SaveSpaceView() } label: {
                        Label("Save space", systemImage: "arrow.down.right.and.arrow.up.left").badge(model.shrinker.queue.isBusy ? Text("Working") : nil)
                    }
                    .accessibilityIdentifier("saveSpace")
                } footer: {
                    Text("Smaller copies of videos and photos, and shorter videos.")
                }
                Section {
                    NavigationLink { CopyView() } label: { Label("Copy to a drive", systemImage: "externaldrive").badge(model.copier.isRunning ? Text("Working") : nil) }
                        .accessibilityIdentifier("copyToDrive")
                    NavigationLink { FilesView() } label: { Label("Clean up a folder", systemImage: "folder") }
                        .accessibilityIdentifier("cleanFolder")
                } footer: {
                    Text("Put originals on a USB drive before you delete them, and find duplicate and large files in Files.")
                }
                Section("Swiping") {
                    NavigationLink { SwipeActionsView() } label: { Label("Swipe actions", systemImage: "hand.draw") }
                    Toggle(isOn: $preferences.showsButtons) { Label("Buttons under the card", systemImage: "circle.grid.2x1.fill") }
                    Toggle(isOn: $preferences.soundsOn) { Label("Swipe sounds", systemImage: "speaker.wave.2") }
                    Button { preferences.tutorialSeen = false } label: { Label("Show the tutorial again", systemImage: "questionmark.circle") }
                        .disabled(!preferences.tutorialSeen)
                }
                Section {
                    NavigationLink { ProtectionView() } label: { Label("Protected favourites and albums", systemImage: "lock") }
                    NavigationLink { RemindersView() } label: { Label("Reminders", systemImage: "bell") }
                        .accessibilityIdentifier("reminders")
                    NavigationLink { StatsView() } label: { Label("Stats", systemImage: "chart.bar") }
                        .accessibilityIdentifier("stats")
                }
                Section {
                    ShortcutsLink().shortcutsLinkStyle(.automatic)
                } header: {
                    Text("Widgets, Siri and Control Center")
                } footer: {
                    Text("Hold your Home Screen to add a widget: On this day, your goal, or free space. The quick round button is in Control Center's gallery. You can also say \u{201C}Start a round in SlideToDelete\u{201D}.")
                }
            }
            .navigationTitle("Tools")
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
                        ForEach(SwipeAction.allCases, id: \.self) { action in
                            Label { Text(action.title) } icon: { Image(systemName: action.symbol) }.tag(Optional(action))
                        }
                    } label: {
                        Label { Text(direction.title) } icon: { Image(systemName: direction.symbol) }
                    }
                }
            } footer: {
                Text("Choosing an action that another direction already has swaps the two. Shrink makes a smaller copy after you close the deck; of a Live Photo it keeps the still picture.")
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
