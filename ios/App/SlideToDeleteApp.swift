import SwiftUI

@main
struct SlideToDeleteApp: App {
    @State private var model: AppModel
    @Environment(\.scenePhase) private var phase

    init() {
        let model = AppModel.live()
        _model = State(initialValue: model)
        Shrinker.registerNightly { await model.runNightly() } stop: { model.shrinker.pause() }
        BackgroundRefresh.register { await model.runRefresh() }
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .environment(model.preferences)
                .onOpenURL { if let route = Route(url: $0) { Router.shared.route = route } }
                .task(id: phase) { if phase == .active { await model.start() } }
        }
    }
}
