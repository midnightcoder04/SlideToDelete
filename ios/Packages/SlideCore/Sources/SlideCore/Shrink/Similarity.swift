import CoreGraphics
import Foundation

/// The "looks identical" check: compares a new encode with the picture it was made from. The limits are the Android
/// app's, on 8-bit YCbCr:
/// - structure (SSIM) of brightness and colour at full resolution, on average and in the worst 128-pixel tile, so
///   damage in one small area is not averaged away;
/// - the same on a copy scaled down to about 1024 pixels, close to what a screen shows;
/// - average shifts, because structure hardly reacts to a colour cast.
public enum Similarity {
    static let tile = 128
    static let window = 8
    static let reducedSide = 1024

    public struct Report: Equatable, Sendable {
        var meanLuma = 0.0, worstLuma = 0.0, meanChroma = 0.0, worstChroma = 0.0
        var reducedLuma = 0.0, reducedChroma = 0.0
        var lumaShift = 0.0, chromaShift = 0.0, worstLumaShift = 0.0, worstChromaShift = 0.0

        public var matches: Bool { failures.isEmpty }

        var failures: [String] {
            [
                (meanLuma < 0.97, "meanLuma"), (worstLuma < 0.92, "worstLuma"), (meanChroma < 0.97, "meanChroma"), (worstChroma < 0.90, "worstChroma"),
                (reducedLuma < 0.985, "reducedLuma"), (reducedChroma < 0.98, "reducedChroma"),
                (lumaShift > 1.5, "lumaShift"), (chromaShift > 1.5, "chromaShift"), (worstLumaShift > 3, "worstLumaShift"), (worstChromaShift > 3, "worstChromaShift"),
            ].filter(\.0).map(\.1)
        }
    }

    /// Nil when the sizes differ or a picture cannot be drawn. Works in strips, so no second full copy is needed.
    public static func compare(_ a: CGImage, _ b: CGImage) -> Report? {
        guard a.width == b.width, a.height == b.height, a.width > 0, a.height > 0 else { return nil }
        let w = a.width, h = a.height
        guard let stripA = Strip(a), let stripB = Strip(b) else { return nil }
        var sums = Sums(width: w, height: h)
        for top in stride(from: 0, to: h, by: tile) {
            let rows = min(tile, h - top)
            stripA.draw(top: top)
            stripB.draw(top: top)
            sums.add(stripA.pixels, stripB.pixels, top: top, rows: rows)
        }
        return sums.report()
    }

    /// One band of a picture as RGBA rows. Display P3 holds everything a phone camera records.
    private final class Strip {
        let context: CGContext
        let image: CGImage
        let pixels: UnsafePointer<UInt8>

        init?(_ image: CGImage) {
            guard let space = CGColorSpace(name: CGColorSpace.displayP3),
                  let context = CGContext(data: nil, width: image.width, height: Similarity.tile, bitsPerComponent: 8, bytesPerRow: image.width * 4, space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue),
                  let data = context.data else { return nil }
            context.interpolationQuality = .none
            context.setBlendMode(.copy)
            self.context = context
            self.image = image
            pixels = UnsafePointer(data.assumingMemoryBound(to: UInt8.self))
        }

        /// Row `top` of the picture becomes the first row in memory.
        func draw(top: Int) {
            context.draw(image, in: CGRect(x: 0, y: Similarity.tile + top - image.height, width: image.width, height: image.height))
        }
    }

    /// Two pictures' Y, Cb and Cr planes.
    private struct Planes {
        var a: [[Float]], b: [[Float]]
        init(_ count: Int) {
            a = Array(repeating: Array(repeating: 0, count: count), count: 3)
            b = a
        }
    }

    private struct Sums {
        let width: Int, height: Int
        let factor: Int, reducedWidth: Int, reducedHeight: Int
        var band: Planes, reduced: Planes
        var luma = 0.0, chroma = 0.0, windows = 0.0
        var shift = [0.0, 0.0, 0.0]
        var worst = Report()

        init(width: Int, height: Int) {
            self.width = width
            self.height = height
            factor = max(1, (max(width, height) + Similarity.reducedSide - 1) / Similarity.reducedSide)
            reducedWidth = (width + factor - 1) / factor
            reducedHeight = (height + factor - 1) / factor
            band = Planes(width * Similarity.tile)
            reduced = Planes(reducedWidth * reducedHeight)
            worst.worstLuma = .infinity
            worst.worstChroma = .infinity
        }

        private static func convert(_ p: UnsafePointer<UInt8>) -> (Float, Float, Float) {
            let r = Float(p[0]), g = Float(p[1]), b = Float(p[2])
            return (0.299 * r + 0.587 * g + 0.114 * b, 128 - 0.168736 * r - 0.331264 * g + 0.5 * b, 128 + 0.5 * r - 0.418688 * g - 0.081312 * b)
        }

