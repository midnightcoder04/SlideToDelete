import AVFoundation
import SlideCore
import SwiftUI

struct TrimTarget: Identifiable { let id: Int64, assetID: String }

/// Choose the part of a video to keep.
struct TrimView: View {
    let target: TrimTarget
    @Environment(AppModel.self) private var model
    @Environment(Preferences.self) private var preferences
    @Environment(\.dismiss) private var dismiss
    @State private var player: AVPlayer?
    @State private var isOnlyInCloud = false
    @State private var length = 0.0
    @State private var start = 0.0
    @State private var end = 0.0
    @State private var frames: [UIImage] = []
    @State private var listsOriginal = false
    @State private var stopper: Any?

    private var isChanged: Bool { end - start < length - 0.05 }

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                ZStack {
                    if let player { PlayerPicture(player: player) } else if isOnlyInCloud {
                        Button("Load from iCloud", systemImage: "icloud.and.arrow.down") { Task { await load(allowDownload: true) } }.buttonStyle(.glass)
                    } else { ProgressView() }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .contentShape(.rect)
                .onTapGesture { toggle() }
                .accessibilityLabel("Video")
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { toggle() }
                // Out to the screen's edge, but not over the handles below.
                .padding(.horizontal, -16)
                .edgeBack { dismiss() }
                if length > 0 {
                    VStack(spacing: 14) {
                        HStack {
                            Text(start.clockText)
                            Spacer()
                            Text("Keeps \((end - start).clockText)").fontWeight(.semibold)
                            Spacer()
                            Text(end.clockText)
                        }
                        .font(.subheadline).monospacedDigit()
                        TrimBar(length: length, frames: frames, start: $start, end: $end) { seek($0) }.frame(height: 56)
                        Toggle("Put the original on the delete list", isOn: $listsOriginal).font(.subheadline)
                        Button { save() } label: { Text("Save the shorter copy").fontWeight(.semibold).frame(maxWidth: .infinity) }
                            .buttonStyle(.glassProminent).tint(.brandFill).controlSize(.extraLarge).disabled(!isChanged)
                            .accessibilityIdentifier("saveTrim")
                    }
                    .frame(maxWidth: 620)
                }
            }
            .padding()
            .background(.black)
            .navigationTitle("Shorten")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
        .environment(\.colorScheme, .dark)
        .task { await load(allowDownload: false) }
        .onDisappear {
            if let stopper { player?.removeTimeObserver(stopper) }
            player?.pause()
        }
    }

    private func load(allowDownload: Bool) async {
        isOnlyInCloud = false
        guard let item = await VideoController.playerItem(target.assetID, allowDownload: allowDownload)?.value else {
            isOnlyInCloud = true
            return
        }
        let new = AVPlayer(playerItem: item)
        new.isMuted = !preferences.videoSoundOn
        player = new
        guard let seconds = try? await item.asset.load(.duration).seconds, seconds.isFinite else { return }
        length = seconds
        end = seconds
        // Playing loops inside the chosen part.
        stopper = new.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 20), queue: .main) { time in
            MainActor.assumeIsolated { if new.rate > 0, time.seconds >= end - 0.03 { new.seek(to: CMTime(seconds: start, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) } }
        }
        let generator = AVAssetImageGenerator(asset: item.asset)
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 160, height: 160)
        for await result in generator.images(for: (0..<10).map { CMTime(seconds: seconds * (Double($0) + 0.5) / 10, preferredTimescale: 600) }) {
            if let image = try? result.image { frames.append(UIImage(cgImage: image)) }
        }
    }

    private func toggle() {
        guard let player else { return }
        if player.rate > 0 { return player.pause() }
        if player.currentTime().seconds >= end - 0.1 || player.currentTime().seconds < start { seek(start) }
        player.play()
    }

    private func seek(_ seconds: Double) {
        player?.pause()
        player?.seek(to: CMTime(seconds: seconds, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: CMTime(value: 1, timescale: 20))
    }

    private func save() {
        var settings = preferences.shrinkSettings
        settings.listsOriginals = listsOriginal
        Task {
            try? await model.shrinker.add([target.id], kind: .trim, settings: settings, range: start...end)
            dismiss()
        }
    }
}

private extension Double {
    var clockText: String { Duration.seconds(self).formatted(.time(pattern: self >= 3600 ? .hourMinuteSecond : .minuteSecond(padMinuteToLength: 1, fractionalSecondsLength: 1))) }
}

/// Little frames with a handle at each end.
private struct TrimBar: View {
    let length: Double
    let frames: [UIImage]
    @Binding var start: Double
    @Binding var end: Double
    let moved: (Double) -> Void

    private let handle: CGFloat = 18
    private var minimum: Double { min(VideoShrinker.minTrimSeconds, length) }

    var body: some View {
        GeometryReader { geometry in
            let width = geometry.size.width - 2 * handle, height = geometry.size.height
            let left = width * start / length, right = width * end / length
            ZStack(alignment: .leading) {
                HStack(spacing: 0) {
                    ForEach(frames.indices, id: \.self) { i in Image(uiImage: frames[i]).resizable().scaledToFill().frame(width: width / 10, height: height).clipped() }
                }
                .frame(width: width, height: height, alignment: .leading).background(Color(white: 0.15)).offset(x: handle)
                Color.black.opacity(0.65).frame(width: left).offset(x: handle)
                Color.black.opacity(0.65).frame(width: width - right).offset(x: handle + right)
                RoundedRectangle(cornerRadius: 8).strokeBorder(.yellow, lineWidth: 3).frame(width: right - left + 2 * handle).offset(x: left).allowsHitTesting(false)
                grip("chevron.compact.left").offset(x: left)
                    .gesture(drag(width) { start = min(max(0, $0), end - minimum); moved(start) })
                    .accessibilityElement().accessibilityLabel("Start").accessibilityValue(start.clockText).accessibilityIdentifier("trimStart")
                    .accessibilityAdjustableAction { start = min(max(0, start + ($0 == .increment ? 0.5 : -0.5)), end - minimum); moved(start) }
                grip("chevron.compact.right").offset(x: right + handle)
                    .gesture(drag(width) { end = max(min(length, $0), start + minimum); moved(end) })
                    .accessibilityElement().accessibilityLabel("End").accessibilityValue(end.clockText).accessibilityIdentifier("trimEnd")
                    .accessibilityAdjustableAction { end = max(min(length, end + ($0 == .increment ? 0.5 : -0.5)), start + minimum); moved(end) }
            }
            .coordinateSpace(.named("bar"))
        }
    }

    private func grip(_ symbol: String) -> some View {
        Image(systemName: symbol).font(.headline.weight(.heavy)).foregroundStyle(.black)
            .frame(width: handle).frame(maxHeight: .infinity).background(.yellow, in: .rect(cornerRadius: 6)).contentShape(.rect.inset(by: -14))
    }

    private func drag(_ width: CGFloat, _ change: @escaping (Double) -> Void) -> some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .named("bar")).onChanged { change(Double(($0.location.x - handle) / width) * length) }
    }
}

private struct PlayerPicture: UIViewRepresentable {
    let player: AVPlayer

    final class View: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
    }

    func makeUIView(context: Context) -> View {
        let view = View()
        (view.layer as? AVPlayerLayer)?.player = player
        return view
    }

    func updateUIView(_ view: View, context: Context) {}
}
