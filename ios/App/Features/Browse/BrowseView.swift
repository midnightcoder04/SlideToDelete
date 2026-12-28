import SlideCore
import SwiftUI

struct BrowseView: View {
    @Environment(AppModel.self) private var app
    @State private var model: BrowseModel
    @State private var filtering = false
    @State private var saving = false
    @State private var name = ""
    @State private var search = ""
    @State private var open: OpenDeck?
    @State private var saved: [SavedFilter] = []
    @State private var managing = false
    @State private var copying: SharedItems?
    @AppStorage("browse.level") private var level = 1
    @Namespace private var zoom

    init(app: AppModel) { _model = State(initialValue: BrowseModel(store: app.browse)) }

    private struct Watch: Equatable { let query: BrowseQuery, paused: Bool }

    var body: some View {
        NavigationStack {
            BrowseGrid(model: model, app: app, version: model.version, selection: model.selection, isSelecting: model.isSelecting, level: $level)
                .ignoresSafeArea()
                .overlay { placeholder }
                .overlay(alignment: .bottom) { toast }
                .navigationTitle(model.isSelecting ? "\(model.selection.count) selected" : "Browse")
                .navigationSubtitle(model.isSelecting ? subtitle : "")
                .toolbarTitleDisplayMode(.inline)
                .searchable(text: $search, prompt: "Search file names")
                .toolbar { if model.isSelecting { selectionTools } else { tools } }
                .toolbarVisibility(model.isSelecting ? .hidden : .automatic, for: .tabBar)
        }
        // Counting again after every swipe would cost the deck its frames.
        .task(id: Watch(query: model.query, paused: app.isDeckOpen)) { if !app.isDeckOpen { await model.observe() } }
        .task {
            do { for try await value in app.browse.savedFilters() { saved = value } } catch { print("Filters stopped: \(error)") }
        }
        .task(id: search) {
            try? await Task.sleep(for: .milliseconds(250))
            if !Task.isCancelled { model.query.filter.name = search }
        }
        .sheet(isPresented: $filtering) { FilterSheet(filter: $model.query.filter, count: model.rows?.count ?? 0).inApp(app) }
        .sheet(isPresented: $managing) { SavedFiltersSheet(saved: saved) { load($0) }.inApp(app) }
        .sheet(item: $copying) { items in NavigationStack { CopyView(only: Set(items.assetIDs)) }.inApp(app) }
        .sheet(item: $model.sharing) { ShareSheet(assetIDs: $0.assetIDs) }
        .alert("Save filter", isPresented: $saving) {
            TextField("Name", text: $name)
            Button("Cancel", role: .cancel) {}
            Button("Save") { save() }.disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
        } message: { Text("It also becomes a deck on the Swipe tab.") }
        .swipeCover($open, in: zoom, app: app)
    }

    private var subtitle: String {
        if model.isSelecting { return model.selection.isEmpty ? String(localized: "Tap or drag over pictures") : model.selectedBytes.sizeText }
        guard let rows = model.rows else { return "" }
        return String(AttributedString(localized: "^[\(rows.count) item](inflect: true), \(model.totalBytes.sizeText)").characters)
    }

    @ViewBuilder private var placeholder: some View {
        if let rows = model.rows {
            if rows.isEmpty {
                ContentUnavailableView {
                    Label("Nothing here", systemImage: "photo.on.rectangle")
                } description: {
                    Text(isFiltered ? "Nothing matches these filters." : "No photos or videos found yet.")
                } actions: {
                    if isFiltered { Button("Clear filters", action: clear).buttonStyle(.glass) } else if app.preferences.albumScope != nil {
                        Button("Choose albums") { app.isChoosingAlbums = true }.buttonStyle(.glass)
                    }
                }
            }
        } else {
            ProgressView()
        }
    }

    private var isFiltered: Bool { model.query.filter != BrowseFilter() }

    // MARK: Toolbars

    @ToolbarContentBuilder private var tools: some ToolbarContent {
        ToolbarItem(placement: .principal) { AlbumScopeTitle(subtitle: subtitle) }
        ToolbarItem(placement: .topBarLeading) {
            Button("Swipe these", systemImage: "hand.draw") { swipeThese() }.disabled(model.rows?.isEmpty != false)
        }
        ToolbarItem(placement: .topBarTrailing) {
            Button("Select") { model.isSelecting = true }.disabled(model.rows?.isEmpty != false).accessibilityIdentifier("browseSelect")
        }
        ToolbarSpacer(.fixed, placement: .topBarTrailing)
        ToolbarItemGroup(placement: .topBarTrailing) {
            Button("Filters", systemImage: "line.3.horizontal.decrease") { filtering = true }
                .badge(model.query.filter.activeCount)
                .accessibilityIdentifier("browseFilters")
            Menu("More", systemImage: "ellipsis") {
                Picker("Sort", selection: $model.query.order) {
                    ForEach([DeckOrder.newest, .oldest, .largest, .smallest, .longest, .name], id: \.self) { Text($0.title).tag($0) }
                }
                .pickerStyle(.menu)
                Section {
                    if !saved.isEmpty {
                        Menu("Saved filters", systemImage: "bookmark") {
                            ForEach(saved) { filter in Button(filter.name) { load(filter) } }
                            Divider()
                            Button("Edit saved filters", systemImage: "pencil") { managing = true }
                        }
                    }
                    Button("Save this filter", systemImage: "bookmark.fill") {
                        name = ""
                        saving = true
                    }
                    .disabled(!isFiltered)
                    if isFiltered { Button("Clear filters", systemImage: "xmark", action: clear) }
                }
            }
            .accessibilityIdentifier("browseMore")
        }
    }

