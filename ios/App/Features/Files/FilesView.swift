import SlideCore
import SwiftUI

/// Duplicate and large files in a folder the user picks. Works outside Photos, so deleting is confirmed right here.
struct FilesView: View {
    @State private var folder: URL?
    @State private var isPicking = false
    @State private var isScanning = false
    @State private var counted = 0
    @State private var report: FolderReport?
    @State private var picked: Set<URL> = []
    @State private var isAsking = false
    @State private var message: String?
    @State private var scan: Task<Void, Never>?

    private var files: [FoundFile] {
        guard let report else { return [] }
        var seen = Set<URL>()
        return (report.copies.flatMap(\.files) + report.largest).filter { picked.contains($0.url) && seen.insert($0.url).inserted }
    }

    var body: some View {
        List {
            if isScanning {
                HStack(spacing: 12) { ProgressView(); Text(counted > 0 ? "\(counted) files so far" : "Looking through the folder").monospacedDigit() }
            } else if let report, let folder {
                Section {
                    LabeledContent(folder.lastPathComponent) { Text("^[\(report.fileCount) file](inflect: true), \(report.totalBytes.sizeText)") }
                    Button("Choose another folder", systemImage: "folder") { pick() }
                } footer: { if report.unreadCount > 0 { Text("\(report.unreadCount) files are only in iCloud or could not be opened, and were not checked.") } }
                if !report.copies.isEmpty {
                    Section {
                        ForEach(report.copies) { group in ForEach(group.files) { row($0, stays: !picked.contains($0.url)) { toggle($0, in: group) } } }
                    } header: {
                        HStack {
                            Text("Identical files")
                            Spacer()
                            Button("Tick all extra copies") { picked.formUnion(report.copies.flatMap { $0.files.dropFirst().map(\.url) }) }.font(.footnote).accessibilityIdentifier("tickCopies")
                        }
                    } footer: { Text("One of each always stays.") }
                }
                if !report.largest.isEmpty {
                    Section("Largest files") { ForEach(report.largest) { row($0) { file in toggle(file, in: report.copies.first { $0.files.contains(file) }) } } }
                }
                if report.copies.isEmpty, report.largest.isEmpty { ContentUnavailableView("Nothing to clean up here", systemImage: "checkmark.seal") }
            } else {
                ContentUnavailableView {
                    Label("Clean up a folder", systemImage: "folder")
                } description: {
                    Text("Pick a folder in Files, such as Downloads. Only that folder is read, and nothing leaves your device.")
                } actions: {
                    Button("Choose a folder") { pick() }.buttonStyle(.glassProminent).tint(.brandFill).controlSize(.large).accessibilityIdentifier("pickFolder")
                }
                .listRowBackground(Color.clear)
            }
        }
        .navigationTitle("Files")
        .navigationBarTitleDisplayMode(.inline)
        .safeAreaInset(edge: .bottom) {
            if !files.isEmpty {
                Button { isAsking = true } label: {
                    Text("Delete ^[\(files.count) file](inflect: true) (\(files.reduce(0) { $0 + $1.bytes }.sizeText))").fontWeight(.semibold).frame(maxWidth: .infinity)
                }
                .buttonStyle(.glassProminent).tint(SwipeAction.delete.color).controlSize(.extraLarge)
                .frame(maxWidth: 560).padding(.horizontal).padding(.bottom, 8).accessibilityIdentifier("deleteFiles")
            }
        }
        .confirmationDialog("Delete ^[\(files.count) file](inflect: true)?", isPresented: $isAsking, titleVisibility: .visible) {
            Button("Delete", role: .destructive) { Task { await delete() } }
        } message: { Text("They go to Recently Deleted in Files where that is possible. On USB drives and some other places they are gone at once.") }
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.folder]) { if case .success(let url) = $0 { start(url) } }
        .alert("Files", isPresented: Binding { message != nil } set: { if !$0 { message = nil } }) {} message: { Text(message ?? "") }
        .sensoryFeedback(.selection, trigger: picked)
        .onDisappear { scan?.cancel() }
    }

    private func row(_ file: FoundFile, stays: Bool = false, toggle: @escaping (FoundFile) -> Void) -> some View {
        let isPicked = picked.contains(file.url)
        return Button { toggle(file) } label: {
            HStack(spacing: 12) {
                Image(systemName: isPicked ? "checkmark.circle.fill" : "circle").font(.title2).foregroundStyle(isPicked ? AnyShapeStyle(SwipeAction.delete.color) : AnyShapeStyle(.tertiary))
                VStack(alignment: .leading, spacing: 1) {
                    Text(file.name).lineLimit(2)
                    Text("\(file.bytes.sizeText), \(file.modified.formatted(date: .abbreviated, time: .omitted)), \(file.url.deletingLastPathComponent().lastPathComponent)").font(.footnote).foregroundStyle(.secondary)
                }
            }
        }
        .foregroundStyle(.primary)
        .accessibilityValue(isPicked ? "Ticked" : "Not ticked")
        .accessibilityIdentifier("file-\(file.name)")
    }

    /// Never ticks every copy: the last one left is swapped with another.
    private func toggle(_ file: FoundFile, in group: FolderReport.Copies?) {
        if picked.remove(file.url) != nil { return }
        if let group, group.files.allSatisfy({ $0 == file || picked.contains($0.url) }), let other = group.files.first(where: { $0 != file }) { picked.remove(other.url) }
        picked.insert(file.url)
    }

    private func pick() {
        #if DEBUG
        if let test = TestFolder.url {
            TestFolder.fill()
            return start(test)
        }
        #endif
        isPicking = true
    }

    private func start(_ url: URL) {
        scan?.cancel()
        (folder, report, picked, counted, isScanning) = (url, nil, [], 0, true)
        scan = Task {
            let isOpen = url.startAccessingSecurityScopedResource()
            defer { if isOpen { url.stopAccessingSecurityScopedResource() } }
            let found = try? await FolderReport.scan(url) { n in Task { @MainActor in counted = max(counted, n) } }
            guard !Task.isCancelled else { return }
            report = found
            isScanning = false
        }
    }

    private func delete() async {
        guard let folder, let report else { return }
        let jobs = files.map { file in (file, report.copies.first { $0.files.contains(file) }?.files.first { !picked.contains($0.url) }) }
        let isOpen = folder.startAccessingSecurityScopedResource()
        defer { if isOpen { folder.stopAccessingSecurityScopedResource() } }
        let gone = await Self.remove(jobs)
        self.report?.remove(gone)
        picked.subtract(gone)
        if gone.count < jobs.count { message = String(localized: "\(jobs.count - gone.count) files stayed, because they changed or could not be deleted.") }
    }

    /// Each file is checked again right before it goes.
    @concurrent nonisolated private static func remove(_ jobs: [(FoundFile, FoundFile?)]) async -> Set<URL> {
        var gone = Set<URL>()
        for (file, keeper) in jobs where FolderReport.isSafeToDelete(file, keeping: keeper) {
            do {
                do { try FileManager.default.trashItem(at: file.url, resultingItemURL: nil) } catch { try FileManager.default.removeItem(at: file.url) }
                gone.insert(file.url)
            } catch { print("Not deleted: \(error)") }
        }
        return gone
    }
}
