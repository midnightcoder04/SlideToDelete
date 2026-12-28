import PhotosUI
import SlideCore
import SwiftUI

/// Browse's title: which photos the app works with, and the way to change that.
struct AlbumScopeTitle: View {
    let subtitle: String
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences

    var body: some View {
        Button {
            if model.access == .limited { Task { await model.choosePhotos() } } else { model.isChoosingAlbums = true }
        } label: {
            VStack(spacing: 0) {
                HStack(spacing: 4) {
                    title.font(.headline)
                    Image(systemName: "chevron.down").font(.caption2.weight(.bold)).foregroundStyle(.secondary)
                }
                if !subtitle.isEmpty { Text(subtitle).font(.caption).foregroundStyle(.secondary).monospacedDigit() }
            }
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityHint(model.access == .limited ? "Share more photos with the app" : "Choose albums")
        .accessibilityIdentifier("albumScope")
    }

    private var title: Text {
        if model.access == .limited { return Text("Some photos") }
        guard let scope = preferences.albumScope else { return Text("All photos") }
        if scope == [AlbumScope.loose] { return Text("Not in an album") }
        return Text("^[\(scope.count) album](inflect: true)")
    }
}

/// Limits the whole app to some albums. All photos is where everyone starts.
struct AlbumScopeSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences
    @Environment(\.dismiss) private var dismiss
    /// Nil: all photos.
    @State private var chosen: Set<String>?
    @State private var choices: [Choice]?

    fileprivate nonisolated struct Choice: Identifiable, Sendable {
        let id: String, title: String, count: Int, cover: String?
    }

    var body: some View {
        NavigationStack {
            List {
                row("All photos", detail: nil, cover: nil, isOn: chosen == nil) { chosen = nil }
                    .accessibilityIdentifier("scope-all")
                Section {
                    ForEach(choices ?? []) { choice in
                        row(choice.id == AlbumScope.loose ? "Not in an album" : "\(choice.title)", detail: choice.count, cover: choice.cover, isOn: chosen?.contains(choice.id) == true) { toggle(choice.id) }
                            .accessibilityIdentifier("scope-\(choice.id == AlbumScope.loose ? choice.id : choice.title)")
                    }
                } header: {
                    Text("Only these albums")
                } footer: {
                    Text("The app leaves all other photos alone, and takes them off the delete list. What you kept is remembered.")
                }
            }
            .overlay { if choices == nil { ProgressView() } }
            .navigationTitle("Photos to sort")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Done", systemImage: "checkmark", role: .confirm) { apply() }.accessibilityIdentifier("scopeDone") }
            }
        }
        .presentationDetents([.medium, .large])
        .task {
            chosen = preferences.albumScope
            let found = await Self.load()
            choices = found
            // Albums deleted in Photos since cannot be unticked, so they are dropped here.
            if let old = chosen {
                let left = old.intersection(found.map(\.id))
                chosen = left.isEmpty ? nil : left
            }
        }
    }

    private func row(_ title: LocalizedStringKey, detail: Int?, cover: String?, isOn: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                if let cover { Thumbnail(assetID: cover).frame(width: 44, height: 44).clipShape(.rect(cornerRadius: 8)) }
                VStack(alignment: .leading) {
                    Text(title)
                    if let detail { Text("^[\(detail) item](inflect: true)").font(.footnote).foregroundStyle(.secondary) }
                }
                Spacer()
                if isOn { Image(systemName: "checkmark").fontWeight(.semibold).foregroundStyle(.tint) }
            }
            .contentShape(.rect)
        }
        .foregroundStyle(.primary)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }

    private func toggle(_ id: String) {
        var next = chosen ?? []
        if next.remove(id) == nil { next.insert(id) }
        chosen = next.isEmpty ? nil : next
    }

    private func apply() {
        if chosen != preferences.albumScope {
            preferences.albumScope = chosen
            Task { [model] in await model.syncNow() }
        }
        dismiss()
    }

    @concurrent private static func load() async -> [Choice] {
        let albums = PhotoLibrary.userAlbums()
        let filed = Set(albums.flatMap(\.assetIDs))
        var loose = 0
        var cover: String?
        let options = PHFetchOptions()
        options.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: true)]
        PHAsset.fetchAssets(with: options).enumerateObjects { asset, _, _ in
            if !filed.contains(asset.localIdentifier) {
                loose += 1
                cover = asset.localIdentifier
            }
        }
        let named = albums.filter { !$0.assetIDs.isEmpty }
            .map { Choice(id: $0.collectionID, title: $0.title, count: $0.assetIDs.count, cover: $0.assetIDs.last) }
            .sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
        return (loose > 0 ? [Choice(id: AlbumScope.loose, title: "", count: loose, cover: cover)] : []) + named
    }
}

extension AppModel {
    /// iOS's own list, for people who shared only some photos.
    func choosePhotos() async {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first { $0.activationState == .foregroundActive }
        guard let root = scene?.keyWindow?.rootViewController else { return }
        _ = await PHPhotoLibrary.shared().presentLimitedLibraryPicker(from: root)
        await syncNow()
    }
}
