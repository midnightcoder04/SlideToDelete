#if DEBUG
import QuartzCore
import SlideCore
import UIKit

/// Development only: with -measureFrames the app opens a deck, drags and swipes by itself, and writes how long the main
/// thread is busy per pass and which frames came late.
final class FrameProbe: NSObject {
    static let shared = FrameProbe()
    private var link: CADisplayLink?
    private var last: CFTimeInterval = 0
    private var started: CFTimeInterval = 0
    private var frames = 0
    private var late: [Double] = []
    private var busy: [Double] = []

    static let isAsked = ProcessInfo.processInfo.arguments.contains("-measureFrames")

    func swipeByItself(_ model: SwipeModel) async {
        guard Self.isAsked else { return }
        try? await Task.sleep(for: .seconds(3))
        start()
        let size = CGSize(width: 374, height: 640)
        for i in 0..<200 {
            guard let card = model.top else { break }
            let way: CGFloat = i % 2 == 0 ? -1 : 1
            for step in 1...12 {
                card.offset = CGSize(width: way * CGFloat(step) * 13, height: CGFloat(step))
                try? await Task.sleep(for: .milliseconds(8))
            }
            model.swipe(way < 0 ? .left : .right, velocity: CGSize(width: way * 1500, height: 0), in: size)
            try? await Task.sleep(for: .milliseconds(350))
            if i % 12 == 11 {
                for _ in 0..<12 { model.undo(in: size); try? await Task.sleep(for: .milliseconds(120)) }
            }
        }
    }

    private func start() {
        guard link == nil else { return }
        let link = CADisplayLink(target: self, selector: #selector(tick))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        self.link = link
        let observer = CFRunLoopObserverCreateWithHandler(nil, CFRunLoopActivity([.afterWaiting, .beforeWaiting]).rawValue, true, .max) { [weak self] _, activity in
            MainActor.assumeIsolated {
                guard let self else { return }
                if activity == .afterWaiting { self.started = CACurrentMediaTime() } else if self.started > 0 { self.busy.append((CACurrentMediaTime() - self.started) * 1000) }
            }
        }
        CFRunLoopAddObserver(CFRunLoopGetMain(), observer, .commonModes)
        Task { while true { try? await Task.sleep(for: .seconds(2)); self.write() } }
    }

    @objc private func tick(_ link: CADisplayLink) {
        if last > 0 {
            frames += 1
            let gap = (link.timestamp - last) * 1000
            if gap > link.duration * 1500 { late.append(gap) }
        }
        last = link.timestamp
    }

    private func write() {
        let sorted = busy.sorted()
        func p(_ q: Double) -> Double { sorted.isEmpty ? 0 : sorted[min(sorted.count - 1, Int(Double(sorted.count) * q))] }
        let text = String(format: "frames %d, late %d (worst %.0f ms), busy ms p50 %.1f p95 %.1f p99 %.1f max %.0f, over 8 ms: %d\n", frames, late.count, late.max() ?? 0, p(0.5), p(0.95), p(0.99), sorted.last ?? 0, sorted.filter { $0 > 8 }.count)
        try? text.write(to: .documentsDirectory.appending(path: "frames.txt"), atomically: true, encoding: .utf8)
    }
}
#endif
