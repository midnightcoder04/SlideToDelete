import SlideCore
import SwiftUI

extension ShrinkKind {
    var title: LocalizedStringResource {
        switch self {
        case .video: "Smaller videos"
        case .photo: "Smaller photos"
        case .still: "Live Photos to stills"
        case .trim: "Shorten a video"
        }
    }

    var hint: LocalizedStringResource {
        switch self {
        case .video: "Encoded again with a lower data rate. HDR and sound are kept."
        case .photo: "JPEG photos and screenshots become HEIC. The ones that would lose something are left alone."
        case .still: "Keeps the picture exactly as it is and leaves out the moving part."
        case .trim: "Pick a video, then the part to keep. The picture stays exactly as good."
        }
    }

    var symbol: String {
        switch self {
        case .video: "film.fill"
        case .photo: "photo.fill"
        case .still: "livephoto"
        case .trim: "scissors"
        }
    }

    var color: Color {
        switch self {
        case .video: Color(hex: 0xC2185B)
        case .photo: Color(hex: 0x3D8BEB)
        case .still: Color(hex: 0xE08A00)
        case .trim: Color(hex: 0x00796B)
        }
    }
}

/// Smaller copies: what is possible, what is running and what came out of it.
struct SaveSpaceView: View {
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences
    @State private var found: [ShrinkKind: [ShrinkCandidate]]?

    private var queue: ShrinkQueue { model.shrinker.queue }

    var body: some View {
        @Bindable var preferences = preferences
        List {
            if queue.isBusy { ShrinkProgress() }
            if model.shrinker.isOutOfSpace {
                Section {
                    Label("Not enough free space to make a copy. Empty Recently Deleted in Photos, then carry on.", systemImage: "externaldrive.badge.exclamationmark")
                    Button("Carry on") { model.shrinker.run() }
                }
            }
            if queue.savedBytes + queue.waitingBytes > 0 { result }
            if !queue.recent.isEmpty { recent }
            Section {
                ForEach([ShrinkKind.video, .photo, .still, .trim], id: \.self) { row($0) }
            } footer: {
                Text("The original goes on the delete list only after its copy has been checked. You confirm in Review.")
            }
            Section("Quality") {
                Picker("Videos", selection: $preferences.videoPreset) {
                    Text("Same resolution").tag(VideoPreset.balanced)
                    Text("Up to 1080p").tag(VideoPreset.smaller)
                    Text("Up to 720p").tag(VideoPreset.smallest)
                }
                Picker("Photos", selection: $preferences.photoPreset) {
                    Text("Looks identical").tag(PhotoPreset.identical)
                    Text("Smallest").tag(PhotoPreset.smaller)
                }
            }
            Section {
                Toggle("Put originals on the delete list", isOn: $preferences.listsOriginals)
                Toggle("Shrink old items at night", isOn: $preferences.shrinksAtNight)
            } footer: {
                Text("At night: items older than a year, while charging, when iOS allows it. Only what is on this device, and nothing is deleted without you.")
            }
        }
        .navigationTitle("Save space")
        .task(id: Reload(settings: preferences.shrinkSettings, version: model.libraryVersion, done: queue.recent.first?.id, waiting: queue.queuedCount)) { await load() }
        .onChange(of: preferences.shrinksAtNight) { _, on in Shrinker.scheduleNightly(on) }
    }

    private struct Reload: Equatable { let settings: ShrinkSettings, version: Int, done: Int64?, waiting: Int }

    private func load() async {
        var all: [ShrinkKind: [ShrinkCandidate]] = [:]
        for kind in ShrinkKind.allCases { all[kind] = (try? await model.shrinker.store.candidates(kind, settings: preferences.shrinkSettings)) ?? [] }
        if !Task.isCancelled { found = all }
    }