        mutating func add(_ a: UnsafePointer<UInt8>, _ b: UnsafePointer<UInt8>, top: Int, rows: Int) {
            for y in 0..<rows {
                let reducedRow = (top + y) / factor * reducedWidth
                for x in 0..<width {
                    let i = y * width + x, r = reducedRow + x / factor
                    let p = Self.convert(a + i * 4), q = Self.convert(b + i * 4)
                    band.a[0][i] = p.0; band.a[1][i] = p.1; band.a[2][i] = p.2
                    band.b[0][i] = q.0; band.b[1][i] = q.1; band.b[2][i] = q.2
                    reduced.a[0][r] += p.0; reduced.a[1][r] += p.1; reduced.a[2][r] += p.2
                    reduced.b[0][r] += q.0; reduced.b[1][r] += q.1; reduced.b[2][r] += q.2
                }
            }
            for left in stride(from: 0, to: width, by: Similarity.tile) { addTile(left, min(Similarity.tile, width - left), rows) }
        }

        private mutating func addTile(_ left: Int, _ w: Int, _ h: Int) {
            var tileLuma = 0.0, tileChroma = 0.0, count = 0.0
            for y in stride(from: 0, to: h, by: Similarity.window) {
                for x in stride(from: left, to: left + w, by: Similarity.window) {
                    let ww = min(Similarity.window, left + w - x), wh = min(Similarity.window, h - y)
                    tileLuma += Similarity.ssim(band.a[0], band.b[0], width, x, y, ww, wh)
                    tileChroma += min(Similarity.ssim(band.a[1], band.b[1], width, x, y, ww, wh), Similarity.ssim(band.a[2], band.b[2], width, x, y, ww, wh))
                    count += 1
                }
            }
            var moved = [0.0, 0.0, 0.0]
            for c in 0..<3 {
                for y in 0..<h { for i in (y * width + left)..<(y * width + left + w) { moved[c] += Double(band.b[c][i] - band.a[c][i]) } }
                shift[c] += moved[c]
            }
            luma += tileLuma
            chroma += tileChroma
            windows += count
            // Slivers at the edges say little on their own.
            let pixels = Double(w * h)
            guard w * h >= min(Similarity.tile * Similarity.tile / 4, width * height) else { return }
            worst.worstLuma = min(worst.worstLuma, tileLuma / count)
            worst.worstChroma = min(worst.worstChroma, tileChroma / count)
            worst.worstLumaShift = max(worst.worstLumaShift, abs(moved[0] / pixels))
            worst.worstChromaShift = max(worst.worstChromaShift, abs(moved[1] / pixels), abs(moved[2] / pixels))
        }

        mutating func report() -> Report {
            for y in 0..<reducedHeight {
                for x in 0..<reducedWidth {
                    let n = Float(min(factor, height - y * factor) * min(factor, width - x * factor)), i = y * reducedWidth + x
                    for c in 0..<3 { reduced.a[c][i] /= n; reduced.b[c][i] /= n }
                }
            }
            let mean = (0..<3).map { Similarity.meanSSIM(reduced.a[$0], reduced.b[$0], reducedWidth, reducedHeight) }
            var r = worst
            let pixels = Double(width) * Double(height)
            r.meanLuma = luma / windows
            r.meanChroma = chroma / windows
            if r.worstLuma.isInfinite { r.worstLuma = r.meanLuma }
            if r.worstChroma.isInfinite { r.worstChroma = r.meanChroma }
            r.reducedLuma = mean[0]
            r.reducedChroma = min(mean[1], mean[2])
            r.lumaShift = abs(shift[0] / pixels)
            r.chromaShift = max(abs(shift[1] / pixels), abs(shift[2] / pixels))
            return r
        }
    }

    /// Overlapping windows, half a window apart.
    private static func meanSSIM(_ a: [Float], _ b: [Float], _ w: Int, _ h: Int) -> Double {
        var sum = 0.0, n = 0.0
        func starts(_ length: Int) -> StrideTo<Int> { stride(from: 0, to: max(1, length - window / 2), by: window / 2) }
        for y in starts(h) { for x in starts(w) {
            sum += ssim(a, b, w, x, y, min(window, w - x), min(window, h - y))
            n += 1
        } }
        return sum / n
    }

    private static func ssim(_ a: [Float], _ b: [Float], _ stride: Int, _ x0: Int, _ y0: Int, _ w: Int, _ h: Int) -> Double {
        var sa: Float = 0, sb: Float = 0, saa: Float = 0, sbb: Float = 0, sab: Float = 0
        for y in y0..<(y0 + h) {
            for i in (y * stride + x0)..<(y * stride + x0 + w) {
                // Centred, so single precision is enough.
                let p = a[i] - 128, q = b[i] - 128
                sa += p; sb += q; saa += p * p; sbb += q * q; sab += p * q
            }
        }
        let n = Double(w * h), c1 = 6.5025, c2 = 58.5225
        let ma = Double(sa) / n, mb = Double(sb) / n
        let va = max(0, Double(saa) / n - ma * ma), vb = max(0, Double(sbb) / n - mb * mb), cov = Double(sab) / n - ma * mb
        let la = ma + 128, lb = mb + 128
        return (2 * la * lb + c1) * (2 * cov + c2) / ((la * la + lb * lb + c1) * (va + vb + c2))
    }
}
