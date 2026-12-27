import SlideCore
import SwiftUI

/// A deck to open, and the tile it grows out of.
struct OpenDeck: Identifiable, Equatable {
    let deck: DeckEntry
    let source: String

    var id: DeckID { deck.id }

    init(_ deck: DeckEntry, from source: String? = nil) {
        self.deck = deck
        self.source = source ?? deck.id.key
    }
}

extension View {
    /// For everything presented: a sheet or cover can be drawn before it inherits the environment (seen on a Mac), which is fatal.
    func inApp(_ app: AppModel) -> some View { environment(app).environment(app.preferences) }

    func swipeCover(_ open: Binding<OpenDeck?>, in zoom: Namespace.ID, app: AppModel) -> some View {
        fullScreenCover(item: open) { opened in
            SwipeView(deck: opened.id, title: opened.deck.title, app: app)
                .navigationTransition(.zoom(sourceID: opened.source, in: zoom))
                .inApp(app)
        }
    }
}

struct DeckListView: View {
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences
    @State private var open: OpenDeck?
    @State private var query = ""
    @State private var nothingLeft = false
    @Namespace private var zoom
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        NavigationStack {
            Group {
                if let shelf = model.shelf {
                    let decks = DeckArranger.arrange(shelf, query: query, sort: preferences.deckSort, hideFinished: preferences.hidesFinished, title: \.title)
                    if decks.isEmpty { nothingFound } else { list(decks, shelf) }
                } else {
                    ProgressView()
                }
            }
            .navigationTitle("Swipe")
            .searchable(text: $query, prompt: "Search decks")
            .toolbar { ToolbarItem(placement: .primaryAction) { sortMenu } }
        }
        #if DEBUG
        .task(id: model.shelf == nil) { if FrameProbe.isAsked, let all = model.shelf?.builtIns.first { open = OpenDeck(all) } }
        #endif
        .swipeCover($open, in: zoom, app: model)
        .alert("Everything is sorted", isPresented: $nothingLeft) {} message: { Text("There is nothing left to pick from. New photos and videos show up here by themselves.") }
    }

    private func list(_ decks: ArrangedDecks, _ shelf: DeckShelf) -> some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 14) {
                if query.isEmpty {
                    if let unfinished = shelf.unfinished {
                        DeckRow(deck: unfinished, caption: "Continue where you left off") { open = OpenDeck(unfinished, from: "continue") }
                            .matchedTransitionSource(id: "continue", in: zoom)
                    }
                    quickButtons(shelf)
                }
                if let today = decks.onThisDay {
                    DeckRow(deck: today, caption: "From earlier years") { open = OpenDeck(today) }
                        .matchedTransitionSource(id: today.id.key, in: zoom)
                        .accessibilityIdentifier("deck-on_this_day")
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: typeSize.isAccessibilitySize ? 300 : 158), spacing: 14)], spacing: 14) {
                    ForEach(decks.builtIns) { deck in tile(deck) }
                }
                if !decks.saved.isEmpty {
                    SectionTitle("Saved filters")
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: typeSize.isAccessibilitySize ? 300 : 158), spacing: 14)], spacing: 14) {
                        ForEach(decks.saved) { deck in tile(deck) }
                    }
                }
                if !decks.albums.isEmpty {
                    SectionTitle("Albums")
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: typeSize.isAccessibilitySize ? 300 : 158), spacing: 14)], spacing: 14) {
                        ForEach(decks.albums) { deck in tile(deck) }
                    }
                }
                if !decks.months.isEmpty {
                    SectionTitle("Months", detail: "\(decks.monthsDone) of \(decks.monthsTotal) done")
                    ForEach(decks.months) { group in months(group) }
                }
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
    }

    private func tile(_ deck: DeckEntry) -> some View {
        Button { open = OpenDeck(deck) } label: { DeckTile(deck: deck) }
            .buttonStyle(PressableStyle())
            .matchedTransitionSource(id: deck.id.key, in: zoom)
            .accessibilityIdentifier("deck-\(deck.id.key)")
    }

    @ViewBuilder private func months(_ group: MonthGroup) -> some View {
        if let year = group.year {
            HStack {
                Text(verbatim: String(year)).font(.headline)
                Spacer()
                Text("\(group.done) of \(group.total)").font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
            }
            .padding(.top, 4)
            .accessibilityElement(children: .combine)
        }
        LazyVGrid(columns: [GridItem(.adaptive(minimum: typeSize.isAccessibilitySize ? 200 : 104), spacing: 10)], spacing: 10) {
            ForEach(group.months) { deck in
                Button { open = OpenDeck(deck) } label: { MonthTile(deck: deck, showsYear: group.year == nil) }
                    .buttonStyle(PressableStyle())
                    .matchedTransitionSource(id: deck.id.key, in: zoom)
                    .accessibilityIdentifier("deck-\(deck.id.key)")
            }
        }
    }

    private func quickButtons(_ shelf: DeckShelf) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) { quick(shelf) }
            VStack(spacing: 12) { quick(shelf) }
        }
        .buttonStyle(.glass)
        .buttonBorderShape(.capsule)
        .controlSize(.large)
    }

    @ViewBuilder private func quick(_ shelf: DeckShelf) -> some View {
        Menu {
            Section("A few random photos and videos. How many?") {
                ForEach([10, 25, 50], id: \.self) { size in Button("\(size) items") { startRound(size) } }
            }
        } label: {
            Label("Quick round", systemImage: "bolt.fill").lineLimit(1).frame(maxWidth: .infinity)
        }
        .matchedTransitionSource(id: DeckID.round.key, in: zoom)
        .accessibilityIdentifier("quickRound")
        Button {
            var generator = SystemRandomNumberGenerator()
            if let deck = DeckArranger.surprise(shelf, using: &generator) { open = OpenDeck(deck, from: "surprise") } else { nothingLeft = true }
        } label: {
            Label("Surprise me", systemImage: "dice.fill").lineLimit(1).frame(maxWidth: .infinity)
        }
        .matchedTransitionSource(id: "surprise", in: zoom)
        .accessibilityIdentifier("surprise")
    }

    private func startRound(_ size: Int) {
        preferences.roundSize = size
        Task {
            let count = (try? await model.swipes.startRound(size: size)) ?? 0
            if count > 0 { open = OpenDeck(DeckEntry(id: .round, itemCount: count, undecidedCount: count)) } else { nothingLeft = true }
        }
    }

    private var sortMenu: some View {
        @Bindable var preferences = preferences
        return Menu("Sort", systemImage: "arrow.up.arrow.down") {
            Picker("Sort albums and months", selection: $preferences.deckSort) {
                ForEach(DeckSort.allCases, id: \.self) { Text($0.title).tag($0) }
            }
            Toggle("Hide finished", systemImage: "eye.slash", isOn: $preferences.hidesFinished)
        }
        .accessibilityIdentifier("deckSort")
    }

    @ViewBuilder private var nothingFound: some View {
        if query.isEmpty {
            ContentUnavailableView {
                Label("All sorted", systemImage: "checkmark.seal.fill")
            } description: {
                Text("Every deck is finished and hidden.")
            } actions: {
                Button("Show finished decks") { preferences.hidesFinished = false }.buttonStyle(.glass)
            }
        } else {
            ContentUnavailableView.search(text: query)
        }
    }
}