    private func row(_ kind: ShrinkKind) -> some View {
        let items = found?[kind] ?? []
        return NavigationLink { ShrinkListView(kind: kind, candidates: items) } label: {
            HStack(spacing: 14) {
                Image(systemName: kind.symbol).font(.body.weight(.semibold)).foregroundStyle(.white)
                    .frame(width: 36, height: 36).background(kind.color.gradient, in: .rect(cornerRadius: 10))
                VStack(alignment: .leading, spacing: 1) {
                    Text(kind.title)
                    Group {
                        if found == nil { Text("Looking") } else if items.isEmpty { Text("Nothing found") } else if kind == .trim { Text("^[\(items.count) video](inflect: true)") } else {
                            Text("^[\(items.count) item](inflect: true), about \(items.reduce(0) { $0 + $1.saving }.sizeText) less")
                        }
                    }
                    .font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
                }
            }
        }
        .disabled(items.isEmpty)
        .accessibilityIdentifier("shrink-\(kind.rawValue)")
    }

    private var result: some View {
        Section {
            if queue.savedBytes > 0 { LabeledContent("Saved so far", value: queue.savedBytes.sizeText).fontWeight(.semibold) }
            if queue.waitingBytes > 0 {
                Button { model.isReviewing = true } label: { LabeledContent("Once the originals are gone", value: queue.waitingBytes.sizeText) }
                    .disabled(model.staged.count == 0)
                    .accessibilityIdentifier("shrinkWaiting")
            }
        }
    }

    private var recent: some View {
        Section("Latest") {
            ForEach(queue.recent.prefix(3)) { ResultRow(job: $0) }
            if queue.recent.count > 3 { NavigationLink("Show all") { AllResultsView() } }
        }
    }
}

private struct AllResultsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        List(model.shrinker.queue.recent) { ResultRow(job: $0) }
            .navigationTitle("Latest")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Clear") { Task { try? await model.shrinker.store.clearRecent() } } }
            .overlay { if model.shrinker.queue.recent.isEmpty { ContentUnavailableView("Nothing here", systemImage: "tray") } }
    }
}

private struct ResultRow: View {
    let job: ShrinkJob

    var body: some View {
        HStack(spacing: 12) {
            Thumbnail(assetID: job.copyAssetID ?? job.assetID).frame(width: 46, height: 46).clipShape(.rect(cornerRadius: 9))
            VStack(alignment: .leading, spacing: 1) {
                if job.state == .done {
                    Text("\(job.originalBytes.sizeText) to \((job.copyBytes ?? 0).sizeText)").monospacedDigit()
                    Text(job.hasOriginal ? "Copy checked" : "Original deleted").font(.footnote).foregroundStyle(.secondary)
                } else {
                    Text(job.state == .failed ? "Did not work" : "Left as it is")
                    Text(job.explanation).font(.footnote).foregroundStyle(.secondary)
                }
            }
            Spacer()
            if job.state == .done { Text("-\(Int(Double(job.savedBytes) / Double(max(1, job.originalBytes)) * 100)) %").font(.subheadline.weight(.semibold)).foregroundStyle(SwipeAction.keep.color) }
        }
        .accessibilityElement(children: .combine)
    }
}

struct ShrinkProgress: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let queue = model.shrinker.queue
        Section {
            HStack(spacing: 12) {
                if let job = queue.running { Thumbnail(assetID: job.assetID).frame(width: 46, height: 46).clipShape(.rect(cornerRadius: 9)) }
                VStack(alignment: .leading, spacing: 6) {
                    Text(queue.queuedCount > 0 ? "Working, \(queue.queuedCount) more to go" : "Working on the last one").font(.subheadline.weight(.medium)).monospacedDigit()
                    ProgressView(value: model.shrinker.progress).animation(.smooth, value: model.shrinker.progress)
                }
                Button("Stop", systemImage: "stop.fill") { Task { await model.shrinker.stop() } }
                    .labelStyle(.iconOnly).buttonStyle(.bordered).buttonBorderShape(.circle)
            }
        }
    }
}

