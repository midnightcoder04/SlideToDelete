import AVFoundation
import Photos
import SlideCore
import SwiftUI

/// Plays the video on the top card, looping and muted unless the user turned sound on.
@Observable
final class VideoController {
    private(set) var itemID: Int64?
    private(set) var isReady = false
    /// The original is only in iCloud; playing it needs the user's go-ahead.
    private(set) var needsDownload = false
    private(set) var isDownloading = false
    private(set) var progress = 0.0
    /// In seconds; 0 until known.
    private(set) var duration = 0.0
    /// Held down: plays fast in one direction.
    var skim: Skim? {
        didSet {
            guard isReady, skim != oldValue else { return }
            if let skim { skimmer.start(skim, on: player) } else { skimmer.stop(on: player) }
        }
    }

    @ObservationIgnored private let skimmer = Skimmer()
    @ObservationIgnored private var isScrubbing = false
    @ObservationIgnored private var isSeeking = false

    @ObservationIgnored let player = AVPlayer()
    @ObservationIgnored private var loop: (any NSObjectProtocol)?
    @ObservationIgnored private var ticker: Any?

    init() {
        player.allowsExternalPlayback = false
        player.preventsDisplaySleepDuringVideoPlayback = false
    }

    func show(_ item: MediaItem?, soundOn: Bool) async {
        guard let item, item.type == .video else { return stop() }
        if itemID != item.id {
            stop()
            itemID = item.id
        }
        setSound(soundOn)
        await load(item, allowDownload: false)
    }

    func download(_ item: MediaItem) async {
        isDownloading = true
        await load(item, allowDownload: true)
        isDownloading = false
    }

    private func load(_ item: MediaItem, allowDownload: Bool) async {
        guard !isReady, let playerItem = await Self.playerItem(item.assetID, allowDownload: allowDownload) else {
            if itemID == item.id, !isReady { needsDownload = true }
            return
        }
        guard itemID == item.id, !Task.isCancelled else { return }
        needsDownload = false
        player.replaceCurrentItem(with: playerItem.value)
        loop = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: playerItem.value, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated {
                self?.player.seek(to: .zero)
                if self?.isScrubbing != true { self?.player.rate = self?.skim == .forward ? 2 : 1 }
            }
        }
        ticker = player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 10), queue: .main) { [weak self] time in
            MainActor.assumeIsolated {
                guard let self, let duration = self.player.currentItem?.duration.seconds, duration.isFinite, duration > 0 else { return }
                self.duration = duration
                if !self.isScrubbing { self.progress = min(1, time.seconds / duration) }
            }
        }
        isReady = true
        player.play()
    }

    /// Follows the finger on the line. Only the newest place is looked up, so a fast finger never waits for old ones.
    func scrub(to fraction: Double) {
        guard isReady, duration > 0 else { return }
        if !isScrubbing {
            isScrubbing = true
            player.pause()
        }
        progress = min(1, max(0, fraction))
        guard !isSeeking else { return }
        isSeeking = true
        Task {
            var shown = -1.0
            while isScrubbing, shown != progress {
                shown = progress
                await seek(to: shown, slack: 0.1)
            }
            isSeeking = false
        }
    }

    func endScrub() {
        guard isScrubbing else { return }
        isScrubbing = false
        let target = progress, id = itemID
        Task {
            await seek(to: target, slack: 0)
            if itemID == id, isReady, !isScrubbing { player.play() }
        }
    }

    private func seek(to fraction: Double, slack: Double) async {
        // Not quite the end, which would start the video over.
        let time = CMTime(seconds: min(fraction * duration, max(0, duration - 0.05)), preferredTimescale: 600)
        let tolerance = CMTime(seconds: slack, preferredTimescale: 600)
        await player.seek(to: time, toleranceBefore: tolerance, toleranceAfter: tolerance)
    }

    func setSound(_ on: Bool) {
        player.isMuted = !on
        // Muted playback must not stop the user's music. With sound on, the video is what they want to hear.
        try? AVAudioSession.sharedInstance().setCategory(on ? .playback : .ambient)
    }

    func stop() {
        player.pause()
        player.replaceCurrentItem(with: nil)
        if let loop { NotificationCenter.default.removeObserver(loop) }
        if let ticker { player.removeTimeObserver(ticker) }
        loop = nil
        ticker = nil
        itemID = nil
        isReady = false
        needsDownload = false
        skimmer.stop(on: player, plays: false)
        skim = nil
        isScrubbing = false
        progress = 0
        duration = 0
    }

    nonisolated struct Box: @unchecked Sendable { let value: AVPlayerItem }

    @concurrent nonisolated static func playerItem(_ assetID: String, allowDownload: Bool) async -> Box? {
        guard let asset = PhotoLibrary.asset(assetID) else { return nil }
        let options = PHVideoRequestOptions()
        options.isNetworkAccessAllowed = allowDownload
        options.deliveryMode = .automatic
        return await withCheckedContinuation { continuation in
            ImageLoader.manager.requestPlayerItem(forVideo: asset, options: options) { item, _ in
                continuation.resume(returning: item.map(Box.init))
            }
        }
    }
}

struct PlayerView: UIViewRepresentable {
    let player: AVPlayer

    final class View: UIView {
        override static var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    }

    func makeUIView(context: Context) -> View {
        let view = View()
        view.playerLayer.player = player
        view.playerLayer.videoGravity = .resizeAspect
        view.isUserInteractionEnabled = false
        return view
    }

    func updateUIView(_ view: View, context: Context) {}

    static func dismantleUIView(_ view: View, coordinator: ()) { view.playerLayer.player = nil }
}
