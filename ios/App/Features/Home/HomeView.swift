import PhotosUI
import SlideCore
import SwiftUI

struct HomeView: View {
    @Binding var tab: AppTab
    @Environment(AppModel.self) private var model
    @State private var storage: (free: Int64, total: Int64)?
    @State private var open: OpenDeck?
    @Namespace private var zoom

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    if model.access == .limited { LimitedAccessCard() }
                    storageCard
                    start
                    if let today = model.shelf?.onThisDay {
                        DeckRow(deck: today, caption: "From earlier years") { open = OpenDeck(today) }
                            .matchedTransitionSource(id: today.id.key, in: zoom)
                    }
                    QuickWinCard()
                    SimilarCard()
                    GoalCard()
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
        .swipeCover($open, in: zoom, app: model)
    }

    /// The next thing to do: carry on, or pick a deck.
    @ViewBuilder private var start: some View {
        if let deck = model.shelf?.unfinished {
            DeckRow(deck: deck, caption: "Continue where you left off") { open = OpenDeck(deck, from: "continue") }
                .matchedTransitionSource(id: "continue", in: zoom)
                .accessibilityIdentifier("continueDeck")
        } else {
            Button { tab = .swipe } label: { Label("Start swiping", systemImage: "hand.draw.fill").fontWeight(.semibold).frame(maxWidth: .infinity) }
                .buttonStyle(.glassProminent)
                .tint(.brandFill)
                .controlSize(.extraLarge)
        }
    }

    @ViewBuilder private var storageCard: some View {
        if let storage, storage.total > 0 {
            let used = Double(storage.total - storage.free) / Double(storage.total)
            Card {
                HStack(spacing: 18) {
                    ZStack {
                        Circle().stroke(.tint.opacity(0.18), lineWidth: 13)
                        Circle().trim(from: 0, to: used)
                            .stroke(AngularGradient(colors: [.accentColor.mix(with: .cyan, by: 0.5), .accentColor], center: .center, startAngle: .zero, endAngle: .degrees(360 * used)), style: StrokeStyle(lineWidth: 13, lineCap: .round))
                            .rotationEffect(.degrees(-90))
                        VStack(spacing: 0) {
                            Text(used, format: .percent.precision(.fractionLength(0))).font(.title3.bold()).monospacedDigit()
                            Text("used").font(.caption).foregroundStyle(.secondary)
                        }
                        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
                    }
                    .frame(width: 104, height: 104)
                    .padding(6)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("This device").font(.subheadline).foregroundStyle(.secondary)
                        Text("\(storage.free.sizeText) free").font(.title.bold()).monospacedDigit().minimumScaleFactor(0.7)
                        Text("of \(storage.total.sizeText)").font(.subheadline).foregroundStyle(.secondary)
                    }
                }
            }
            .accessibilityElement(children: .combine)
        }
    }

    private var libraryCard: some View {
        Card {
            Text("Photo library").font(.headline)
            if model.hasSynced || model.summary.photoCount + model.summary.videoCount > 0 {
                HStack(spacing: 12) {
                    count(model.summary.photoCount, "Photos", "photo.fill", SwipeAction.later.color)
                    count(model.summary.videoCount, "Videos", "video.fill", SwipeAction.album.color)
                }
                Text(model.summary.unknownSizeCount > 0
                    ? "\(model.summary.knownBytes.sizeText) so far. \(model.summary.unknownSizeCount) sizes still unknown."
                    : "\(model.summary.knownBytes.sizeText) in total, including originals kept in iCloud.")
                    .font(.subheadline).foregroundStyle(.secondary)
            } else {
                HStack { ProgressView(); Text("Reading your library") }
            }
            if model.progress.lifetimeItems > 0 {
                Divider()
                Text("Deleted with this app so far: \(model.progress.lifetimeItems) items, \(model.progress.lifetimeBytes.sizeText).").font(.subheadline).foregroundStyle(.secondary)
            }
        }
    }

    private func count(_ number: Int, _ label: LocalizedStringResource, _ symbol: String, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Image(systemName: symbol).foregroundStyle(color)
            Text(number, format: .number).font(.title2.bold()).monospacedDigit()
            Text(label).font(.subheadline).foregroundStyle(.secondary)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(color.opacity(0.12), in: .rect(cornerRadius: 18))
        .accessibilityElement(children: .combine)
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