extension ShrinkJob {
    var explanation: LocalizedStringResource {
        if let skipReason {
            return switch skipReason {
            case .gone: "It is no longer in your library."
            case .changed: "It changed while the copy was made."
            case .edited: "It has edits, and a copy would lose the way back."
            case .onlyInCloud: "The original is only in iCloud."
            case .format: "This format is already compact or not supported."
            case .animated: "It is animated."
            case .transparent: "It has see-through parts."
            case .hdrPhoto: "It has HDR or depth that a copy would lose."
            case .deepColor: "It has more colours than a copy could hold."
            case .tooLarge: "The picture is too large to compare safely."
            case .alreadySmall: "It is small already."
            case .notWorthIt: "A copy would hardly be smaller."
            case .notIdentical: "The copy did not look the same."
            case .slowMotion: "Slow motion would be lost."
            case .spatial: "Cinematic or spatial video would be lost."
            case .unsupportedVideo: "This kind of video is not supported."
            case .unreadable: "The file could not be read."
            case .badRange: "The chosen part no longer fits."
            case .notLive: "It is not a Live Photo any more."
            }
        }
        return switch failReason {
        case .verification: "The copy did not pass the check. The original is untouched."
        case .write: "The copy could not be saved. The original is untouched."
        case .interrupted: "It was interrupted twice. The original is untouched."
        default: "Something went wrong. The original is untouched."
        }
    }
}

/// Candidates of one kind, best first.
struct ShrinkListView: View {
    let kind: ShrinkKind
    let candidates: [ShrinkCandidate]
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences
    @Environment(\.dismiss) private var dismiss
    @State private var picked: Set<Int64> = []
    @State private var trimming: TrimTarget?

    var body: some View {
        let chosen = candidates.filter { picked.contains($0.id) }
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(kind.hint).font(.subheadline).foregroundStyle(.secondary)
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 6)], spacing: 6) {
                    ForEach(candidates) { c in
                        PickCell(item: c.item, isPicked: picked.contains(c.id), badge: kind == .trim ? nil : "-\(c.saving.sizeText)", tint: SwipeAction.shrink.color, showsTick: kind != .trim) {
                            if kind == .trim { trimming = TrimTarget(id: c.id, assetID: c.item.assetID) } else { picked.formSymmetricDifference([c.id]) }
                        }
                        .contextMenu {} preview: { GridPreview(assetID: c.item.assetID).frame(width: 340, height: 420) }
                    }
                }
            }
            .padding()
        }
        .safeAreaInset(edge: .bottom) {
            if kind != .trim {
                Button { start(chosen) } label: {
                    Text(chosen.isEmpty ? "Tick what to shrink" : "Shrink \(chosen.count), about \(chosen.reduce(0) { $0 + $1.saving }.sizeText) less")
                        .fontWeight(.semibold).lineLimit(1).minimumScaleFactor(0.7).frame(maxWidth: .infinity)
                }
                .buttonStyle(.glassProminent).tint(SwipeAction.shrink.color).controlSize(.extraLarge).disabled(chosen.isEmpty)
                .frame(maxWidth: 560).padding(.horizontal).padding(.bottom, 8)
                .accessibilityIdentifier("startShrink")
            }
        }
        .navigationTitle(Text(kind.title))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if kind != .trim { Button(picked.count == candidates.count ? "Select none" : "Select all") { picked = picked.count == candidates.count ? [] : Set(candidates.map(\.id)) } }
        }
        .sensoryFeedback(.selection, trigger: picked)
        .fullScreenCover(item: $trimming) { TrimView(target: $0).inApp(model) }
    }

    private func start(_ chosen: [ShrinkCandidate]) {
        Task {
            try? await model.shrinker.add(chosen.map(\.id), kind: kind, settings: preferences.shrinkSettings)
            dismiss()
        }
    }
}
