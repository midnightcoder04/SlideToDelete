import SwiftUI

@main
struct SlideToDeleteApp: App {
    @State private var model: AppModel
    @Environment(\.scenePhase) private var phase

    init() {
        let model = AppModel.live()
        _model = State(initialValue: model)
        Shrinker.registerNightly { await model.runNightly() } stop: { model.shrinker.pause() }
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .environment(model.preferences)
                .task(id: phase) { if phase == .active { await model.start() } }
        }
    }
}
