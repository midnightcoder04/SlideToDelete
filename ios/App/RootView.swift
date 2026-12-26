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

    var body: some View {
        @Bindable var model = model
        TabView(selection: $tab) {
            Tab("Home", systemImage: "house.fill", value: .home) { HomeView(tab: $tab) }
            Tab("Swipe", systemImage: "hand.draw.fill", value: .swipe) { DeckListView() }
            Tab("Browse", systemImage: "square.grid.2x2.fill", value: .browse) { BrowseView(app: model) }
            Tab("Tools", systemImage: "slider.horizontal.3", value: .tools) { ToolsView() }
        }
        .tabViewStyle(.sidebarAdaptable)
        .tabBarMinimizeBehavior(.onScrollDown)
        .tabViewBottomAccessory(isEnabled: model.staged.count > 0) {
            Button { model.isReviewing = true } label: {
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
        .sheet(isPresented: $model.isReviewing) { ReviewView() }
        #if DEBUG
        .onAppear { if FrameProbe.isAsked { tab = .swipe } }
        #endif
    }
}
