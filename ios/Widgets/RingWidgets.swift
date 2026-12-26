import SwiftUI
import WidgetKit

struct TotalsEntry: TimelineEntry {
    let date: Date
    var snapshot: WidgetSnapshot
    var storage: DeviceStorage?

    static let sample: TotalsEntry = {
        var s = WidgetSnapshot()
        s.goalBytes = 5_000_000_000
        s.goalDoneBytes = 3_200_000_000
        return TotalsEntry(date: .now, snapshot: s, storage: DeviceStorage(free: 48_000_000_000, total: 256_000_000_000))
    }()
}

struct TotalsProvider: TimelineProvider {
    func placeholder(in context: Context) -> TotalsEntry { .sample }

    func getSnapshot(in context: Context, completion: @escaping (TotalsEntry) -> Void) {
        completion(context.isPreview && WidgetSnapshot.read()?.goalBytes == nil ? .sample : now)
    }

    /// The app asks for a reload when something was deleted. Free space changes without it, so look now and then.
    func getTimeline(in context: Context, completion: @escaping (Timeline<TotalsEntry>) -> Void) {
        completion(Timeline(entries: [now], policy: .after(.now.addingTimeInterval(2 * 3600))))
    }

    private var now: TotalsEntry { TotalsEntry(date: .now, snapshot: WidgetSnapshot.read() ?? WidgetSnapshot(), storage: .read()) }
}

struct GoalWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "goal", provider: TotalsProvider()) { GoalView(snapshot: $0.snapshot).widgetURL(Route.home.url) }
            .configurationDisplayName("Goal")
            .description("How far you are with clearing up space.")
            .supportedFamilies([.systemSmall, .accessoryCircular, .accessoryRectangular])
    }
}

struct GoalView: View {
    let snapshot: WidgetSnapshot
    @Environment(\.widgetFamily) private var family

    private var percent: Text { Text(snapshot.goalFraction, format: .percent.precision(.fractionLength(0))) }

    private var title: LocalizedStringResource {
        guard let goal = snapshot.goalBytes else { return "Set a goal" }
        return snapshot.isGoalReached ? "Goal reached" : "Clear \(goal.sizeText)"
    }

    private var detail: LocalizedStringResource {
        guard let goal = snapshot.goalBytes else { return "Pick how much space to clear." }
        return snapshot.isGoalReached ? "\(snapshot.goalDoneBytes.sizeText) cleared" : "\(max(0, goal - snapshot.goalDoneBytes).sizeText) to go"
    }

    @ViewBuilder private func center(_ font: Font) -> some View {
        if snapshot.goalBytes == nil {
            Image(systemName: "target").font(font)
        } else if snapshot.isGoalReached {
            Image(systemName: "checkmark").font(font.bold())
        } else {
            percent.font(font.bold()).monospacedDigit().minimumScaleFactor(0.6)
        }
    }

    var body: some View {
        Group {
            switch family {
            case .accessoryCircular:
                Gauge(value: snapshot.goalFraction) { Text("Goal") } currentValueLabel: { center(.body) }.gaugeStyle(.accessoryCircularCapacity).widgetAccentable()
            case .accessoryRectangular:
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.headline).widgetAccentable()
                    Text(detail).font(.caption)
                    ProgressView(value: snapshot.goalFraction)
                }
            default:
                VStack(alignment: .leading, spacing: 8) {
                    Ring(fraction: snapshot.goalFraction, width: 9) { center(.headline) }
                    VStack(alignment: .leading, spacing: 0) {
                        Text(title).font(.headline)
                        Text(detail).font(.caption).foregroundStyle(.secondary)
                    }
                    .lineLimit(1).minimumScaleFactor(0.7)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .accessibilityElement(children: .combine)
        .containerBackground(.background, for: .widget)
    }
}

struct FreeSpaceWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "free-space", provider: TotalsProvider()) { FreeSpaceView(storage: $0.storage).widgetURL(Route.cleanup.url) }
            .configurationDisplayName("Free space")
            .description("Space left on this device. Tap to clean up.")
            .supportedFamilies([.systemSmall, .accessoryCircular, .accessoryInline])
    }
}

struct FreeSpaceView: View {
    let storage: DeviceStorage?
    @Environment(\.widgetFamily) private var family

    private var used: Double { storage?.usedFraction ?? 0 }
    private var free: String { storage?.free.sizeText ?? "–" }

    var body: some View {
        Group {
            switch family {
            case .accessoryInline: Label("\(free) free", systemImage: "internaldrive")
            case .accessoryCircular:
                Gauge(value: used) { Image(systemName: "internaldrive") } currentValueLabel: { Text(free).minimumScaleFactor(0.5) }.gaugeStyle(.accessoryCircular).widgetAccentable()
            default:
                VStack(alignment: .leading, spacing: 8) {
                    Ring(fraction: used, width: 9) { Text(used, format: .percent.precision(.fractionLength(0))).font(.headline).monospacedDigit() }
                    VStack(alignment: .leading, spacing: 0) {
                        Text("\(free) free").font(.headline)
                        Text("of \(storage?.total.sizeText ?? "–")").font(.caption).foregroundStyle(.secondary)
                    }
                    .lineLimit(1).minimumScaleFactor(0.7)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .accessibilityElement(children: .combine)
        .containerBackground(.background, for: .widget)
    }
}
