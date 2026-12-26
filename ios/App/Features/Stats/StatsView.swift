import Charts
import SlideCore
import SwiftUI

struct StatsView: View {
    @Environment(AppModel.self) private var model
    @State private var stats: CleanupStats?
    @State private var card: Image?

    private var progress: CleanupProgress { model.progress }

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                Card {
                    Text("Cleared so far").font(.subheadline).foregroundStyle(.secondary)
                    Text(progress.lifetimeBytes.sizeText).font(.system(.largeTitle, design: .rounded, weight: .bold)).accessibilityIdentifier("statsTotal")
                    Text("\(progress.lifetimeItems) deleted, \(stats?.keptCount ?? 0) marked to keep").font(.subheadline).foregroundStyle(.secondary)
                    if let card {
                        ShareLink(item: card, preview: SharePreview("Cleared with SlideToDelete", image: card)) { Label("Share", systemImage: "square.and.arrow.up") }
                            .buttonStyle(.bordered).buttonBorderShape(.capsule).padding(.top, 4).accessibilityIdentifier("statsShare")
                    }
                }
                if let stats, stats.since != nil {
                    Card { WeekChart(weeks: stats.weeks) }
                    Card { sources(stats.sources) }
                    Text("Smaller copies that stayed are already taken off. The space itself comes back when Recently Deleted is emptied.")
                        .font(.footnote).foregroundStyle(.secondary).padding(.horizontal)
                } else if stats != nil {
                    ContentUnavailableView("Nothing deleted yet", systemImage: "chart.bar", description: Text("Your weeks show up here after the first cleanup."))
                }
            }
            .padding()
            .frame(maxWidth: 700)
            .frame(maxWidth: .infinity)
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle("Stats")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: progress) {
            stats = try? await model.stats.details()
            card = progress.lifetimeBytes > 0 ? ShareCard.image(progress, since: stats?.since) : nil
        }
    }

    @ViewBuilder private func sources(_ sources: [SourceTotal]) -> some View {
        Text("Where it came from").font(.headline)
        let largest = max(1, sources.map(\.bytes).max() ?? 1)
        ForEach(sources) { source in
            VStack(alignment: .leading, spacing: 5) {
                HStack {
                    Text(source.source.title)
                    Spacer()
                    Text(source.bytes.sizeText).foregroundStyle(.secondary).monospacedDigit()
                }
                .font(.subheadline)
                GeometryReader { geometry in
                    Capsule().fill(.tint).frame(width: max(4, geometry.size.width * Double(source.bytes) / Double(largest)))
                }
                .frame(height: 6)
                .accessibilityHidden(true)
            }
            .padding(.vertical, 3)
            .accessibilityElement(children: .combine)
        }
    }
}

extension CleanupSource {
    var title: LocalizedStringResource {
        switch self {
        case .swiping: "Swiping"
        case .browsing: "Browse"
        case .cleanup: "Clean up"
        case .shrinking: "Smaller copies"
        case .copied: "Copied to a drive"
        }
    }
}

/// Bytes per week. Drag across it to read one week; otherwise the best week is named.
private struct WeekChart: View {
    let weeks: [WeekTotal]
    @State private var date: Date?

    private var best: WeekTotal? { weeks.max { $0.bytes < $1.bytes }.flatMap { $0.bytes > 0 ? $0 : nil } }
    private var selected: WeekTotal? { date.flatMap { date in weeks.last { $0.start <= date } } }

    private var caption: LocalizedStringResource {
        if let selected { return "Week of \(selected.start.formatted(.dateTime.day().month())): \(selected.bytes.sizeText)" }
        guard let best else { return "Nothing in the last \(weeks.count) weeks." }
        return "Best week: \(best.bytes.sizeText)"
    }

    var body: some View {
        Text("Cleared per week").font(.headline)
        Text(caption).font(.subheadline).foregroundStyle(.secondary).monospacedDigit().contentTransition(.identity)
        Chart(weeks) { week in
            BarMark(x: .value("Week", week.start, unit: .weekOfYear), y: .value("Cleared", week.bytes), width: .ratio(0.6))
                .cornerRadius(4)
                .foregroundStyle(.tint)
                .opacity(selected == nil || selected == week ? 1 : 0.35)
                .accessibilityLabel(Text("Week of \(week.start.formatted(.dateTime.day().month()))"))
                .accessibilityValue(Text(week.bytes.sizeText))
        }
        .chartXSelection(value: $date)
        .chartYAxis {
            AxisMarks(values: .automatic(desiredCount: 3)) { value in
                AxisGridLine().foregroundStyle(.quaternary)
                AxisValueLabel { if let bytes = value.as(Int64.self) { Text(bytes.sizeText) } }
            }
        }
        .chartXAxis { AxisMarks(values: .stride(by: .weekOfYear, count: 4)) { _ in AxisValueLabel(format: .dateTime.day().month(.abbreviated)) } }
        .frame(height: 170)
    }
}

/// Only totals. Nothing about the photos themselves ever gets on it.
struct ShareCard: View {
    let bytes: Int64
    let items: Int
    let since: Date?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Label("SlideToDelete", systemImage: "hand.draw.fill").font(.system(size: 17, weight: .semibold))
            Spacer()
            Text("Cleared").font(.system(size: 22, weight: .medium)).opacity(0.85)
            Text(bytes.sizeText).font(.system(size: 76, weight: .heavy, design: .rounded)).minimumScaleFactor(0.4).lineLimit(1)
            Text("^[\(items) item](inflect: true) deleted").font(.system(size: 19, weight: .medium))
            if let since, !Calendar.current.isDateInToday(since) {
                Text("Since \(since.formatted(date: .abbreviated, time: .omitted))").font(.system(size: 15)).opacity(0.8).padding(.top, 4)
            }
            Spacer()
            Text("Sorted on the device itself. No uploads, no account.").font(.system(size: 13)).opacity(0.8)
        }
        .foregroundStyle(.white)
        .padding(28)
        .frame(width: 360, height: 450, alignment: .leading)
        .background(LinearGradient(colors: [Color(hex: 0x4C6BF0), Color(hex: 0x2B3FA8)], startPoint: .topLeading, endPoint: .bottomTrailing))
        .environment(\.dynamicTypeSize, .large)
    }

    static func image(_ progress: CleanupProgress, since: Date?) -> Image? {
        let renderer = ImageRenderer(content: ShareCard(bytes: progress.lifetimeBytes, items: progress.lifetimeItems, since: since))
        renderer.scale = 3
        renderer.isOpaque = true
        return renderer.uiImage.map(Image.init(uiImage:))
    }
}
