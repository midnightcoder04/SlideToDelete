import SlideCore
import SwiftUI

/// Copy originals to a USB drive or another folder, then offer to put them on the delete list.
struct CopyView: View {
    /// Set when opened for a selection.
    var only: Set<String>?
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var filter = BrowseFilter()
    @State private var rows: [BrowseRow]?
    @State private var isFiltering = false
    @State private var isPicking = false
    @State private var message: String?

    private var copier: DriveCopier { model.copier }

    var body: some View {
        let rows = rows ?? []
        let bytes = rows.reduce(0) { $0 + ($1.sizeBytes ?? 0) }
        Form {
            if copier.isRunning { running } else if let end = copier.end { result(end) } else {
                Section {
                    LabeledContent("To copy") { Text("^[\(rows.count) item](inflect: true), \(bytes.sizeText)").monospacedDigit() }
                    if only == nil { Button("Choose by date, album or kind", systemImage: "line.3.horizontal.decrease") { isFiltering = true } }
                } footer: {
                    Text("Files are sorted into a folder for each month. Edited pictures are saved with their original, and Live Photos with their clip.")
                }
                Section {
                    Button { pick() } label: { Text("Choose the drive or folder").fontWeight(.semibold).frame(maxWidth: .infinity) }
                        .disabled(rows.isEmpty).accessibilityIdentifier("pickDrive")
                } footer: {
                    Text("Every file is read back from the drive and compared. Originals that are only in iCloud are downloaded first.")
                }
            }
        }
        .navigationTitle("Copy to a drive")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { if only != nil { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } } }
        .task(id: filter) {
            let found = (try? await model.browse.currentRows(BrowseQuery(filter: filter, order: .oldest))) ?? []
            self.rows = only.map { ids in found.filter { ids.contains($0.assetID) } } ?? found
        }
        .sheet(isPresented: $isFiltering) { FilterSheet(filter: $filter, count: rows.count).inApp(model) }
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.folder]) { picked in
            switch picked {
            case .success(let folder): start(folder)
            case .failure(let error): message = error.localizedDescription
            }
        }
        .alert("That folder can't be used", isPresented: Binding { message != nil } set: { if !$0 { message = nil } }) {} message: { Text(message ?? "") }
    }

    private func pick() {
        #if DEBUG
        if let folder = TestFolder.url { return start(folder) }
        #endif
        isPicking = true
    }

    private func start(_ folder: URL) {
        copier.start((rows ?? []).map { .init(id: $0.id, assetID: $0.assetID, bytes: $0.sizeBytes ?? 0) }, to: folder)
    }

    private var running: some View {
        Section {
            VStack(alignment: .leading, spacing: 10) {
                Text("\(copier.done) of \(copier.total) copied and checked").font(.headline).monospacedDigit().contentTransition(.numericText())
                ProgressView(value: copier.fraction)
            }
            .animation(.smooth, value: copier.done)
            Button("Stop", role: .destructive) { copier.stop() }
        } footer: {
            Text("Leave the drive plugged in. You can use other apps meanwhile.")
        }
    }

    private func result(_ end: DriveCopier.End) -> some View {
        Section {
            Label {
                Text("\(copier.copied.count) copied and checked").font(.headline)
            } icon: { Image(systemName: end == .finished && copier.failedCount == 0 ? "checkmark.circle.fill" : "exclamationmark.circle.fill").foregroundStyle(end == .finished ? SwipeAction.keep.color : .orange) }
                .accessibilityIdentifier("copyResult")
            switch end {
            case .finished: if copier.failedCount > 0 { Text("\(copier.failedCount) could not be copied. They stay on this device.") }
            case .stopped: Text("Stopped. Start again to copy the rest; files already there are recognised.")
            case .driveGone: Text("The drive is no longer connected. What is listed here arrived safely.")
            case .full: Text("The drive is full. What is listed here arrived safely.")
            }
            if !copier.copied.isEmpty {
                Button("Put these on the delete list", systemImage: "trash") {
                    let ids = copier.copied
                    copier.clear()
                    Task {
                        _ = try? await model.browse.stage(ids, source: .copied)
                        if only == nil { model.isReviewing = true } else { dismiss() }
                    }
                }
                .tint(SwipeAction.delete.color).accessibilityIdentifier("stageCopied")
            }
            Button("Done") { copier.clear() }
        } footer: {
            if !copier.copied.isEmpty { Text("Nothing is deleted until you confirm in Review.") }
        }
    }
}

#if DEBUG
/// The system's folder picker can't be driven by tests, so they use a folder of the app.
enum TestFolder {
    static var url: URL? {
        guard ProcessInfo.processInfo.arguments.contains("-testFolder") else { return nil }
        let folder = URL.documentsDirectory.appending(path: "drive", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder
    }

    static func fill() {
        guard let url else { return }
        for (name, text) in [("Report.pdf", "same"), ("Report copy.pdf", "same"), ("Notes.txt", "different")] { try? Data(text.utf8).write(to: url.appending(path: name)) }
        try? Data(count: 25_000_000).write(to: url.appending(path: "Backup.zip"))
    }
}
#endif