extension DeckSort {
    var title: LocalizedStringResource {
        switch self {
        case .standard: "Default order"
        case .date: "Newest first"
        case .name: "Name"
        case .size: "Largest first"
        case .left: "Most left to sort"
        }
    }
}

struct SectionTitle: View {
    let title: LocalizedStringResource
    var detail: LocalizedStringResource?

    init(_ title: LocalizedStringResource, detail: LocalizedStringResource? = nil) {
        self.title = title
        self.detail = detail
    }

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title).font(.title2.bold())
            Spacer()
            if let detail { Text(detail).font(.subheadline).foregroundStyle(.secondary).monospacedDigit() }
        }
        .padding(.top, 12)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }
}

/// Gives way a little under the finger.
struct PressableStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.96 : 1)
            .animation(.spring(response: 0.3, dampingFraction: 0.55), value: configuration.isPressed)
    }
}

/// A wide card for a deck that is offered right now.
struct DeckRow: View {
    let deck: DeckEntry
    let caption: LocalizedStringResource
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                Group {
                    if let cover = deck.coverAssetID { Thumbnail(assetID: cover) } else { Image(systemName: deck.id.symbol).font(.title2).foregroundStyle(.tint) }
                }
                .frame(width: 60, height: 60)
                .clipShape(.rect(cornerRadius: 14))
                VStack(alignment: .leading, spacing: 2) {
                    Text(caption).font(.footnote).foregroundStyle(.secondary)
                    Text(deck.title).font(.headline)
                    Text(deck.statusText).font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Image(systemName: "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
            }
            .padding(12)
            .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 24))
            .contentShape(.rect)
        }
        .buttonStyle(PressableStyle())
        .accessibilityElement(children: .combine)
    }
}

