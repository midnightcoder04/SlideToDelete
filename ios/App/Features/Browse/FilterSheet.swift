import SlideCore
import SwiftUI

struct FilterSheet: View {
    @Binding var filter: BrowseFilter
    let count: Int
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var albums: [AlbumInfo] = []
    @State private var years: [Int] = []

    private struct Bounds: Hashable { var min: Int64?, max: Int64? }

    var body: some View {
        NavigationStack {
            Form {
                Section("Kind") {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 130), spacing: 8)], spacing: 8) {
                        ForEach(MediaKind.allCases, id: \.self) { kind in chip(kind) }
                    }
                    .listRowInsets(EdgeInsets(top: 10, leading: 12, bottom: 10, trailing: 12))
                }
                Section {
                    Picker("Size", selection: size) {
                        Text("Any").tag(Bounds())
                        Text("Under 1 MB").tag(Bounds(max: 1_000_000))
                        ForEach([10, 50, 100, 1000] as [Int64], id: \.self) { mb in Text("Over \((mb * 1_000_000).sizeText)").tag(Bounds(min: mb * 1_000_000)) }
                    }
                    Picker("Video length", selection: duration) {
                        Text("Any").tag(Bounds())
                        Text("Under 10 seconds").tag(Bounds(max: 10_000))
                        Text("Over 1 minute").tag(Bounds(min: 60_000))
                        Text("Over 5 minutes").tag(Bounds(min: 300_000))
                    }
                    Picker("Resolution", selection: $filter.resolution) {
                        Text("Any").tag(ResolutionRule?.none)
                        Text("4K and larger videos").tag(ResolutionRule?.some(.video4K))
                        Text("Photos of 20 MP or more").tag(ResolutionRule?.some(.largePhoto))
                        Text("Pictures under 1 MP").tag(ResolutionRule?.some(.smallImage))
                    }
                }
                Section("Date") {
                    Picker("Taken", selection: dateChoice) {
                        Text("Any time").tag(DateRule.any)
                        ForEach(DateRule.Preset.allCases, id: \.self) { Text($0.title).tag(DateRule.preset($0)) }
                        Divider()
                        ForEach(years, id: \.self) { Text(verbatim: String($0)).tag(DateRule.year($0)) }
                        Divider()
                        Text("Pick dates").tag(Self.pickDates)
                    }
                    if case .days(let from, let to) = filter.date {
                        DatePicker("From", selection: Binding { from?.start() ?? .now } set: { filter.date = .days(from: .init($0), to: to) }, displayedComponents: .date)
                        DatePicker("To", selection: Binding { to?.start() ?? .now } set: { filter.date = .days(from: from, to: .init($0)) }, displayedComponents: .date)
                    }
                }
                if !albums.isEmpty {
                    Section("Albums") {
                        ForEach(albums) { album in
                            Button { filter.albumIDs.formSymmetricDifference([album.id]) } label: {
                                HStack {
                                    Text(album.title)
                                    Spacer()
                                    if filter.albumIDs.contains(album.id) { Image(systemName: "checkmark").foregroundStyle(.tint) }
                                }
                                .contentShape(.rect)
                            }
                            .foregroundStyle(.primary)
                            .accessibilityAddTraits(filter.albumIDs.contains(album.id) ? .isSelected : [])
                        }
                    }
                }
                Section {
                    Toggle("Show items you kept", isOn: Binding { !filter.hidesKept } set: { filter.hidesKept = !$0 })
                    Toggle("Show items on the delete list", isOn: Binding { !filter.hidesStaged } set: { filter.hidesStaged = !$0 })
                }
            }
            .navigationTitle("Filters")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Clear") {
                        var empty = BrowseFilter()
                        empty.name = filter.name
                        filter = empty
                    }
                    .disabled(filter.activeCount == 0)
                }
                ToolbarItem(placement: .confirmationAction) { Button("Show \(count)") { dismiss() }.contentTransition(.numericText()).accessibilityIdentifier("filtersDone") }
            }
            .task { years = (try? await app.browse.years()) ?? [] }
            .task { do { for try await value in app.browse.albums() { albums = value.filter { $0.itemCount > 0 } } } catch {} }
        }
        .presentationDetents([.medium, .large])
    }

    private func chip(_ kind: MediaKind) -> some View {
        let isOn = filter.kinds.contains(kind)
        return Button { filter.kinds.formSymmetricDifference([kind]) } label: {
            Label { Text(kind.title).lineLimit(1).minimumScaleFactor(0.8) } icon: { Image(systemName: kind.symbol) }
                .font(.subheadline.weight(.medium))
                .frame(maxWidth: .infinity, minHeight: 40)
                .foregroundStyle(isOn ? .white : .primary)
                .background(isOn ? AnyShapeStyle(Color.brandFill) : AnyShapeStyle(.quaternary), in: .capsule)
        }
        .buttonStyle(PressableStyle())
        .accessibilityAddTraits(isOn ? .isSelected : [])
        .accessibilityIdentifier("kind-\(kind.rawValue)")
    }

    private var size: Binding<Bounds> {
        Binding { Bounds(min: filter.minSize, max: filter.maxSize) } set: { filter.minSize = $0.min; filter.maxSize = $0.max }
    }

    private var duration: Binding<Bounds> {
        Binding { Bounds(min: filter.minDuration, max: filter.maxDuration) } set: { filter.minDuration = $0.min; filter.maxDuration = $0.max }
    }

    /// Stands for "Pick dates" in the menu, whatever the dates are.
    private static let pickDates = DateRule.days(from: nil, to: nil)

    private var dateChoice: Binding<DateRule> {
        Binding {
            if case .days = filter.date { Self.pickDates } else { filter.date }
        } set: { new in
            filter.date = new == Self.pickDates
                ? .days(from: .init(Calendar.decks.date(byAdding: .month, value: -1, to: .now) ?? .now), to: .init(.now))
                : new
        }
    }
}

private extension DateRule.Preset {
    var title: LocalizedStringResource {
        switch self {
        case .last7Days: "Last 7 days"
        case .last30Days: "Last 30 days"
        case .olderThan6Months: "Older than 6 months"
        case .olderThan1Year: "Older than 1 year"
        case .olderThan2Years: "Older than 2 years"
        }
    }
}

private extension MediaKind {
    var title: LocalizedStringResource {
        switch self {
        case .photo: "Photos"
        case .live: "Live Photos"
        case .video: "Videos"
        case .screenshot: "Screenshots"
        case .screenRecording: "Recordings"
        case .animated: "GIFs"
        }
    }

    var symbol: String {
        switch self {
        case .photo: "photo"
        case .live: "livephoto"
        case .video: "video"
        case .screenshot: "camera.viewfinder"
        case .screenRecording: "record.circle"
        case .animated: "square.stack.3d.forward.dottedline"
        }
    }
}
