import SlideCore
import SwiftUI

/// A flat list of findings: tick what can go, or swipe through them.
struct ResultView: View {
    let topic: CleanupTopic
    @Environment(AppModel.self) private var model
    @State private var picked: Set<Int64> = []
    @State private var sensitivity: Double
    @State private var age = AgeRule.days30
    @State private var open: OpenDeck?
    @Namespace private var zoom

    init(topic: CleanupTopic) {
        self.topic = topic
        _sensitivity = State(initialValue: topic == .dark ? Sensitivity.darkDefault : Sensitivity.blurDefault)
    }

    private var items: [SmartItem] {
        guard let snapshot = model.smart else { return [] }
        return switch topic {
        case .blurry: snapshot.blurry(sensitivity)
        case .dark: snapshot.dark(sensitivity)
        case .screenshots: SmartSnapshot.older(snapshot.screenshots, than: age)
        case .recordings: SmartSnapshot.older(snapshot.recordings, than: age)
        default: topic.items(in: snapshot)
        }
    }

    var body: some View {
        let items = items
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(topic.hint).font(.subheadline).foregroundStyle(.secondary)
                controls
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 6)], spacing: 6) {
                    ForEach(items) { item in
                        PickCell(item: item, isPicked: picked.contains(item.id)) { picked.formSymmetricDifference([item.id]) }
                            .contextMenu {} preview: { GridPreview(assetID: item.assetID).frame(width: 340, height: 420) }
                    }
                }
            }
            .padding()
        }
        .overlay { if items.isEmpty { ContentUnavailableView("Nothing to clean up here", systemImage: "checkmark.seal") } }
        .safeAreaInset(edge: .bottom) {
            if !items.isEmpty { PickBar(picked: items.filter { picked.contains($0.id) }) { swipe(items) } stage: { stage(items) } }
        }
        .navigationTitle(Text(topic.title))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            let ids = Set(items.map(\.id))
            Button(picked.isSuperset(of: ids) ? "Select none" : "Select all") { picked = picked.isSuperset(of: ids) ? [] : ids }.disabled(items.isEmpty)
        }
        .swipeCover($open, in: zoom, app: model)
        .sensoryFeedback(.selection, trigger: picked)
    }

    @ViewBuilder private var controls: some View {
        switch topic {
        case .blurry, .dark:
            HStack {
                Text("Fewer").font(.footnote).foregroundStyle(.secondary)
                Slider(value: $sensitivity).accessibilityLabel("Sensitivity")
                Text("More").font(.footnote).foregroundStyle(.secondary)
            }
        case .screenshots, .recordings:
            Picker("Age", selection: $age) {
                Text("Over 30 days").tag(AgeRule.days30)
                Text("Over 6 months").tag(AgeRule.months6)
                Text("Over 1 year").tag(AgeRule.year1)
            }
            .pickerStyle(.segmented)
        default: EmptyView()
        }
    }

    private func stage(_ items: [SmartItem]) {
        let ids = items.map(\.id).filter(picked.contains)
        picked = []
        Task { _ = try? await model.browse.stage(ids, source: .cleanup) }
    }

    private func swipe(_ items: [SmartItem]) {
        Task {
            guard let query = try? await model.smartStore.storeSet(topic.key, ids: items.map(\.id)), let id = try? await model.browse.deck(for: query) else { return }
            open = OpenDeck(DeckEntry(id: id, name: String(localized: topic.title), itemCount: items.count, undecidedCount: items.count))
        }
    }
}
