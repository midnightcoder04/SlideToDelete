import AVFoundation
import SlideCore
import SwiftUI

/// What holding a video does.
enum Skim { case back, forward }

/// Plays a video at double speed, forward or backward, for as long as it is held. Backward is done by jumping, because
/// many videos cannot be played that way.
final class Skimmer {
    private var rewind: Task<Void, Never>?

    func start(_ skim: Skim, on player: AVPlayer) {
        rewind?.cancel()
        guard skim == .back else {
            player.rate = 2
            return
        }
        player.pause()
        rewind = Task {
            let clock = ContinuousClock()
            var position = player.currentTime().seconds
            var last = clock.now
            while !Task.isCancelled, position.isFinite {
                try? await clock.sleep(for: .milliseconds(90))
                if Task.isCancelled { return }
                let now = clock.now
                position = max(0, position - 2 * ((now - last) / .seconds(1)))
                last = now
                let slack = CMTime(value: 1, timescale: 20)
                await player.seek(to: CMTime(seconds: position, preferredTimescale: 600), toleranceBefore: slack, toleranceAfter: slack)
            }
        }
    }

    func stop(on player: AVPlayer, plays: Bool = true) {
        rewind?.cancel()
        rewind = nil
        if plays { player.rate = 1 }
    }
}

/// The line under a video: shows where it is, and jumps to where it is touched or dragged. Lies over the pile, not on
/// the card, so dragging it never swipes.
struct VideoLine: View {
    let model: SwipeModel
    @GestureState private var isHeld = false

    private var video: VideoController { model.video }

    var body: some View {
        if let top = model.top, top.item.type == .video, video.itemID == top.id, video.isReady, video.duration > 0, !top.isHeld, !model.showsTutorial {
            GeometryReader { geometry in
                ZStack(alignment: .leading) {
                    Capsule().fill(.white.opacity(0.35))
                    Capsule().fill(.white).frame(width: geometry.size.width * video.progress)
                }
                .frame(height: isHeld ? 9 : 4)
                .shadow(color: .black.opacity(0.4), radius: 3)
                .frame(maxHeight: .infinity)
                .contentShape(.rect)
                .gesture(
                    DragGesture(minimumDistance: 0)
                        .updating($isHeld) { _, held, _ in held = true }
                        .onChanged { video.scrub(to: $0.location.x / max(1, geometry.size.width)) }
                )
            }
            .frame(height: 40)
            .overlay(alignment: .top) {
                if isHeld {
                    Text(verbatim: "\(clock(video.progress * video.duration)) / \(clock(video.duration))")
                        .font(.footnote.weight(.semibold)).monospacedDigit().foregroundStyle(.white)
                        .padding(.horizontal, 12).padding(.vertical, 6)
                        .background(.black.opacity(0.6), in: .capsule)
                        .offset(y: -30)
                }
            }
            .animation(.snappy(duration: 0.15), value: isHeld)
            // Also when iOS takes the touch away.
            .onChange(of: isHeld) { _, held in if !held { video.endScrub() } }
            .accessibilityElement()
            .accessibilityLabel("Position in the video")
            .accessibilityValue(clock(video.progress * video.duration))
            .accessibilityAdjustableAction { direction in
                let step = max(1, video.duration / 10) / video.duration
                video.scrub(to: video.progress + (direction == .increment ? step : -step))
                video.endScrub()
            }
            .accessibilityIdentifier("videoLine")
        }
    }

    private func clock(_ seconds: Double) -> String {
        Duration.seconds(seconds).formatted(.time(pattern: seconds >= 3600 ? .hourMinuteSecond : .minuteSecond))
    }
}