    @ToolbarContentBuilder private var selectionTools: some ToolbarContent {
        let count = model.rows?.count ?? 0
        let ids = Array(model.selection)
        ToolbarItem(placement: .topBarLeading) {
            Button(model.selection.count == count ? "Select none" : "Select all") { model.selection = model.selection.count == count ? [] : Set(model.index.keys) }
        }
        ToolbarItem(placement: .topBarTrailing) { Button("Done", systemImage: "checkmark", role: .confirm) { model.isSelecting = false }.accessibilityIdentifier("browseDone") }
        ToolbarItem(placement: .bottomBar) {
            Button("Share", systemImage: "square.and.arrow.up") {
                model.sharing = SharedItems(assetIDs: ids.prefix(SharedItems.limit).compactMap { model.row($0)?.assetID })
            }
            .disabled(ids.isEmpty || ids.count > SharedItems.limit)
        }
        ToolbarItem(placement: .bottomBar) { Button("Copy to a drive", systemImage: "externaldrive") { copying = SharedItems(assetIDs: ids.compactMap { model.row($0)?.assetID }) }.disabled(ids.isEmpty) }
        ToolbarSpacer(.flexible, placement: .bottomBar)
        ToolbarItem(placement: .bottomBar) { Button("Keep") { finish { model.keep(ids) } }.disabled(ids.isEmpty) }
        ToolbarSpacer(.flexible, placement: .bottomBar)
        ToolbarItem(placement: .bottomBar) {
            Button("Add to the delete list", systemImage: "trash", role: .destructive) { finish { model.stage(ids) } }
                .disabled(ids.isEmpty)
                .accessibilityIdentifier("browseDelete")
        }
    }

    private func finish(_ work: () -> Void) {
        work()
        model.isSelecting = false
    }

    @ViewBuilder private var toast: some View {
        if let toast = model.toast {
            HStack(spacing: 14) {
                Text(toast.text).font(.subheadline.weight(.medium))
                if let change = toast.change { Button("Undo") { model.undo(change) }.fontWeight(.bold).accessibilityIdentifier("browseUndo") }
            }
            .padding(.horizontal, 20).padding(.vertical, 14)
            .glassEffect()
            .padding(.bottom, 16).padding(.horizontal)
            .transition(.move(edge: .bottom).combined(with: .opacity))
        }
    }

    // MARK: Actions

    private func clear() {
        search = ""
        model.query.filter = BrowseFilter()
    }

    private func load(_ filter: SavedFilter) {
        search = filter.query.filter.name
        model.query = filter.query
    }

    private func save() {
        let query = model.query
        Task { try? await app.browse.save(query, name: name) }
    }

    private func swipeThese() {
        let query = model.query
        Task {
            guard let id = try? await app.browse.deck(for: query) else { return }
            open = OpenDeck(DeckEntry(id: id, name: String(localized: "From Browse"), itemCount: 0, undecidedCount: 0))
        }
    }
}

extension DeckOrder {
    var title: LocalizedStringResource {
        switch self {
        case .newest: "Newest first"
        case .oldest: "Oldest first"
        case .largest, .largestHere: "Largest first"
        case .smallest: "Smallest first"
        case .longest: "Longest videos first"
        case .name: "Name"
        case .random: "Random"
        }
    }
}

private struct SavedFiltersSheet: View {
    let saved: [SavedFilter]
    let load: (SavedFilter) -> Void
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var renaming: SavedFilter?
    @State private var name = ""

    var body: some View {
        NavigationStack {
            List {
                ForEach(saved) { filter in
                    Button(filter.name) {
                        load(filter)
                        dismiss()
                    }
                    .foregroundStyle(.primary)
                    .swipeActions {
                        Button("Delete", role: .destructive) { Task { try? await app.browse.delete(filter.id) } }
                        Button("Rename") {
                            name = filter.name
                            renaming = filter
                        }
                    }
                }
            }
            .overlay { if saved.isEmpty { ContentUnavailableView("No saved filters", systemImage: "bookmark") } }
            .navigationTitle("Saved filters")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
            .alert("Rename filter", isPresented: Binding { renaming != nil } set: { if !$0 { renaming = nil } }) {
                TextField("Name", text: $name)
                Button("Cancel", role: .cancel) {}
                Button("Rename") {
                    if let id = renaming?.id, !name.trimmingCharacters(in: .whitespaces).isEmpty { Task { try? await app.browse.rename(id, to: name) } }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
