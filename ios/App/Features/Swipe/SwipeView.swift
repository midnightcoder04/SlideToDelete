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
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init(deck: DeckID, title: String, app: AppModel) { _model = State(initialValue: SwipeModel(deck: deck, title: title, app: app)) }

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
        .safeAreaInset(edge: .bottom, spacing: 0) { if !isFull, !isFlat, preferences.showsButtons, model.phase == .swiping { buttons } }
        .safeAreaInset(edge: .trailing, spacing: 0) { if !isFull, isFlat, preferences.showsButtons, model.phase == .swiping { buttons } }
        .overlay(alignment: .bottom) { if isFull { fullScreenHints } }
        .overlay(alignment: .topLeading) { if isFull { leaveFullScreen } }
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
        .sheet(isPresented: $reviewing, onDismiss: { Task { await model.reloadAfterReview() } }) { ReviewView().inApp(app) }
        .sheet(isPresented: $model.isPickingAlbum) { AlbumPicker().inApp(app) }
        .sheet(item: $model.readingText) { TextSheet(assetID: $0.assetID) }
        .sheet(item: $model.sharing) { ShareSheet(assetIDs: [$0.assetID]) }
        .alert("Something didn't work", isPresented: Binding { model.notice != nil } set: { if !$0 { model.notice = nil } }) {} message: { Text(model.notice ?? "") }
        .interactiveDismissDisabled()
        .edgeBack(goBack)
    }

    /// One step: out of full screen, then out of the deck.
    private func goBack() {
        if isFull { withAnimation(.smooth) { model.leaveFullScreen() } } else { dismiss() }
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
                        .transition(.asymmetric(insertion: entrance(card, width: geometry.size.width), removal: .identity))
                }
            }
            .overlay(alignment: model.showsTutorial ? .center : .top) { SwipeStamp(model: model, size: geometry.size) }
            .overlay(alignment: .bottom) { VideoLine(model: model).padding(.horizontal, 22).padding(.bottom, isFull ? 34 : 4) }
            .overlay(alignment: .top) { if model.showsTutorial { TutorialPanel(model: model) } }
            .onChange(of: geometry.size, initial: true) { size = geometry.size }
        }
        .padding(.horizontal, isFull ? 0 : 14)
        .padding(.vertical, isFull ? 0 : 6)
        .frame(maxWidth: isFull ? .infinity : 900)
        .ignoresSafeArea(edges: isFull ? .all : [])
    }

    private func entrance(_ card: CardState, width: CGFloat) -> AnyTransition {
        guard let from = card.entersFrom else { return .identity }
        let tilt = reduceMotion ? 0 : Double(from.width / max(1, width)) * 11
        return .modifier(active: Entrance(offset: from, tilt: tilt), identity: Entrance(offset: .zero, tilt: 0))
    }

    private var header: some View {
        HStack(spacing: 12) {
            Button("Back", systemImage: "chevron.backward", action: goBack)
                .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
            VStack(alignment: .leading, spacing: 0) {
                Text(model.title).font(.headline).lineLimit(1)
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
            if !preferences.showsButtons, model.phase == .swiping {
                Button("Undo", systemImage: "arrow.uturn.backward") { model.undo(in: size) }
                    .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
                    .disabled(!model.canUndo || model.showsTutorial)
                    .contextMenu { changeAlbum }
            }
            if app.staged.count > 0 {
                Button { reviewing = true } label: {
                    Label { Text(app.staged.count, format: .number).contentTransition(.numericText()) } icon: { Image(systemName: "trash").symbolEffect(.bounce.down, value: model.deleteCount) }
                        .monospacedDigit().animation(.snappy, value: app.staged.count)
                }
                .buttonStyle(.glass).controlSize(.large)
                .accessibilityLabel("Review \(app.staged.count)")
                .accessibilityIdentifier("reviewButton")
                .transition(.scale(scale: 0.5).combined(with: .opacity))
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 6)
        .animation(.spring(response: 0.35, dampingFraction: 0.6), value: app.staged.count > 0)
    }

    @ViewBuilder private var buttons: some View {
        GlassEffectContainer(spacing: 4) {
            let layout = isFlat ? AnyLayout(VStackLayout(spacing: 8)) : AnyLayout(HStackLayout(spacing: 10))
            layout {
                ForEach(model.actions.buttons, id: \.self) { direction in
                    if let direction, let action = model.actions.action(for: direction) { actionButton(direction, action) } else { undoButton }
                }
            }
            .labelStyle(.iconOnly)
            .buttonBorderShape(.roundedRectangle(radius: isFlat ? 13 : 18))
            .controlSize(isFlat ? .regular : .extraLarge)
        }
        .disabled(model.showsTutorial)
        .padding(8)
        .contextMenu { changeAlbum }
    }

    @ViewBuilder private var changeAlbum: some View {
        if preferences.actions.direction(of: SwipeAction.album) != nil { Button("Change album", systemImage: "rectangle.stack") { model.isPickingAlbum = true } }
    }

    private var leaveFullScreen: some View {
        Button("Back", systemImage: "chevron.backward", action: goBack)
            .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
            .environment(\.colorScheme, .dark)
            .padding(.horizontal, 14)
            .padding(.vertical, 6)
            .accessibilityIdentifier("leaveFullScreen")
    }

    private var undoButton: some View {
        Button { model.undo(in: size) } label: { buttonIcon("Undo", "arrow.uturn.backward", value: model.undoCount) }
            .buttonStyle(.glass)
            .disabled(!model.canUndo)
    }

    private func actionButton(_ direction: SwipeDirection, _ action: SwipeAction) -> some View {
        Button { model.swipe(direction, in: size) } label: {
            buttonIcon(action.title, action.symbol, value: model.lastAction == action ? model.actionCount : 0, isMain: action == .keep)
                .foregroundStyle(.white)
        }
        .buttonStyle(.glassProminent)
        .tint(action.color)
        .accessibilityIdentifier("action-\(action.rawValue)")
    }

    /// Hops when its action happens, by tap or by swipe. Keep is the wide one in the middle.
    private func buttonIcon(_ title: LocalizedStringResource, _ symbol: String, value: Int, isMain: Bool = false) -> some View {
        Label { Text(title) } icon: { Image(systemName: symbol).fontWeight(isMain ? .bold : .semibold).symbolEffect(.bounce.up, value: value) }
            .frame(width: isFlat ? nil : isMain ? 44 : 22, height: isFlat ? nil : 24)
    }

    /// Arrow keys and Command-Z, for iPad and Mac keyboards.
    private var shortcuts: some View {
        ZStack {
            ForEach(model.actions.assigned, id: \.direction) { entry in
                Button("") { model.swipe(entry.direction, in: size) }.keyboardShortcut(entry.direction.key, modifiers: [])
            }
            Button("") { model.undo(in: size) }.keyboardShortcut("z")
            Button("", action: goBack).keyboardShortcut(.cancelAction)
        }
        .opacity(0)
        .accessibilityHidden(true)
    }

    private var fullScreenHints: some View {
        VStack(spacing: 14) {
            if model.showsUndoHint {
                Button("Undo", systemImage: "arrow.uturn.backward") { model.undo(in: size) }
                    .buttonStyle(.glass).buttonBorderShape(.roundedRectangle(radius: 16)).controlSize(.large)
                    .transition(.opacity)
            }
            FadingHint(isVideo: model.top?.item.type == .video)
        }
        .padding(.bottom, model.top?.item.type == .video ? 58 : 30)
        .animation(.smooth, value: model.showsUndoHint)
    }

    private func toggleSound() {
        preferences.videoSoundOn.toggle()
        model.video.setSound(preferences.videoSoundOn)
    }
}

/// An undone card on its way back to the pile.
private struct Entrance: ViewModifier {
    let offset: CGSize
    let tilt: Double

    func body(content: Content) -> some View {
        content.rotationEffect(.degrees(tilt), anchor: .bottom).offset(offset)
    }
}

private struct FadingHint: View {
    let isVideo: Bool
    @State private var visible = true

    var body: some View {
        Text(isVideo ? "Hold the right side to play fast, the left to rewind." : "Double tap to go back. Tap with two fingers to undo.")
            .multilineTextAlignment(.center)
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
