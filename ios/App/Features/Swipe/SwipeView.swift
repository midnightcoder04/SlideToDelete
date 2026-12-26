import SlideCore
import SwiftUI

/// A deck, full screen over the tabs.
struct SwipeView: View {
    @State private var model: SwipeModel
    @State private var size: CGSize = .zero
    @State private var reviewing = false
    @Environment(AppModel.self) private var app
    @Environment(Preferences.self) private var preferences
    @Environment(\.dismiss) private var dismiss
    @Environment(\.verticalSizeClass) private var height

    init(deck: DeckID, app: AppModel) { _model = State(initialValue: SwipeModel(deck: deck, app: app)) }

    private var isFull: Bool { model.isFullScreen }
    /// A phone held sideways: the buttons go beside the card, where there is room.
    private var isFlat: Bool { height == .compact }

    var body: some View {
        ZStack {
            (isFull ? Color.black : Color(.systemBackground)).ignoresSafeArea()
            switch model.phase {
            case .loading: ProgressView()
            case .finished: FinishedView(model: model, reviewing: $reviewing) { dismiss() }
            case .swiping: pile
            }
        }
        .safeAreaInset(edge: .top, spacing: 0) { if !isFull { header } }
        .safeAreaInset(edge: .bottom, spacing: 0) { if !isFull, !isFlat, model.phase == .swiping { buttons } }
        .safeAreaInset(edge: .trailing, spacing: 0) { if !isFull, isFlat, model.phase == .swiping { buttons } }
        .overlay(alignment: .bottom) { if isFull { fullScreenHints } }
        .background { shortcuts }
        .statusBarHidden(isFull)
        .persistentSystemOverlays(isFull ? .hidden : .automatic)
        .sensoryFeedback(.impact(weight: .medium), trigger: model.deleteCount)
        .sensoryFeedback(.impact(weight: .light), trigger: model.otherCount)
        .sensoryFeedback(.impact(flexibility: .soft), trigger: model.undoCount)
        .onAppear { app.isDeckOpen = true }
        .task { await model.open() }
        #if DEBUG
        .task { await FrameProbe.shared.swipeByItself(model) }
        #endif
        .task(id: model.top?.id) { await model.video.show(model.top?.item, soundOn: preferences.videoSoundOn) }
        .onChange(of: app.libraryVersion) { Task { await model.libraryChanged() } }
        .onDisappear {
            app.isDeckOpen = false
            model.close()
        }
        .sheet(isPresented: $reviewing, onDismiss: { Task { await model.reloadAfterReview() } }) { ReviewView() }
        .sheet(isPresented: $model.isPickingAlbum) { AlbumPicker() }
        .sheet(item: $model.sharing) { ShareSheet(item: $0) }
        .alert("Something didn't work", isPresented: Binding { model.notice != nil } set: { if !$0 { model.notice = nil } }) {} message: { Text(model.notice ?? "") }
        .interactiveDismissDisabled()
    }

    private var pile: some View {
        GeometryReader { geometry in
            let topID = model.top?.id
            ZStack {
                ForEach(Array(model.pile.enumerated()), id: \.element.id) { index, card in
                    SwipeCardView(card: card, model: model, size: geometry.size, isTop: card.id == topID)
                        .zIndex(Double(-index))
                        // Only the next card can show behind the top one; the others are loading ahead.
                        .opacity(card.isLeaving || index <= model.leaving.count + 1 ? 1 : 0)
                }
            }
            .overlay(alignment: .top) { if model.showsTutorial { TutorialPanel(model: model) } }
            .onChange(of: geometry.size, initial: true) { size = geometry.size }
        }
        .padding(.horizontal, isFull ? 0 : 14)
        .padding(.vertical, isFull ? 0 : 6)
        .frame(maxWidth: isFull ? .infinity : 900)
        .ignoresSafeArea(edges: isFull ? .all : [])
    }

