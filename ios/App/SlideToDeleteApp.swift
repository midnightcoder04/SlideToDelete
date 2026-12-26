import SwiftUI

@main
struct SlideToDeleteApp: App {
    @State private var model = AppModel.live()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .environment(model.preferences)
                .task(id: phase) { if phase == .active { await model.start() } }
        }
    }
}
