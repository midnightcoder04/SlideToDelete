import SlideCore
import SwiftUI

struct DeckListView: View {
    private struct OpenDeck: Identifiable { let id: DeckID }

    @Environment(AppModel.self) private var model
    @State private var open: OpenDeck?
    @Namespace private var zoom
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: typeSize.isAccessibilitySize ? 300 : 158), spacing: 14)], spacing: 14) {
                    ForEach(model.overviews, id: \.id) { deck in
                        Button { open = OpenDeck(id: deck.id) } label: { DeckTile(deck: deck) }
                            .buttonStyle(.plain)
                            .matchedTransitionSource(id: deck.id, in: zoom)
                            .accessibilityIdentifier("deck-\(deck.id.key)")
                    }
                }
                .padding()
            }
            .navigationTitle("Swipe")
            .overlay { if model.overviews.isEmpty { ProgressView() } }
        }
        #if DEBUG
        .task { if FrameProbe.isAsked { open = OpenDeck(id: .all) } }
        #endif
        .fullScreenCover(item: $open) { deck in
            SwipeView(deck: deck.id, app: model)
                .navigationTransition(.zoom(sourceID: deck.id, in: zoom))
        }
    }
}

private struct DeckTile: View {
    let deck: SwipeStore.DeckOverview
    @Environment(\.dynamicTypeSize) private var typeSize

    private var isDone: Bool { deck.stats.itemCount > 0 && deck.stats.undecidedCount == 0 }
    private var progress: Double {
        deck.stats.itemCount == 0 ? 0 : Double(deck.stats.itemCount - deck.stats.undecidedCount) / Double(deck.stats.itemCount)
    }

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            if let cover = deck.cover { Thumbnail(assetID: cover.assetID) } else { Rectangle().fill(.tint.opacity(0.25)) }
            LinearGradient(colors: [.black.opacity(0.1), .black.opacity(0.35), .black.opacity(0.8)], startPoint: .top, endPoint: .bottom)
            VStack(alignment: .leading, spacing: 4) {
                Text(deck.id.title).font(.headline).multilineTextAlignment(.leading)
                Text(status).font(.subheadline).monospacedDigit().opacity(0.9)
                ProgressView(value: progress).tint(.white)
            }
            .foregroundStyle(.white)
            .padding(14)
        }
        .aspectRatio(typeSize.isAccessibilitySize ? 1.3 : 0.82, contentMode: .fit)
        .overlay(alignment: .topTrailing) {
            Image(systemName: isDone ? "checkmark.circle.fill" : deck.id.symbol)
                .font(.headline).foregroundStyle(.white)
                .padding(10).background(.black.opacity(0.35), in: .circle).padding(10)
        }
        .clipShape(.rect(cornerRadius: 24, style: .continuous))
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }

    private var status: LocalizedStringResource {
        if deck.stats.itemCount == 0 { return "Empty" }
        return isDone ? "All sorted" : "\(deck.stats.undecidedCount) left"
    }
}
