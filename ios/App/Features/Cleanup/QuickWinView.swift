import SlideCore
import SwiftUI

/// A guided first clean-up: extra copies and the biggest videos, then straight to Review.
struct QuickWinView: View {
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences
    @Environment(\.dismiss) private var dismiss
    @State private var videos: Set<Int64> = []
    @State private var withCopies = true

    private var win: QuickWin { QuickWin(model.smart ?? SmartSnapshot()) }

    var body: some View {
        let win = win
        let chosen = (withCopies ? win.extras : []) + win.videos.filter { videos.contains($0.id) }
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    Text("Two safe places to start. Nothing is deleted yet: you check it all in Review.").foregroundStyle(.secondary)
                    if !win.extras.isEmpty {
                        Card {
                            Toggle(isOn: $withCopies) {
                                VStack(alignment: .leading) {
                                    Text("Extra copies").font(.headline)
                                    Text("\(win.extras.count) identical files, \(SmartSnapshot.bytes(win.extras).sizeText). One of each stays.").font(.subheadline).foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                    if !win.videos.isEmpty {
                        Text("Your biggest videos").font(.title2.bold())
                        Text("Tap the ones you no longer need.").font(.subheadline).foregroundStyle(.secondary)
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 6)], spacing: 6) {
                            ForEach(win.videos) { item in PickCell(item: item, isPicked: videos.contains(item.id)) { videos.formSymmetricDifference([item.id]) } }
                        }
                    }
                }
                .padding()
            }
            .background(Color(.systemGroupedBackground))
            .safeAreaInset(edge: .bottom) {
                Button { finish(chosen) } label: {
                    Text(chosen.isEmpty ? "Tick what can go" : "Review \(SmartSnapshot.bytes(chosen).sizeText)").fontWeight(.semibold).frame(maxWidth: .infinity)
                }
                .buttonStyle(.glassProminent).tint(.brandFill).controlSize(.extraLarge).disabled(chosen.isEmpty)
                .accessibilityIdentifier("quickWinReview")
                .frame(maxWidth: 560).padding()
            }
            .navigationTitle("Quick win")
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
    }

    private func finish(_ items: [SmartItem]) {
        preferences.quickWinDone = true
        Task {
            _ = try? await model.browse.stage(items.map(\.id), source: .cleanup)
            dismiss()
            model.isReviewing = true
        }
    }
}

/// Home's offer, while nothing has been deleted yet and there is enough to find.
struct QuickWinCard: View {
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences
    @State private var isOpen = false

    /// The simulator's library is too small to be worth the offer.
    private var isForced: Bool {
        #if DEBUG
        ProcessInfo.processInfo.arguments.contains("-offerQuickWin")
        #else
        false
        #endif
    }

    var body: some View {
        if let snapshot = model.smart, !preferences.quickWinDone, model.progress.lifetimeItems == 0 {
            let win = QuickWin(snapshot)
            if win.isWorthwhile || isOpen || isForced {
                Card {
                    HStack {
                        Label("Your first quick win", systemImage: "sparkles").font(.headline)
                        Spacer()
                        Button("Not now", systemImage: "xmark") { withAnimation { preferences.quickWinDone = true } }
                            .labelStyle(.iconOnly).foregroundStyle(.secondary)
                    }
                    Text("Up to \(win.bytes.sizeText) in extra copies and big videos. It takes about two minutes.").font(.subheadline).foregroundStyle(.secondary)
                    Button("Have a look") { isOpen = true }.buttonStyle(.borderedProminent).tint(.brandFill).buttonBorderShape(.capsule).accessibilityIdentifier("quickWin")
                }
                .sheet(isPresented: $isOpen) { QuickWinView().inApp(model) }
            }
        }
    }
}
