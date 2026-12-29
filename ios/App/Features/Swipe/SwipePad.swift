import SlideCore
import SwiftUI

/// What each swipe does, laid out like the gesture itself: a card with a label on every side. Tapping a label lists the
/// actions for that direction; after a choice the card shows that swipe once. Used by Tools and the welcome screens.
struct SwipePad: View {
    @Binding var actions: SwipeActionMap
    @State private var shown: SwipeDirection?
    /// Counts the choices, so choosing the same direction again shows it again.
    @State private var choices = 0
    @State private var travel: CGFloat = 0
    @State private var isStamped = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var action: SwipeAction? { shown.flatMap(actions.action(for:)) }

    var body: some View {
        VStack(spacing: 10) {
            label(.up)
            HStack(spacing: 10) {
                label(.left).frame(maxWidth: .infinity)
                card.zIndex(1)
                label(.right).frame(maxWidth: .infinity)
            }
            .zIndex(1)
            label(.down)
        }
        .frame(maxWidth: .infinity)
        .task(id: choices) { await play() }
    }

    private func label(_ direction: SwipeDirection) -> some View {
        let current = actions.action(for: direction)
        return Menu {
            Picker(selection: binding(direction)) {
                ForEach(SwipeAction.allCases, id: \.self) { action in
                    Label { Text(action.title) } icon: { Image(systemName: action.symbol) }.tag(Optional(action))
                }
                Text("Nothing").tag(SwipeAction?.none)
            } label: {
                Text(direction.title)
            }
        } label: {
            VStack(spacing: 5) {
                HStack(spacing: 5) {
                    if direction != .right { arrow(direction) }
                    Image(systemName: current?.symbol ?? "minus")
                        .font(.system(size: 14, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 32, height: 32).background(current?.color ?? .gray, in: .circle)
                    // The arrow stands on the side it points to.
                    if direction == .right { arrow(direction) }
                }
                Text(current?.title ?? "Nothing")
                    .font(.footnote.weight(.semibold)).foregroundStyle(.primary)
                    .multilineTextAlignment(.center).lineLimit(3).minimumScaleFactor(0.8)
            }
            .padding(8)
            .frame(minWidth: 92, minHeight: 64)
            .background(Color(.tertiarySystemFill), in: .rect(cornerRadius: 16, style: .continuous))
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityAddTraits(.isButton)
        .accessibilityLabel(Text(direction.title))
        .accessibilityValue(Text(current?.title ?? "Nothing"))
        .accessibilityIdentifier("pad-\(direction.rawValue)")
    }

    private func arrow(_ direction: SwipeDirection) -> some View {
        Image(systemName: direction.symbol).font(.footnote.weight(.bold)).foregroundStyle(.secondary)
    }

    private var card: some View {
        let way = shown?.vector ?? .zero
        return RoundedRectangle(cornerRadius: 20, style: .continuous)
            .fill(LinearGradient(colors: [.teal, .blue], startPoint: .topLeading, endPoint: .bottomTrailing))
            .overlay {
                if isStamped, let action {
                    Image(systemName: action.symbol).font(.system(size: 26, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 58, height: 58).background(action.color, in: .circle)
                        .transition(.scale(scale: 0.6).combined(with: .opacity))
                } else {
                    Image(systemName: "mountain.2.fill").font(.system(size: 36)).foregroundStyle(.white.opacity(0.85))
                }
            }
            .frame(width: 104, height: 138)
            .shadow(color: .black.opacity(0.18), radius: 8, y: 4)
            .rotationEffect(.degrees(way.width * travel * 9))
            .offset(x: way.width * travel * 62, y: way.height * travel * 62)
            .accessibilityHidden(true)
    }

    private func binding(_ direction: SwipeDirection) -> Binding<SwipeAction?> {
        Binding { actions.action(for: direction) } set: { action in
            actions = actions.assigning(action, to: direction)
            shown = direction
            choices += 1
        }
    }

    /// Swipes towards `shown` and comes back. Without an action the card does not move, as in a deck.
    private func play() async {
        travel = 0
        isStamped = false
        guard choices > 0, action != nil else { return }
        // The menu closes first.
        guard (try? await Task.sleep(for: .seconds(0.35))) != nil else { return }
        withAnimation(.spring(response: 0.45, dampingFraction: 0.75)) {
            travel = reduceMotion ? 0 : 1
            isStamped = true
        }
        guard (try? await Task.sleep(for: .seconds(0.95))) != nil else { return }
        withAnimation(.spring(response: 0.45, dampingFraction: 0.8)) {
            travel = 0
            isStamped = false
        }
    }
}
