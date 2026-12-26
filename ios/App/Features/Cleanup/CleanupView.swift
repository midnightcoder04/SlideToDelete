import SlideCore
import SwiftUI

/// Everything the app found by itself, one row each.
struct CleanupView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        List {
            if let snapshot = model.smart {
                if !snapshot.isComplete || model.analysis.phase == .copies { progress(snapshot) }
                Section {
                    ForEach(CleanupTopic.main, id: \.self) { row($0, snapshot) }
                } footer: {
                    if snapshot.duplicatesUnchecked > 0 {
                        Text("\(snapshot.duplicatesUnchecked) possible duplicates are only in iCloud and were not checked.")
                    }
                }
                let categories = PhotoCategory.allCases.map(CleanupTopic.category).filter { !$0.items(in: snapshot).isEmpty }
                if !categories.isEmpty { Section("By what they show") { ForEach(categories, id: \.self) { row($0, snapshot) } } }
            } else {
                HStack(spacing: 12) { ProgressView(); Text("Looking through your library") }
            }
        }
        .navigationTitle("Clean up")
    }

    private func progress(_ snapshot: SmartSnapshot) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 8) {
                Text(model.analysis.phase == .waiting ? "Waiting for Low Power Mode or a cooler device" : snapshot.isComplete ? "Checking for identical files" : "Looking at your photos").font(.subheadline.weight(.medium))
                if !snapshot.isComplete {
                    ProgressView(value: Double(snapshot.photosAnalysed), total: Double(max(1, snapshot.photoCount)))
                    Text("\(snapshot.photosAnalysed) of \(snapshot.photoCount). Results fill in as it goes.").font(.footnote).foregroundStyle(.secondary).monospacedDigit()
                } else {
                    ProgressView().progressViewStyle(.linear)
                }
            }
        } footer: {
            Text("This happens on your device only, while the app is open.")
        }
    }

    private func row(_ topic: CleanupTopic, _ snapshot: SmartSnapshot) -> some View {
        let items = topic.items(in: snapshot)
        // Not a value link: this screen is itself pushed by a view link, and mixing the two puts the new screen underneath.
        return NavigationLink {
            switch topic {
            case .duplicates, .similar: GroupsView(topic: topic)
            default: ResultView(topic: topic)
            }
        } label: {
            HStack(spacing: 14) {
                Image(systemName: topic.symbol).font(.body.weight(.semibold)).foregroundStyle(.white)
                    .frame(width: 36, height: 36).background(topic.color.gradient, in: .rect(cornerRadius: 10))
                VStack(alignment: .leading, spacing: 1) {
                    Text(topic.title)
                    Text(status(topic, items, snapshot)).font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
                }
            }
        }
        .accessibilityIdentifier("cleanup-\(topic.key)")
    }

    private func status(_ topic: CleanupTopic, _ items: [SmartItem], _ snapshot: SmartSnapshot) -> String {
        if items.isEmpty { return String(localized: topic.needsAnalysis && !snapshot.isComplete ? "Nothing so far" : "Nothing found") }
        return String(AttributedString(localized: "^[\(items.count) item](inflect: true), \(SmartSnapshot.bytes(items).sizeText)").characters)
    }
}

/// A square picture that can be ticked.
struct PickCell: View {
    let item: SmartItem
    let isPicked: Bool
    var badge: LocalizedStringResource?
    var tint = SwipeAction.delete.color
    var showsTick = true
    let toggle: () -> Void

    var body: some View {
        Button(action: toggle) {
            Thumbnail(assetID: item.assetID)
                .aspectRatio(1, contentMode: .fit)
                .overlay { if isPicked { Color.black.opacity(0.28) } }
                .overlay(alignment: .bottomLeading) {
                    HStack(spacing: 3) {
                        if item.isVideo { Image(systemName: "play.fill") }
                        Text(item.sizeBytes?.sizeText ?? "?")
                    }
                    .font(.caption.weight(.semibold)).foregroundStyle(.white).shadow(color: .black, radius: 2).padding(7)
                }
                .overlay(alignment: .topLeading) {
                    if let badge {
                        Text(badge).font(.caption2.weight(.bold)).foregroundStyle(.white)
                            .padding(.horizontal, 7).padding(.vertical, 3).background(SwipeAction.keep.color, in: .capsule).padding(6)
                    }
                }
                .overlay(alignment: .topTrailing) {
                    if !showsTick { EmptyView() } else if !item.isProtected {
                        Image(systemName: isPicked ? "checkmark.circle.fill" : "circle").font(.title2)
                            .foregroundStyle(.white, isPicked ? tint : .clear).shadow(color: .black.opacity(0.5), radius: 2).padding(6)
                    } else {
                        Image(systemName: "lock.fill").foregroundStyle(.white).shadow(radius: 2).padding(9)
                    }
                }
                .clipShape(.rect(cornerRadius: 12))
        }
        .buttonStyle(PressableStyle())
        .disabled(item.isProtected)
        .accessibilityLabel(label)
        .accessibilityValue(isPicked ? "Ticked" : "Not ticked")
        .accessibilityIdentifier("pick")
    }

    private var label: String {
        let date = Date(timeIntervalSince1970: Double(item.createdMillis) / 1000).formatted(date: .long, time: .omitted)
        return [String(localized: item.isVideo ? "Video" : "Photo"), date, item.sizeBytes?.sizeText, badge.map { String(localized: $0) }].compactMap(\.self).joined(separator: ", ")
    }
}

/// The bar under a result: add what is ticked to the delete list.
struct PickBar: View {
    let picked: [SmartItem]
    var swipe: (() -> Void)?
    let stage: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            if let swipe {
                Button("Swipe these", systemImage: "hand.draw.fill", action: swipe)
                    .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle)
                    .accessibilityIdentifier("swipeThese")
            }
            Button(action: stage) {
                Text(picked.isEmpty ? "Tick what can go" : "Add \(picked.count) to the delete list (\(SmartSnapshot.bytes(picked).sizeText))")
                    .fontWeight(.semibold).lineLimit(1).minimumScaleFactor(0.7).frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent).tint(SwipeAction.delete.color)
            .disabled(picked.isEmpty)
            .accessibilityIdentifier("stagePicked")
        }
        .controlSize(.extraLarge)
        .frame(maxWidth: 560)
        .padding(.horizontal).padding(.bottom, 8)
    }
}
