import PhotosUI
import SwiftUI

struct HomeView: View {
    @Binding var tab: AppTab
    @Environment(AppModel.self) private var model
    @State private var storage: (free: Int64, total: Int64)?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    if model.access == .limited { LimitedAccessCard() }
                    storageCard
                    libraryCard
                }
                .padding()
                .frame(maxWidth: 700)
                .frame(maxWidth: .infinity)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("SlideToDelete")
            .task(id: model.libraryVersion) { storage = Self.readStorage() }
        }
    }

    @ViewBuilder private var storageCard: some View {
        if let storage, storage.total > 0 {
            Card {
                Label("This device", systemImage: "internaldrive").font(.headline)
                Text("\(storage.free.sizeText) free").font(.largeTitle.bold()).monospacedDigit()
                ProgressView(value: Double(storage.total - storage.free), total: Double(storage.total))
                Text("of \(storage.total.sizeText)").font(.subheadline).foregroundStyle(.secondary)
            }
            .accessibilityElement(children: .combine)
        }
    }

    private var libraryCard: some View {
        Card {
            Label("Photo library", systemImage: "photo.stack").font(.headline)
            if model.hasSynced || model.summary.photoCount + model.summary.videoCount > 0 {
                Text("^[\(model.summary.photoCount) photo](inflect: true), ^[\(model.summary.videoCount) video](inflect: true)").font(.title3)
                Text(model.summary.unknownSizeCount > 0
                    ? "\(model.summary.knownBytes.sizeText) so far. \(model.summary.unknownSizeCount) sizes still unknown."
                    : "\(model.summary.knownBytes.sizeText) in total, including originals kept in iCloud.")
                    .font(.subheadline).foregroundStyle(.secondary)
            } else {
                HStack { ProgressView(); Text("Reading your library") }
            }
            Button { tab = .swipe } label: { Text("Start swiping").frame(maxWidth: .infinity) }
                .buttonStyle(.borderedProminent)
                .tint(.brandFill)
                .buttonBorderShape(.capsule)
                .controlSize(.large)
                .padding(.top, 4)
        }
    }

    private static func readStorage() -> (Int64, Int64)? {
        guard let values = try? URL.homeDirectory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey, .volumeTotalCapacityKey]),
              let free = values.volumeAvailableCapacityForImportantUsage, let total = values.volumeTotalCapacity else { return nil }
        return (free, Int64(total))
    }
}

struct Card<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 8) { content }
            .padding(18)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 24))
    }
}

/// Shown while the user has only shared some of their photos.
struct LimitedAccessCard: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Card {
            Label("Only some photos are shared", systemImage: "exclamationmark.circle").font(.headline)
            Text("SlideToDelete can only sort the photos you picked.").font(.subheadline).foregroundStyle(.secondary)
            Button("Choose more photos") {
                let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first { $0.activationState == .foregroundActive }
                guard let root = scene?.keyWindow?.rootViewController else { return }
                Task {
                    _ = await PHPhotoLibrary.shared().presentLimitedLibraryPicker(from: root)
                    await model.syncNow()
                }
            }
        }
    }
}
