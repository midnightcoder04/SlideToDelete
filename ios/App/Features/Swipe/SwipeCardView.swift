import Photos
import PhotosUI
import SlideCore
import SwiftUI

/// One card. Moving it only changes this view's transform; the picture itself is not redrawn.
struct SwipeCardView: View {
    let card: CardState
    let model: SwipeModel
    let size: CGSize
    let isTop: Bool

    @State private var armed: SwipeDirection?
    @State private var zoomStart: CGFloat?
    @State private var panStart: CGSize?
    @State private var showsLive = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var isFull: Bool { model.isFullScreen }

    var body: some View {
        CardPicture(item: card.item, size: size, isFullScreen: isFull)
            .overlay { if isTop, card.item.type == .video { VideoOverlay(item: card.item, video: model.video) } }
            .overlay { if showsLive { LivePhotoPlayer(assetID: card.item.assetID, size: size) } }
            .scaleEffect(card.zoom)
            .offset(card.pan)
            .overlay(alignment: .bottom) { if !isFull { CardInfo(item: card.item, model: model) } }
            .overlay(alignment: .topTrailing) {
                if !isFull, card.item.isScreenshot {
                    Button("Copy text", systemImage: "text.viewfinder") { model.readingText = card.item }
                        .font(.footnote.weight(.semibold)).buttonStyle(.glass).padding(16)
                        .accessibilityIdentifier("copyText")
                }
            }
            .overlay { SwipeTint(card: card, model: model, size: size) }
            .frame(width: size.width, height: size.height)
            .clipShape(.rect(cornerRadius: isFull ? 0 : 30, style: .continuous))
            .contentShape(.rect)
            .modifier(CardMotion(card: card, model: model, isTop: isTop, size: size, reduceMotion: reduceMotion))
            .gesture(drag, isEnabled: isTop)
            .gesture(MultiTap(taps: isFull ? 2 : 1, isEnabled: isTop) { tapped() })
            .gesture(MultiTap(fingers: 2, isEnabled: isTop && isFull) { model.undo(in: size) })
            .gesture(Hold(isEnabled: isTop) { held($0) })
            .simultaneousGesture(magnify, isEnabled: isTop && isFull)
            .allowsHitTesting(isTop)
            .sensoryFeedback(.selection, trigger: armed) { _, new in new != nil }
            .accessibilityElement()
            .accessibilityHidden(!isTop)
            .accessibilityLabel(card.item.spokenText)
            .accessibilityAddTraits(.isImage)
            .accessibilityIdentifier(isTop ? "topCard" : "")
            .accessibilityActions {
                ForEach(model.actions.distinct, id: \.direction) { entry in
                    Button { model.swipe(entry.direction, in: size) } label: { Text(entry.action.title) }
                }
                if card.item.isScreenshot { Button("Copy text") { model.readingText = card.item } }
                if model.canUndo { Button("Undo") { model.undo(in: size) } }
                Button(isFull ? "Exit full screen" : "Full screen") { tapped() }
            }
    }

    private func tapped() {
        guard !model.showsTutorial else { return }
        withAnimation(.smooth(duration: 0.3)) {
            card.zoom = 1
            card.pan = .zero
            model.isFullScreen.toggle()
        }
    }

    /// A video plays fast: forward when held on the right half, backward on the left.
    private func held(_ place: CGPoint?) {
        if card.item.type == .video {
            model.video.skim = place.map { $0.x < size.width / 2 ? .back : .forward }
        } else if card.item.isLivePhoto {
            showsLive = place != nil
        }
    }

    private var drag: some Gesture {
        DragGesture(minimumDistance: 6, coordinateSpace: .global)
            .onChanged { value in
                // From the edge it is iOS's gesture for going back.
                guard value.startLocation.x > EdgeBack.width else { return }
                if card.zoom > 1.01 {
                    let start = panStart ?? card.pan
                    panStart = start
                    card.pan = CGSize(width: start.width + value.translation.width, height: start.height + value.translation.height)
                    return
                }
                if !card.isHeld { withAnimation(.spring(response: 0.28, dampingFraction: 0.6)) { card.isHeld = true } }
                card.offset = value.translation
                let now = SwipeThreshold.indicator(offset: value.translation, card: size, active: model.actions.activeDirections)
                let next = now.progress >= 1 ? now.direction : nil
                if next != armed { armed = next }
            }
            .onEnded { value in
                armed = nil
                guard value.startLocation.x > EdgeBack.width else { return }
                if panStart != nil || card.zoom > 1.01 {
                    panStart = nil
                    settleZoom()
                    return
                }
                let direction = SwipeThreshold.decide(offset: value.translation, velocity: value.velocity, card: size, active: model.actions.activeDirections)
                if let direction { model.swipe(direction, velocity: value.velocity, in: size) } else { model.springBack() }
            }
    }

