import SwiftUI
import UIKit.UIGestureRecognizerSubclass

/// A tap with a chosen number of taps and fingers. SwiftUI's own tap gesture cannot ask for two fingers.
struct MultiTap: UIGestureRecognizerRepresentable {
    var taps = 1
    var fingers = 1
    var isEnabled = true
    let action: () -> Void

    func makeUIGestureRecognizer(context: Context) -> ShortTapRecognizer {
        let recognizer = ShortTapRecognizer()
        recognizer.numberOfTapsRequired = taps
        recognizer.numberOfTouchesRequired = fingers
        recognizer.isEnabled = isEnabled
        return recognizer
    }

    func updateUIGestureRecognizer(_ recognizer: ShortTapRecognizer, context: Context) {
        recognizer.numberOfTapsRequired = taps
        recognizer.isEnabled = isEnabled
    }

    func handleUIGestureRecognizerAction(_ recognizer: ShortTapRecognizer, context: Context) {
        if recognizer.state == .ended { action() }
    }
}

/// UIKit has no time limit for a tap, so letting go after a hold would count as one.
final class ShortTapRecognizer: UITapGestureRecognizer {
    private var began: TimeInterval = 0

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        began = event.timestamp
        super.touchesBegan(touches, with: event)
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        if event.timestamp - began >= Hold.delay { state = .failed } else { super.touchesEnded(touches, with: event) }
    }
}

/// Reports where a hold starts, then nil when it ends, and lets a drag begin meanwhile.
struct Hold: UIGestureRecognizerRepresentable {
    static let delay = 0.35

    var isEnabled = true
    let changed: (CGPoint?) -> Void

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
    }

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UILongPressGestureRecognizer {
        let recognizer = UILongPressGestureRecognizer()
        recognizer.minimumPressDuration = Self.delay
        recognizer.delegate = context.coordinator
        recognizer.isEnabled = isEnabled
        return recognizer
    }

    func updateUIGestureRecognizer(_ recognizer: UILongPressGestureRecognizer, context: Context) { recognizer.isEnabled = isEnabled }

    func handleUIGestureRecognizerAction(_ recognizer: UILongPressGestureRecognizer, context: Context) {
        switch recognizer.state {
        case .began: changed(context.converter.localLocation)
        case .ended, .cancelled, .failed: changed(nil)
        default: break
        }
    }
}
