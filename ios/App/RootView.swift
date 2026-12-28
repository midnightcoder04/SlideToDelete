import SlideCore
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
    @State private var deck: OpenDeck?
    @State private var isCleaningUp = false
    @State private var nothingLeft = false
    /// Goes up to close everything that covers the tabs.
    @State private var resets = 0
    @Namespace private var zoom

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
        .id(resets)
        .sheet(isPresented: $model.isReviewing) { ReviewView().inApp(model) }
        .sheet(isPresented: $model.isChoosingAlbums) { AlbumScopeSheet().inApp(model) }
        .sheet(isPresented: $isCleaningUp) {
            NavigationStack {
                CleanupView().toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { isCleaningUp = false } } }
            }
            .inApp(model)
        }
        .swipeCover($deck, in: zoom, app: model)
        .alert("Everything is sorted", isPresented: $nothingLeft) {}
        .task(id: Router.shared.route) { await follow() }
        #if DEBUG
        .onAppear { if FrameProbe.isAsked { tab = .swipe } }
        .task {
            // "-openLater <link>": as if a widget was tapped while something else is open.
            guard let link = UserDefaults.standard.string(forKey: "openLater").flatMap(URL.init) else { return }
            let wait = UserDefaults.standard.integer(forKey: "openLaterAfter")
            try? await Task.sleep(for: .seconds(wait > 0 ? wait : 9))
            Router.shared.route = Route(url: link)
        }
        #endif
    }

    /// Opens what a widget, Siri or a reminder asked for.
    private func follow() async {
        guard let route = Router.shared.route else { return }
        if isCovered {
            deck = nil
            model.isReviewing = false
            model.isChoosingAlbums = false
            isCleaningUp = false
            try? await Task.sleep(for: .milliseconds(50))
            resets += 1
            for _ in 0..<60 where isCovered { try? await Task.sleep(for: .milliseconds(50)) }
        }
        guard !Task.isCancelled else { return }
        switch route {
        case .home: tab = .home
        case .review: model.isReviewing = true
        case .cleanup: isCleaningUp = true
        case .deck(let key): if let id = DeckID(key: key) { deck = OpenDeck(DeckEntry(id: id, itemCount: 0, undecidedCount: 0)) }
        case .round:
            let count = (try? await model.swipes.startRound(size: model.preferences.roundSize)) ?? 0
            if count > 0 { deck = OpenDeck(DeckEntry(id: .round, itemCount: count, undecidedCount: count)) } else { nothingLeft = true }
        }
        Router.shared.route = nil
    }

    private var isCovered: Bool {
        UIApplication.shared.connectedScenes.contains { ($0 as? UIWindowScene)?.keyWindow?.rootViewController?.presentedViewController != nil }
    }
}