    private var magnify: some Gesture {
        MagnifyGesture()
            .onChanged { value in
                let start = zoomStart ?? card.zoom
                zoomStart = start
                card.offset = .zero
                card.zoom = min(6, max(0.8, start * value.magnification))
            }
            .onEnded { _ in
                zoomStart = nil
                settleZoom()
            }
    }

    /// Back to fitting when zoomed out, and never panned past the picture's edge.
    private func settleZoom() {
        withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
            if card.zoom <= 1.05 {
                card.zoom = 1
                card.pan = .zero
            } else {
                let x = size.width * (card.zoom - 1) / 2, y = size.height * (card.zoom - 1) / 2
                card.pan = CGSize(width: min(x, max(-x, card.pan.width)), height: min(y, max(-y, card.pan.height)))
            }
        }
    }
}

/// Reads the drag offset on its own, so the card's contents are not evaluated again for every frame. The card below
/// waits a little smaller and grows as the top one moves away, then pops into place.
private struct CardMotion: ViewModifier {
    let card: CardState
    let model: SwipeModel
    let isTop: Bool
    let size: CGSize
    let reduceMotion: Bool

    private var scale: CGFloat {
        if reduceMotion || card.isLeaving { return 1 }
        if isTop { return card.isHeld ? 1.025 : 1 }
        guard let top = model.top else { return 1 }
        let travelled = hypot(top.offset.width / max(1, size.width), top.offset.height / max(1, size.height))
        return 0.92 + 0.05 * min(1, travelled * 2)
    }

    func body(content: Content) -> some View {
        content
            .scaleEffect(scale)
            .rotationEffect(.degrees(reduceMotion ? 0 : Double(card.offset.width / max(1, size.width)) * 11), anchor: .bottom)
            .offset(card.offset)
            .opacity(reduceMotion && card.isLeaving ? 0 : 1)
    }
}

/// The colour over the card that shows what letting go would do.
private struct SwipeTint: View {
    let card: CardState
    let model: SwipeModel
    let size: CGSize

    var body: some View {
        let now = SwipeThreshold.indicator(offset: card.offset, card: size, active: model.actions.activeDirections)
        if let direction = now.direction, let action = model.actions.action(for: direction) {
            action.color.opacity(0.38 * now.progress)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }
}

/// The word for what letting go would do. It stays in place over the pile: on the card it would move, tilt and be cut
/// off at the edge together with it.
struct SwipeStamp: View {
    let model: SwipeModel
    let size: CGSize

    var body: some View {
        let now = SwipeThreshold.indicator(offset: model.top?.offset ?? .zero, card: size, active: model.actions.activeDirections)
        ZStack {
            if let direction = now.direction, let action = model.actions.action(for: direction) {
                Label { Text(action.stamp) } icon: { Image(systemName: action.symbol) }
                    .font(.title2.weight(.heavy))
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .foregroundStyle(.white)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 11)
                    .background(action.color, in: .capsule)
                    .shadow(color: .black.opacity(0.25), radius: 8, y: 3)
                    .scaleEffect(now.progress >= 1 ? 1.12 : 0.85 + 0.15 * now.progress)
                    .animation(.spring(response: 0.22, dampingFraction: 0.55), value: now.progress >= 1)
                    .opacity(min(1, now.progress * 1.6))
            }
        }
        .padding(28)
        // Clear of the camera and the back button.
        .padding(.top, model.isFullScreen ? 84 : 0)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

private struct CardPicture: View {
    let item: MediaItem
    let size: CGSize
    let isFullScreen: Bool

    @State private var image: UIImage?
    @State private var backdrop: UIImage?
    @State private var onlyInCloud = false
    @State private var downloading = false
    @Environment(\.displayScale) private var scale

