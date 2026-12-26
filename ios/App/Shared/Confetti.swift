import SlideCore
import SwiftUI

/// A short burst that falls and fades, once. Nothing is drawn with Reduce Motion on. Touches go through it.
struct Confetti: View {
    private struct Piece {
        let angle = Double.random(in: -.pi * 0.95 ... -.pi * 0.05)
        let speed = Double.random(in: 0.45...1.15)
        let spin = Double.random(in: -9...9)
        let size = Double.random(in: 7...13)
        let color = [SwipeAction.delete.color, SwipeAction.keep.color, SwipeAction.later.color, SwipeAction.album.color, Color(hex: 0xF5B301)].randomElement()!
        let isRound = Bool.random()
    }

    private static let length = 2.6
    @State private var pieces = (0..<90).map { _ in Piece() }
    @State private var start = Date.now
    @State private var isDone = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if !reduceMotion, !isDone {
            TimelineView(.animation) { timeline in
                Canvas { context, size in draw(timeline.date.timeIntervalSince(start), in: size, &context) }
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .ignoresSafeArea()
            .task {
                start = .now
                try? await Task.sleep(for: .seconds(Self.length))
                isDone = true
            }
        }
    }

    private func draw(_ t: Double, in size: CGSize, _ context: inout GraphicsContext) {
        guard t >= 0, t < Self.length else { return }
        let origin = CGPoint(x: size.width / 2, y: size.height * 0.42)
        let reach = min(size.width, size.height) * 1.1
        // Quick out, slowing in the air, while gravity takes over.
        let out = 1 - exp(-3.2 * t)
        context.opacity = min(1, (Self.length - t) / 0.8)
        for piece in pieces {
            var copy = context
            copy.translateBy(
                x: origin.x + cos(piece.angle) * reach * piece.speed * out,
                y: origin.y + sin(piece.angle) * reach * piece.speed * out + 190 * t * t
            )
            copy.rotate(by: .radians(piece.spin * t))
            // Turning over as it falls.
            copy.scaleBy(x: 1, y: 0.35 + 0.65 * abs(cos(piece.spin * t)))
            let box = CGRect(x: -piece.size / 2, y: -piece.size / 2, width: piece.size, height: piece.isRound ? piece.size : piece.size * 0.6)
            copy.fill(piece.isRound ? Path(ellipseIn: box) : Path(roundedRect: box, cornerRadius: 1.5), with: .color(piece.color))
        }
    }
}
