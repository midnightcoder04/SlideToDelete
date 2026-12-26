import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model

    private var showsIntro: Bool {
        #if DEBUG
        ProcessInfo.processInfo.arguments.contains("-showIntro")
        #else
        false
        #endif
    }

    var body: some View {
        if model.canUseLibrary, !showsIntro { MainTabs() } else { WelcomeView() }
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

struct BrowsePlaceholder: View {
    var body: some View {
        NavigationStack {
            ContentUnavailableView("Browse is coming", systemImage: "square.grid.2x2", description: Text("Filters, sorting and selecting many items arrive in a later build stage."))
                .navigationTitle("Browse")
        }
    }
}
