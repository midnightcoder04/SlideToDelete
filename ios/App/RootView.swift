import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if model.canUseLibrary { MainTabs() } else { AccessView() }
    }
}

enum AppTab: Hashable { case home, swipe, browse, tools }

struct MainTabs: View {
    @Environment(AppModel.self) private var model
    @State private var tab = AppTab.home
    @State private var reviewing = false

    var body: some View {
        TabView(selection: $tab) {
            Tab("Home", systemImage: "house.fill", value: .home) { HomeView(tab: $tab) }
            Tab("Swipe", systemImage: "hand.draw.fill", value: .swipe) { DeckListView() }
            Tab("Browse", systemImage: "square.grid.2x2.fill", value: .browse) { BrowsePlaceholder() }
            Tab("Tools", systemImage: "slider.horizontal.3", value: .tools) { ToolsView() }
        }
        .tabViewStyle(.sidebarAdaptable)
        .tabBarMinimizeBehavior(.onScrollDown)
        .tabViewBottomAccessory(isEnabled: model.staged.count > 0) {
            Button { reviewing = true } label: {
                HStack {
                    Image(systemName: "trash.fill").foregroundStyle(.red)
                    Text("Review \(model.staged.count)").fontWeight(.semibold)
                    Spacer()
                    Text(model.staged.sizeText).foregroundStyle(.secondary).monospacedDigit()
                }
                .padding(.horizontal)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("reviewPill")
        }
        .sheet(isPresented: $reviewing) { ReviewView() }
        #if DEBUG
        .onAppear { if FrameProbe.isAsked { tab = .swipe } }
        #endif
    }
}

struct AccessView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    private var denied: Bool { model.access == .denied || model.access == .restricted }

    var body: some View {
        VStack(spacing: 20) {
            Spacer()
            Image(systemName: "photo.stack.fill")
                .font(.system(size: 72))
                .foregroundStyle(.tint)
                .accessibilityHidden(true)
            Text("Free up space, one swipe at a time").font(.largeTitle.bold())
            Text(denied
                ? "Photo access is off. Turn it on in Settings, under Photos, and choose Full Access."
                : "SlideToDelete needs to see your photos and videos to help you sort them. They stay on your device, and nothing is deleted until you confirm.")
                .foregroundStyle(.secondary)
            Spacer()
            Button {
                if denied, let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } else { Task { await model.requestAccess() } }
            } label: {
                Text(denied ? "Open Settings" : "Continue").frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .tint(.brandFill)
            .controlSize(.extraLarge)
        }
        .multilineTextAlignment(.center)
        .padding(24)
        .frame(maxWidth: 520)
    }
}

struct BrowsePlaceholder: View {
    var body: some View {
        NavigationStack {
            ContentUnavailableView("Browse is coming", systemImage: "square.grid.2x2", description: Text("Filters, sorting and selecting many items arrive in a later build stage."))
                .navigationTitle("Browse")
        }
    }
}
