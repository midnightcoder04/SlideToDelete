import SwiftUI

/// iOS's swipe from the screen's edge, for full-screen views that have no navigation bar to provide it.
struct EdgeBack: UIGestureRecognizerRepresentable {
    /// Touches this close to the edge belong to the way back, not to what is under them.
    static let width: CGFloat = 20

    let action: () -> Void

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
    }

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UIScreenEdgePanGestureRecognizer {
        let recognizer = UIScreenEdgePanGestureRecognizer()
        recognizer.edges = UIApplication.shared.userInterfaceLayoutDirection == .rightToLeft ? .right : .left
        recognizer.delegate = context.coordinator
        return recognizer
    }

    func handleUIGestureRecognizerAction(_ recognizer: UIScreenEdgePanGestureRecognizer, context: Context) {
        guard recognizer.state == .ended else { return }
        let sign: CGFloat = recognizer.edges == .right ? -1 : 1
        if recognizer.translation(in: recognizer.view).x * sign > 70 || recognizer.velocity(in: recognizer.view).x * sign > 500 { action() }
    }
}

extension View {
    func edgeBack(_ action: @escaping () -> Void) -> some View { gesture(EdgeBack(action: action)) }
}
