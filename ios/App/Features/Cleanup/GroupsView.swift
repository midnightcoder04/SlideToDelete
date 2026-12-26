import SlideCore
import SwiftUI

/// Duplicates and similar photos, group by group.
struct GroupsView: View {
    private struct Group: Identifiable, Equatable {
        let id: String
        let items: [SmartItem]
        let keeper: Int64
        let removable: [SmartItem]
    }

    private struct Comparing: Identifiable { let id: String, items: [SmartItem] }

    let topic: CleanupTopic
    @Environment(AppModel.self) private var model
    @State private var picked: Set<Int64> = []
    /// Groups already ticked once: a copy the user unticks stays unticked while more groups come in.
    @State private var seen: Set<String> = []
    /// Chosen by the user over the suggestion.
    @State private var keepers: [String: Int64] = [:]
    @State private var comparing: Comparing?

    private var groups: [Group] {
        guard let snapshot = model.smart else { return [] }
        if topic == .duplicates {
            return snapshot.duplicates.map { group in
                let keeper = keepers[group.id].flatMap { id in group.items.contains { $0.id == id } ? id : nil } ?? group.keeper
                return Group(id: group.id, items: group.items, keeper: keeper, removable: group.removable(keeping: keeper))
            }
        }
        return snapshot.similar.map { Group(id: "\($0.id)", items: $0.items, keeper: $0.best, removable: $0.allButBest) }
    }

    var body: some View {
        let groups = groups
        let all = groups.flatMap(\.items)
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                Text(topic.hint).font(.subheadline).foregroundStyle(.secondary)
                ForEach(groups) { group in section(group) }
            }
            .padding(.vertical)
            .safeAreaPadding(.horizontal)
        }
        .overlay { if groups.isEmpty { ContentUnavailableView("Nothing to clean up here", systemImage: "checkmark.seal") } }
        .safeAreaInset(edge: .bottom) { if !groups.isEmpty { PickBar(picked: all.filter { picked.contains($0.id) }) { stage(groups) } } }
        .navigationTitle(Text(topic.title))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if topic == .similar {
                Button("Keep only the best") { picked = Set(groups.flatMap(\.removable).map(\.id)) }.disabled(groups.isEmpty)
            }
        }
        .onChange(of: groups, initial: true) { _, new in
            guard topic == .duplicates else { return }
            let fresh = new.filter { !seen.contains($0.id) }
            seen.formUnion(fresh.map(\.id))
            picked.formUnion(fresh.flatMap(\.removable).map(\.id))
        }
        .sensoryFeedback(.selection, trigger: picked)
        .fullScreenCover(item: $comparing) { compare in
            CompareView(items: compare.items) { losers in
                picked.subtract(compare.items.map(\.id))
                picked.formUnion(losers)
            }
        }
    }

    private func section(_ group: Group) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(Date(timeIntervalSince1970: Double(group.items[0].createdMillis) / 1000).formatted(date: .abbreviated, time: .shortened)).font(.headline)
                Spacer()
                if topic == .similar {
                    Button("Compare") { comparing = Comparing(id: group.id, items: group.items) }
                        .buttonStyle(.bordered).buttonBorderShape(.capsule).controlSize(.small).accessibilityIdentifier("compare")
                }
            }
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(group.items) { item in
                        PickCell(item: item, isPicked: picked.contains(item.id), badge: badge(item, group)) { toggle(item, group) }
                            .frame(width: 138)
                            .contextMenu {
                                Button(topic == .duplicates ? "Keep this copy" : "Keep only this one", systemImage: "checkmark") { keepOnly(item, group) }
                            } preview: { GridPreview(assetID: item.assetID).frame(width: 340, height: 420) }
                    }
                }
            }
            .scrollIndicators(.hidden)
            .scrollClipDisabled()
        }
    }

    private func badge(_ item: SmartItem, _ group: Group) -> LocalizedStringResource? {
        if item.id == group.keeper { return topic == .duplicates ? "Stays" : "Sharpest" }
        return item.isKept ? "Kept" : nil
    }

    /// Never ticks every copy of a file: the last one left becomes the keeper.
    private func toggle(_ item: SmartItem, _ group: Group) {
        if picked.contains(item.id) {
            picked.remove(item.id)
        } else if topic == .duplicates, group.items.allSatisfy({ $0.id == item.id || picked.contains($0.id) }) {
            guard let other = group.items.first(where: { $0.id != item.id && !$0.isProtected }) else { return }
            picked.remove(other.id)
            picked.insert(item.id)
            keepers[group.id] = other.id
        } else {
            picked.insert(item.id)
        }
    }

    private func keepOnly(_ item: SmartItem, _ group: Group) {
        if topic == .duplicates { keepers[group.id] = item.id }
        picked.formUnion(group.items.filter { $0.id != item.id && !$0.isSpared }.map(\.id))
        picked.remove(item.id)
    }

    private func stage(_ groups: [Group]) {
        let ids = groups.flatMap(\.items).map(\.id).filter(picked.contains)
        picked = []
        Task { _ = try? await model.browse.stage(ids) }
    }
}
