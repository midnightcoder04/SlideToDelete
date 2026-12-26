import SlideCore
import SwiftUI

/// Shown when a deck has run out: what was decided, and where to go next.
struct FinishedView: View {
    let model: SwipeModel
    @Binding var reviewing: Bool
    let close: () -> Void
    @State private var popped = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var isEmpty: Bool { model.stats.itemCount == 0 }
    private var skipped: Int { model.stats.undecidedCount }

    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                Image(systemName: isEmpty ? "photo" : "checkmark.seal.fill")
                    .font(.system(size: 84))
                    .foregroundStyle(isEmpty ? AnyShapeStyle(.secondary) : AnyShapeStyle(SwipeAction.keep.color.gradient))
                    .symbolEffect(.bounce, value: popped)
                    .scaleEffect(popped || reduceMotion ? 1 : 0.4)
                    .accessibilityHidden(true)
                Text(isEmpty ? "Nothing here" : "All sorted").font(.largeTitle.bold())
                Text(isEmpty ? "This deck has no photos or videos." : "You have been through everything in this deck.").foregroundStyle(.secondary)
                if model.recap.kept + model.recap.listed > 0 { recap }
                actions.padding(.top, 8)
            }
            .multilineTextAlignment(.center)
            .padding(24)
            .frame(maxWidth: 520)
            .frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .scrollBounceBehavior(.basedOnSize)
        .overlay { if model.celebrates { Confetti() } }
        .sensoryFeedback(.success, trigger: model.celebrates) { _, now in now }
        .onAppear { withAnimation(.spring(response: 0.5, dampingFraction: 0.5)) { popped = true } }
    }

    private var recap: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) { figures }.fixedSize(horizontal: false, vertical: true)
            VStack(spacing: 12) { figures }
        }
    }

    @ViewBuilder private var figures: some View {
        Figure(value: model.recap.kept.formatted(), label: "kept", color: SwipeAction.keep.color)
        Figure(value: model.recap.listed.formatted(), label: "on the delete list", color: SwipeAction.delete.color)
        if model.recap.listedBytes > 0 { Figure(value: model.recap.listedBytes.sizeText, label: "to clear", color: .brandFill) }
    }

    private struct Figure: View {
        let value: String
        let label: LocalizedStringResource
        let color: Color

        var body: some View {
            VStack(spacing: 2) {
                Text(value).font(.title2.bold()).monospacedDigit().foregroundStyle(color.mix(with: .primary, by: 0.25)).fixedSize()
                Text(label).font(.footnote).foregroundStyle(.secondary)
            }
            .padding(.vertical, 14).padding(.horizontal, 10)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(color.opacity(0.13), in: .rect(cornerRadius: 18))
            .accessibilityElement(children: .combine)
        }
    }

    private var actions: some View {
        VStack(spacing: 12) {
            if model.recap.listed > 0 {
                Button { reviewing = true } label: { Text("Open Review").frame(maxWidth: .infinity) }
                    .buttonStyle(.glassProminent).tint(.brandFill)
            }
            if model.deck == .round {
                Button { Task { await model.anotherRound() } } label: { Text("Another round of \(model.preferences.roundSize)").frame(maxWidth: .infinity) }
                    .buttonStyle(.glass)
            }
            if skipped > 0 {
                Button { Task { await model.bringBackSkipped() } } label: { Text("Bring back \(skipped) skipped").frame(maxWidth: .infinity) }
                    .buttonStyle(.glass)
            }
            if model.canUndo {
                Button { model.undo(in: CGSize(width: 400, height: 700)) } label: { Text("Undo last swipe").frame(maxWidth: .infinity) }.buttonStyle(.glass)
            }
            Button(action: close) { Text("Back to decks").frame(maxWidth: .infinity) }.buttonStyle(.glass)
        }
        .controlSize(.large)
        .frame(maxWidth: 340)
    }
}