    private var header: some View {
        HStack(spacing: 12) {
            Button("Close", systemImage: "xmark") { dismiss() }
                .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
            VStack(alignment: .leading, spacing: 0) {
                Text(model.deck.title).font(.headline).lineLimit(1)
                if model.phase == .swiping {
                    Text("\(model.stats.remainingCount) left").font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
                        .contentTransition(.numericText(countsDown: true))
                        .animation(.snappy, value: model.stats.remainingCount)
                        .accessibilityIdentifier("remaining")
                }
            }
            Spacer(minLength: 4)
            if model.top?.item.type == .video {
                Button(preferences.videoSoundOn ? "Mute videos" : "Turn on video sound", systemImage: preferences.videoSoundOn ? "speaker.wave.2.fill" : "speaker.slash.fill", action: toggleSound)
                    .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
            }
            if app.staged.count > 0 {
                Button { reviewing = true } label: {
                    Label("\(app.staged.count)", systemImage: "trash").monospacedDigit()
                }
                .buttonStyle(.glass).controlSize(.large)
                .accessibilityLabel("Review \(app.staged.count)")
                .accessibilityIdentifier("reviewButton")
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 6)
    }

    @ViewBuilder private var buttons: some View {
        GlassEffectContainer(spacing: 10) {
            let layout = isFlat ? AnyLayout(VStackLayout(spacing: 6)) : AnyLayout(HStackLayout(spacing: 12))
            layout {
                Button("Undo", systemImage: "arrow.uturn.backward") { model.undo(in: size) }
                    .buttonStyle(.glass)
                    .disabled(!model.canUndo)
                if preferences.showsButtons {
                    ForEach(model.actions.assigned, id: \.direction) { entry in
                        Button { model.swipe(entry.direction, in: size) } label: {
                            Label { Text(entry.action.title) } icon: { Image(systemName: entry.action.symbol).foregroundStyle(.white)
                                .symbolEffect(.bounce.up, value: model.lastAction == entry.action ? model.actionCount : 0) }
                        }
                        .buttonStyle(.glassProminent)
                        .tint(entry.action.color)
                        .accessibilityIdentifier("action-\(entry.action.rawValue)")
                    }
                }
            }
            .labelStyle(.iconOnly)
            .buttonBorderShape(.circle)
            .controlSize(isFlat ? .regular : .extraLarge)
        }
        .disabled(model.showsTutorial)
        .padding(8)
        .contextMenu {
            if preferences.actions.direction(of: SwipeAction.album) != nil { Button("Change album", systemImage: "rectangle.stack") { model.isPickingAlbum = true } }
        }
    }

    /// Arrow keys and Command-Z, for iPad and Mac keyboards.
    private var shortcuts: some View {
        ZStack {
            ForEach(model.actions.assigned, id: \.direction) { entry in
                Button("") { model.swipe(entry.direction, in: size) }.keyboardShortcut(entry.direction.key, modifiers: [])
            }
            Button("") { model.undo(in: size) }.keyboardShortcut("z")
            Button("") { if isFull { withAnimation(.smooth) { model.isFullScreen = false } } else { dismiss() } }.keyboardShortcut(.cancelAction)
        }
        .opacity(0)
        .accessibilityHidden(true)
    }

    private var fullScreenHints: some View {
        VStack(spacing: 14) {
            if model.showsUndoHint {
                Button("Undo", systemImage: "arrow.uturn.backward") { model.undo(in: size) }
                    .buttonStyle(.glass).controlSize(.large)
                    .transition(.opacity)
            }
            FadingHint()
        }
        .padding(.bottom, 30)
        .animation(.smooth, value: model.showsUndoHint)
    }

    private func toggleSound() {
        preferences.videoSoundOn.toggle()
        model.video.setSound(preferences.videoSoundOn)
    }
}

private struct FadingHint: View {
    @State private var visible = true

    var body: some View {
        Text("Double tap to go back. Tap with two fingers to undo.")
            .font(.footnote.weight(.medium))
            .foregroundStyle(.white)
            .padding(.horizontal, 14).padding(.vertical, 8)
            .background(.black.opacity(0.55), in: .capsule)
            .opacity(visible ? 1 : 0)
            .allowsHitTesting(false)
            .task {
                try? await Task.sleep(for: .seconds(2.5))
                withAnimation(.smooth) { visible = false }
            }
    }
}

private struct TutorialPanel: View {
    let model: SwipeModel

    var body: some View {
        let steps = model.tutorialSteps
        let index = min(model.tutorialIndex, steps.count - 1)
        let isLast = index == steps.count - 1
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Step \(index + 1) of \(steps.count)").font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
                Spacer()
                if !isLast { Button("Skip") { model.preferences.tutorialSeen = true } }
            }
            ForEach(steps[index].moves, id: \.direction) { move in
                Label {
                    Text("Swipe \(String(localized: move.direction.title).lowercased()) to \(String(localized: move.action.hint)).")
                } icon: {
                    Image(systemName: move.direction.symbol).foregroundStyle(move.action.color)
                }
                .font(.title3.weight(.bold))
            }
            Text(isLast
                ? "Nothing is deleted until you open Review and confirm. Undo brings back the last card."
                : "Try it on this card. It springs back and nothing is recorded.")
                .font(.subheadline)
            if isLast {
                Button { model.preferences.tutorialSeen = true } label: { Text("Start swiping").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent).tint(.brandFill).buttonBorderShape(.capsule).controlSize(.large)
            }
        }
        .padding(18)
        .background(.regularMaterial, in: .rect(cornerRadius: 24))
        .padding(12)
        .animation(.smooth, value: index)
    }
}

private struct FinishedView: View {
    let model: SwipeModel
    @Binding var reviewing: Bool
    let close: () -> Void

    private var skipped: Int { model.stats.undecidedCount }

    var body: some View {
        ContentUnavailableView {
            Label(model.stats.itemCount == 0 ? "Nothing here" : "All sorted", systemImage: model.stats.itemCount == 0 ? "photo" : "checkmark.seal.fill")
        } description: {
            if model.stats.itemCount == 0 {
                Text("This deck has no photos or videos.")
            } else if model.recap.kept + model.recap.listed > 0 {
                Text("You kept \(model.recap.kept) and put \(model.recap.listed) on the delete list (\(model.recap.listedBytes.sizeText)).")
            } else {
                Text("You have been through everything in this deck.")
            }
        } actions: {
            if model.recap.listed > 0 {
                Button("Open Review") { reviewing = true }.buttonStyle(.glassProminent).tint(.brandFill)
            }
            if skipped > 0 {
                Button("Bring back \(skipped) skipped") { Task { await model.bringBackSkipped() } }.buttonStyle(.glass)
            }
            if model.canUndo { Button("Undo last swipe") { model.undo(in: CGSize(width: 400, height: 700)) }.buttonStyle(.glass) }
            Button("Back to decks", action: close).buttonStyle(.glass)
        }
        .controlSize(.large)
    }
}
