import SlideCore
import SwiftUI

/// Favourites and albums that can never be put on the delete list.
struct ProtectionView: View {
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences
    @State private var albums: [AlbumInfo]?
    @State private var removed = 0

    var body: some View {
        @Bindable var preferences = preferences
        Form {
            Section {
                Toggle(isOn: $preferences.protectsFavorites) { Label("Favourites", systemImage: "heart") }
            }
            Section {
                ForEach(albums ?? []) { album in
                    Toggle(isOn: Binding { album.isProtected } set: { set($0, album) }) {
                        HStack(spacing: 12) {
                            Group { if let cover = album.coverAssetID { Thumbnail(assetID: cover) } else { Rectangle().fill(.quaternary) } }
                                .frame(width: 44, height: 44).clipShape(.rect(cornerRadius: 8))
                            VStack(alignment: .leading) {
                                Text(album.title)
                                Text("^[\(album.itemCount) item](inflect: true)").font(.footnote).foregroundStyle(.secondary)
                            }
                        }
                    }
                    .accessibilityIdentifier("protect-\(album.title)")
                }
                if albums?.isEmpty == true { Text("You have no albums yet.").foregroundStyle(.secondary) }
            } header: {
                Text("Albums")
            } footer: {
                Text(removed > 0
                    ? "\(removed) taken off the delete list."
                    : "Protected items never appear in a deck and can't be put on the delete list.")
            }
        }
        .navigationTitle("Protected")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: preferences.protectsFavorites) { _, on in Task { try? await model.library.setProtectFavorites(on) } }
        .task { do { for try await value in model.browse.albums() { albums = value } } catch { print("Albums stopped: \(error)") } }
    }

    private func set(_ on: Bool, _ album: AlbumInfo) {
        Task { removed = (try? await model.browse.setProtected(on, album: album.id)) ?? 0 }
    }
}
