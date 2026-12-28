import SlideCore
import SwiftUI

/// Chooses the album "Add to album" uses from now on.
struct AlbumPicker: View {
    @Environment(AppModel.self) private var app
    @Environment(Preferences.self) private var preferences
    @Environment(\.dismiss) private var dismiss
    @State private var albums: [AlbumRecord]?
    @State private var naming = false
    @State private var name = ""
    @State private var failed = false

    var body: some View {
        NavigationStack {
            List {
                Button("New album", systemImage: "plus") { naming = true }
                Section {
                    ForEach(albums ?? [], id: \.collectionID) { album in
                        Button {
                            preferences.albumID = album.collectionID
                            dismiss()
                        } label: {
                            HStack {
                                if let cover = album.assetIDs.last { Thumbnail(assetID: cover).frame(width: 48, height: 48).clipShape(.rect(cornerRadius: 8)) }
                                VStack(alignment: .leading) {
                                    Text(album.title)
                                    Text("^[\(album.assetIDs.count) item](inflect: true)").font(.footnote).foregroundStyle(.secondary)
                                }
                                Spacer()
                                if preferences.albumID == album.collectionID { Image(systemName: "checkmark").foregroundStyle(.tint) }
                            }
                        }
                        .foregroundStyle(.primary)
                    }
                } footer: {
                    Text("Swipe the card again after choosing. The photo stays in your library and is also shown in the album.")
                }
            }
            .overlay { if albums == nil { ProgressView() } }
            .navigationTitle("Add to which album?")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
            .task { albums = await Self.load() }
            .alert("New album", isPresented: $naming) {
                TextField("Album name", text: $name)
                Button("Cancel", role: .cancel) {}
                Button("Create") { create() }
            }
            .alert("The album could not be created.", isPresented: $failed) {}
        }
        .presentationDetents([.medium, .large])
    }

    @concurrent private static func load() async -> [AlbumRecord] { PhotoLibrary.userAlbums() }

    private func create() {
        let title = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return }
        Task {
            do {
                preferences.albumID = try await PhotoLibrary.createAlbum(named: title)
                await app.syncNow()
                dismiss()
            } catch { failed = true }
        }
    }
}

/// Prepares the original files, then shows the system share sheet.
struct ShareSheet: View {
    let assetIDs: [String]
    @State private var urls: [URL]?
    @State private var failed = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Group {
            if let urls {
                ActivityView(urls: urls).ignoresSafeArea()
            } else if failed {
                ContentUnavailableView("Can't share this item", systemImage: "exclamationmark.triangle", description: Text("The original could not be loaded. If it is in iCloud, check your connection."))
            } else {
                ProgressView("Preparing")
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay(alignment: .topLeading) {
            // Once it is there, the share sheet has its own.
            if urls == nil {
                Button("Close", systemImage: "xmark") { dismiss() }
                    .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large).padding(16)
            }
        }
        .presentationDetents([.medium, .large])
        .task { do { urls = try await PhotoLibrary.exportForSharing(assetIDs) } catch { failed = true } }
    }

    private struct ActivityView: UIViewControllerRepresentable {
        let urls: [URL]
        func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: urls, applicationActivities: nil) }
        func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
    }
}