private struct DeckTile: View {
    let deck: DeckEntry
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            if let cover = deck.coverAssetID { Thumbnail(assetID: cover) } else { Rectangle().fill(.tint.opacity(0.25)) }
            LinearGradient(colors: [.black.opacity(0.1), .black.opacity(0.35), .black.opacity(0.8)], startPoint: .top, endPoint: .bottom)
            VStack(alignment: .leading, spacing: 4) {
                Text(deck.title).font(.headline).multilineTextAlignment(.leading).lineLimit(3)
                Text(deck.statusText).font(.subheadline).monospacedDigit().opacity(0.9)
                ProgressView(value: deck.progress).tint(.white)
            }
            .foregroundStyle(.white)
            .padding(14)
        }
        .aspectRatio(typeSize.isAccessibilitySize ? 1.3 : 0.82, contentMode: .fit)
        .overlay(alignment: .topTrailing) {
            Image(systemName: deck.isFinished && deck.itemCount > 0 ? "checkmark.circle.fill" : deck.id.symbol)
                .font(.headline).foregroundStyle(.white)
                .padding(10).background(.black.opacity(0.35), in: .circle).padding(10)
        }
        .clipShape(.rect(cornerRadius: 24, style: .continuous))
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

/// One square of the month checklist: a ring that fills up, then a tick.
private struct MonthTile: View {
    let deck: DeckEntry
    let showsYear: Bool

    private var name: String {
        guard case .month(let year, let month) = deck.id else { return deck.title }
        return DeckID.date(year, month).formatted(showsYear ? .dateTime.month(.abbreviated).year() : .dateTime.month(.wide))
    }

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            if let cover = deck.coverAssetID { Thumbnail(assetID: cover) }
            LinearGradient(colors: [.black.opacity(0.15), .black.opacity(0.75)], startPoint: .top, endPoint: .bottom)
            VStack(alignment: .leading, spacing: 0) {
                Text(name).font(.subheadline.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
                Text(deck.isFinished ? "Done" : "\(deck.undecidedCount) left").font(.caption).monospacedDigit().opacity(0.9)
            }
            .foregroundStyle(.white)
            .padding(10)
        }
        .aspectRatio(1, contentMode: .fit)
        .saturation(deck.isFinished ? 0.25 : 1)
        .overlay(alignment: .topTrailing) { mark.padding(8) }
        .clipShape(.rect(cornerRadius: 18, style: .continuous))
        .contentShape(.rect)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(deck.title)
        .accessibilityValue(Text(deck.statusText))
    }

    @ViewBuilder private var mark: some View {
        if deck.isFinished {
            Image(systemName: "checkmark.circle.fill").font(.title3).foregroundStyle(.white, SwipeAction.keep.color)
        } else if deck.progress > 0 {
            ZStack {
                Circle().stroke(.white.opacity(0.35), lineWidth: 3)
                Circle().trim(from: 0, to: deck.progress).stroke(.white, style: StrokeStyle(lineWidth: 3, lineCap: .round)).rotationEffect(.degrees(-90))
            }
            .frame(width: 18, height: 18)
        }
    }
}
