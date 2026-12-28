import SlideCore
import SwiftUI

/// The only screen that deletes. Unticked items are kept instead.
struct ReviewView: View {
    private struct Finished { let count: Int, bytes: Int64, unknownSizes: Bool, left: Int }

    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var items: [MediaItem]?
    @State private var kept: Set<Int64> = []
    @State private var working = false
    @State private var finished: Finished?
    @State private var message: String?

    private var selected: [MediaItem] { (items ?? []).filter { !kept.contains($0.id) } }

    var body: some View {
        NavigationStack {
            Group {
                if let finished {
                    done(finished)
                } else if let items {
                    if items.isEmpty {
                        ContentUnavailableView("Nothing to review", systemImage: "checkmark.circle", description: Text("Items you swipe to delete wait here until you confirm."))
                    } else {
                        grid(items)
                    }
                } else {
                    ProgressView()
                }
            }
            .navigationTitle("Review")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close", systemImage: "xmark") { dismiss() }.disabled(working)
                }
                if finished == nil, let items, !items.isEmpty {
                    ToolbarItem(placement: .primaryAction) {
                        Button(kept.isEmpty ? "Select none" : "Select all") { kept = kept.isEmpty ? Set(items.map(\.id)) : [] }.disabled(working)
                    }
                }
            }
        }
        .interactiveDismissDisabled(working)
        .task(id: model.libraryVersion) { await load() }
        .onDisappear {
            guard finished == nil, !kept.isEmpty else { return }
            let ids = Array(kept)
            Task { try? await model.swipes.keepInstead(ids) }
        }
        .alert("Not deleted", isPresented: Binding { message != nil } set: { if !$0 { message = nil } }) {} message: { Text(message ?? "") }
    }

    private func load() async {
        guard finished == nil, !working else { return }
        items = (try? await model.swipes.staged()) ?? []
    }

    private func grid(_ items: [MediaItem]) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Ticked items will be deleted. Tap one to keep it, or hold it to see it large.")
                    .font(.subheadline).foregroundStyle(.secondary)
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 6)], spacing: 6) {
                    ForEach(items) { item in cell(item) }
                }
            }
            .padding()
        }
        .safeAreaInset(edge: .bottom) { footer }
    }

    private func cell(_ item: MediaItem) -> some View {
        let isSelected = !kept.contains(item.id)
        return Button {
            if isSelected { kept.insert(item.id) } else { kept.remove(item.id) }
        } label: {
            Thumbnail(assetID: item.assetID)
                .aspectRatio(1, contentMode: .fit)
                .overlay(alignment: .bottomLeading) {
                    HStack(spacing: 3) {
                        if item.type == .video { Image(systemName: "play.fill") }
                        Text(item.sizeText)
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.white)
                    .shadow(color: .black, radius: 2)
                    .padding(7)
                }
                .opacity(isSelected ? 1 : 0.45)
                .overlay(alignment: .topTrailing) {
                    Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                        .font(.title2)
                        .foregroundStyle(.white, isSelected ? SwipeAction.delete.color : .clear)
                        .shadow(color: .black.opacity(0.5), radius: 2)
                        .padding(6)
                }
                .clipShape(.rect(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .disabled(working)
        .contextMenu {
            Button(isSelected ? "Keep this" : "Delete this", systemImage: isSelected ? "checkmark" : "trash") {
                if isSelected { kept.insert(item.id) } else { kept.remove(item.id) }
            }
        } preview: {
            LargePreview(item: item)
        }
        .accessibilityLabel(item.spokenText)
        .accessibilityValue(isSelected ? "Will be deleted" : "Will be kept")
        .accessibilityIdentifier("reviewItem")
    }

    private var footer: some View {
        let bytes = selected.compactMap(\.sizeBytes).reduce(0, +)
        return VStack(spacing: 10) {
            Text(selected.isEmpty ? "Nothing will be deleted. You are keeping everything here." : "They go to Recently Deleted for up to 30 days. iOS does not let apps skip it: to free the space now, empty it in Photos afterwards. If you use iCloud Photos, they are deleted from all your devices.")
                .font(.footnote)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            Button(role: selected.isEmpty ? nil : .destructive) { Task { await commit() } } label: {
                Group {
                    if working { ProgressView() } else if selected.isEmpty { Text("Keep all") } else { Text("Delete ^[\(selected.count) item](inflect: true) (\(bytes.sizeText))") }
                }
                .fontWeight(.semibold)
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .tint(selected.isEmpty ? .brandFill : SwipeAction.delete.color)
            .controlSize(.extraLarge)
            .disabled(working)
            .accessibilityIdentifier("reviewConfirm")
        }
        .padding()
        .frame(maxWidth: 560)
        .frame(maxWidth: .infinity)
        .background(.bar)
    }

    private func done(_ result: Finished) -> some View {
        ContentUnavailableView {
            Label("\(result.count) moved to Recently Deleted", systemImage: "checkmark.circle.fill")
        } description: {
            VStack(spacing: 12) {
                Text("Up to \(result.bytes.sizeText)\(result.unknownSizes ? "+" : "") comes back once Recently Deleted is emptied. iOS does that by itself after about 30 days.")
                Text("To restore something, or to empty it now, open Photos and go to Recently Deleted.")
                if result.left > 0 { Text("\(result.left) could not be deleted and are still on the list.") }
            }
        } actions: {
            Button("Done") { dismiss() }.buttonStyle(.glassProminent).tint(.brandFill).controlSize(.large)
        }
    }

    private func commit() async {
        working = true
        defer { working = false }
        do {
            if !kept.isEmpty {
                try await model.swipes.keepInstead(Array(kept))
                items?.removeAll { kept.contains($0.id) }
                kept = []
            }
            var targets = items ?? []
            guard !targets.isEmpty else { return dismiss() }
            // An original goes only while its smaller copy is really there.
            let copies = try await model.shrinker.store.copies(ofOriginals: targets.map(\.id))
            if !copies.isEmpty {
                let present = await PhotoLibrary.existing(copies.values.flatMap(\.self))
                let alone = Set(copies.filter { $0.value.allSatisfy { !present.contains($0) } }.keys)
                if !alone.isEmpty {
                    try await model.swipes.keepInstead(Array(alone))
                    items?.removeAll { alone.contains($0.id) }
                    targets.removeAll { alone.contains($0.id) }
                    message = String(localized: "^[\(alone.count) original](inflect: true) stayed, because the smaller copy is no longer in your library.")
                    guard !targets.isEmpty else { return }
                }
            }
            let origins = try await model.stats.origins(of: targets.map(\.id))
            switch try await PhotoLibrary.delete(targets.map(\.assetID)) {
            case .cancelled: break // everything stays on the list
            case .deleted(let ids):
                let gone = Set(ids)
                let removed = targets.filter { gone.contains($0.assetID) }
                let bytes = removed.compactMap(\.sizeBytes).reduce(0, +)
                try await model.library.remove(assetIDs: ids)
                try await model.stats.recordCleanup(of: removed, origins: origins)
                finished = Finished(count: removed.count, bytes: bytes, unknownSizes: removed.contains { $0.sizeBytes == nil }, left: targets.count - removed.count)
            }
        } catch {
            message = String(localized: "The items are still on the delete list. \(error.localizedDescription)")
        }
    }
}

private struct LargePreview: View {
    let item: MediaItem
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Color.black
            if let image { Image(uiImage: image).resizable().scaledToFit() }
        }
        .aspectRatio(CGFloat(max(1, item.width)) / CGFloat(max(1, item.height)), contentMode: .fit)
        .frame(minWidth: 300)
        .task {
            for await result in ImageLoader.images(assetID: item.assetID, pixels: CGSize(width: 1400, height: 1400), fill: false, allowDownload: false) { image = result.image }
        }
    }
}