    var body: some View {
        ZStack {
            Color(white: isFullScreen ? 0 : 0.11)
            if let backdrop, !isFullScreen {
                Image(uiImage: backdrop).resizable().interpolation(.medium).scaledToFill().frame(width: size.width, height: size.height)
            }
            if let image {
                Image(uiImage: image).resizable().scaledToFit().frame(width: size.width, height: size.height)
            } else {
                ProgressView().tint(.white)
            }
        }
        .frame(width: size.width, height: size.height)
        .overlay(alignment: .topLeading) {
            if onlyInCloud, item.type == .image {
                Button {
                    downloading = true
                } label: {
                    Label(downloading ? "Loading" : "Load full quality", systemImage: "icloud.and.arrow.down").font(.footnote.weight(.semibold))
                }
                .buttonStyle(.glass)
                .disabled(downloading)
                .padding(16)
            }
        }
        // The size is left out on purpose: turning the phone must not load every picture again.
        .task(id: "\(item.id)-\(item.modifiedMillis)-\(downloading)") {
            let side = max(size.width, size.height) * scale
            for await result in ImageLoader.images(assetID: item.assetID, pixels: CGSize(width: side, height: side), fill: false, allowDownload: downloading) {
                image = result.image
                onlyInCloud = result.isOnlyInCloud
                if backdrop == nil { backdrop = await Self.makeBackdrop(result.image) }
            }
            downloading = false
        }
    }

    @concurrent private static func makeBackdrop(_ image: UIImage) async -> UIImage? { ImageLoader.backdrop(from: image) }
}

/// Size and date in one line, on a soft shade at the bottom of the card.
private struct CardInfo: View {
    let item: MediaItem
    let model: SwipeModel
    @State private var place = SmartStore.Place.unknown

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            if place != .unknown {
                Label(place == .here ? "On this device" : "Only in iCloud", systemImage: place == .here ? "iphone" : "icloud")
                    .font(.footnote.weight(.semibold))
                    .padding(.horizontal, 10).padding(.vertical, 5)
                    .background(place == .here ? AnyShapeStyle(SwipeAction.keep.color) : AnyShapeStyle(.black.opacity(0.5)), in: .capsule)
                    .padding(.bottom, 4)
            }
            HStack(spacing: 6) {
                Text(item.sizeText).fontWeight(.bold)
                Text(item.date, format: .dateTime.day().month().year()).opacity(0.9)
                if item.isFavorite { Image(systemName: "heart.fill") }
                if item.isLivePhoto { Image(systemName: "livephoto") }
                if let duration = item.durationText { Label(duration, systemImage: "play.fill").labelStyle(.titleAndIcon) }
            }
            .font(.subheadline)
            .lineLimit(1)
            .minimumScaleFactor(0.7)
        }
        .foregroundStyle(.white)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 22)
        // Room for the line of a video.
        .padding(.bottom, item.type == .video ? 42 : 16)
        .padding(.top, 40)
        .background(LinearGradient(colors: [.clear, .black.opacity(0.72)], startPoint: .top, endPoint: .bottom))
        .allowsHitTesting(false)
        .task { place = await model.place(of: item) }
    }
}

private struct VideoOverlay: View {
    let item: MediaItem
    let video: VideoController

    var body: some View {
        ZStack(alignment: .bottom) {
            if video.itemID == item.id {
                if video.isReady {
                    PlayerView(player: video.player)
                } else if video.needsDownload {
                    Button { Task { await video.download(item) } } label: {
                        Label(video.isDownloading ? "Loading" : "Play from iCloud", systemImage: "icloud.and.arrow.down")
                    }
                    .buttonStyle(.glass)
                    .disabled(video.isDownloading)
                    .frame(maxHeight: .infinity)
                }
                if let skim = video.skim {
                    Label(skim == .back ? "Rewind" : "2× speed", systemImage: skim == .back ? "backward.fill" : "forward.fill").font(.headline).foregroundStyle(.white)
                        .padding(.horizontal, 14).padding(.vertical, 8)
                        .background(.black.opacity(0.55), in: .capsule)
                        .frame(maxHeight: .infinity, alignment: .top)
                        .padding(.top, 70)
                }
            }
        }
    }
}

private struct LivePhotoPlayer: UIViewRepresentable {
    let assetID: String
    let size: CGSize

    func makeUIView(context: Context) -> PHLivePhotoView {
        let view = PHLivePhotoView()
        view.contentMode = .scaleAspectFit
        view.isUserInteractionEnabled = false
        view.isMuted = true
        if let asset = PhotoLibrary.asset(assetID) {
            let options = PHLivePhotoRequestOptions()
            options.deliveryMode = .highQualityFormat
            let scale = view.traitCollection.displayScale
            PHImageManager.default().requestLivePhoto(for: asset, targetSize: CGSize(width: size.width * scale, height: size.height * scale), contentMode: .aspectFit, options: options) { photo, _ in
                MainActor.assumeIsolated {
                    view.livePhoto = photo
                    view.startPlayback(with: .full)
                }
            }
        }
        return view
    }

    func updateUIView(_ view: PHLivePhotoView, context: Context) {}
}
