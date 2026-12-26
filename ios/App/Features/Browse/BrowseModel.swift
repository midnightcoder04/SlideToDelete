import SlideCore
import SwiftUI

/// What the browser shows and what is selected in it. The viewer uses it too, so both always agree.
@Observable
final class BrowseModel {
    struct Toast: Identifiable {
        let id = UUID()
        let text: String
        let change: BulkChange?
    }

    var query = BrowseQuery() { didSet { if query != oldValue { selection = [] } } }
    private(set) var rows: [BrowseRow]?
    private(set) var index: [Int64: Int] = [:]
    private(set) var totalBytes: Int64 = 0
    /// Goes up when the rows change, which is cheaper to compare than the rows.
    private(set) var version = 0
    var isSelecting = false { didSet { if !isSelecting { selection = [] } } }
    var selection: Set<Int64> = []
    var toast: Toast?
    var sharing: SharedItems?

    @ObservationIgnored let store: BrowseStore

    init(store: BrowseStore, query: BrowseQuery = BrowseQuery()) {
        self.store = store
        self.query = query
    }

    func observe() async {
        do {
            for try await value in store.rows(query) {
                if Task.isCancelled { return }
                rows = value
                index = Dictionary(uniqueKeysWithValues: value.enumerated().map { ($1.id, $0) })
                totalBytes = value.reduce(0) { $0 + ($1.sizeBytes ?? 0) }
                selection = selection.filter { index[$0] != nil }
                version += 1
            }
        } catch { print("Browse stopped: \(error)") }
    }

    func row(_ id: Int64) -> BrowseRow? { index[id].flatMap { rows?[$0] } }

    var selectedBytes: Int64 { selection.reduce(0) { $0 + (row($1)?.sizeBytes ?? 0) } }

    func stage(_ ids: [Int64]) { change { try await $0.stage(ids) } text: { String(localized: "\($0) added to the delete list") } }
    func keep(_ ids: [Int64]) { change { try await $0.keep(ids) } text: { String(localized: "\($0) kept") } }
    func unstage(_ ids: [Int64]) { change { try await $0.reset(ids) } text: { String(localized: "\($0) taken off the delete list") } }

    private func change(_ work: @escaping (BrowseStore) async throws -> BulkChange, text: @escaping (Int) -> String) {
        Task {
            do {
                let result = try await work(store)
                var message = result.changed.isEmpty && result.protectedCount > 0 ? "" : text(result.changed.count)
                if result.protectedCount > 0 {
                    message += (message.isEmpty ? "" : ". ") + String(localized: "\(result.protectedCount) protected, left alone")
                }
                show(Toast(text: message, change: result.changed.isEmpty ? nil : result))
            } catch {
                show(Toast(text: error.localizedDescription, change: nil))
            }
        }
    }

    func undo(_ change: BulkChange) {
        toast = nil
        Task { try? await store.undo(change) }
    }

    private func show(_ new: Toast) {
        withAnimation(.spring(response: 0.4, dampingFraction: 0.7)) { toast = new }
        Task {
            try? await Task.sleep(for: .seconds(5))
            if toast?.id == new.id { withAnimation(.smooth) { toast = nil } }
        }
    }
}

struct SharedItems: Identifiable {
    /// More than this would fill the temporary folder and few apps accept it.
    static let limit = 50

    let assetIDs: [String]
    var id: String { assetIDs.first ?? "" }
}

extension BrowseRow {
    var date: Date { Date(timeIntervalSince1970: Double(createdMillis) / 1000) }
}
