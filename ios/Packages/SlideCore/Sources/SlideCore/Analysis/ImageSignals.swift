import CoreGraphics

/// A greyscale picture, 0...255 per pixel, row by row.
public struct GrayImage: Equatable, Sendable {
    public let width: Int
    public let height: Int
    public let pixels: [UInt8]

    public init(width: Int, height: Int, pixels: [UInt8]) {
        precondition(pixels.count == width * height)
        self.width = width
        self.height = height
        self.pixels = pixels
    }

    public init?(_ image: CGImage) {
        let width = image.width, height = image.height
        var pixels = [UInt8](repeating: 0, count: width * height)
        let drawn = pixels.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width,
                space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue
            ) else { return false }
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drawn else { return nil }
        self.init(width: width, height: height, pixels: pixels)
    }

    /// Every target pixel is the mean of the source pixels it covers.
    func resized(width w: Int, height h: Int) -> GrayImage {
        var out = [UInt8](repeating: 0, count: w * h)
        pixels.withUnsafeBufferPointer { source in
            for ty in 0..<h {
                let y0 = ty * height / h, y1 = max(y0 + 1, (ty + 1) * height / h)
                for tx in 0..<w {
                    let x0 = tx * width / w, x1 = max(x0 + 1, (tx + 1) * width / w)
                    var sum = 0
                    for y in y0..<y1 { for x in x0..<x1 { sum += Int(source[y * width + x]) } }
                    let n = (y1 - y0) * (x1 - x0)
                    out[ty * w + tx] = UInt8((sum + n / 2) / n)
                }
            }
        }
        return GrayImage(width: w, height: h, pixels: out)
    }

    /// Never made larger.
    func fitted(longEdge: Int) -> GrayImage {
        let current = max(width, height)
        return current <= longEdge ? self : resized(width: max(1, width * longEdge / current), height: max(1, height * longEdge / current))
    }
}

/// Measurements on a small copy of a picture, always at the same working size so they can be compared.
public struct ImageSignals: Equatable, Sendable {
    static let workingEdge = 256
    /// Below this mean step between neighbours on the hash grid a picture is too flat for a meaningful hash.
    private static let minContrast = 2.0
    /// Hashes with fewer set (or unset) bits come from pictures that just get lighter across the frame; those all look alike.
    private static let minMixedBits = 5

    /// Nil for flat pictures, whose hashes would make unrelated ones look alike.
    public let dHash: UInt64?
    /// Variance of the edges. Nil when the picture was too small to judge.
    public let sharpness: Double?
    /// Mean brightness, 0...255.
    public let luminance: Double

    public init(_ image: GrayImage) {
        let work = image.fitted(longEdge: Self.workingEdge)
        dHash = Self.dHash(image)
        sharpness = max(image.width, image.height) < Self.workingEdge ? nil : Self.edgeVariance(work)
        luminance = Double(work.pixels.reduce(0) { $0 + Int($1) }) / Double(max(1, work.pixels.count))
    }

    /// One bit per horizontal neighbour pair of a 9 x 8 copy: set where the left pixel is brighter.
    static func dHash(_ image: GrayImage) -> UInt64? {
        let small = image.resized(width: 9, height: 8)
        var hash: UInt64 = 0, contrast = 0
        for y in 0..<8 {
            for x in 0..<8 {
                let left = Int(small.pixels[y * 9 + x]), right = Int(small.pixels[y * 9 + x + 1])
                contrast += abs(left - right)
                if left > right { hash |= 1 << UInt64(y * 8 + x) }
            }
        }
        let ones = hash.nonzeroBitCount
        return Double(contrast) / 64 < minContrast || ones < minMixedBits || ones > 64 - minMixedBits ? nil : hash
    }

    static func distance(_ a: UInt64, _ b: UInt64) -> Int { (a ^ b).nonzeroBitCount }

    static func edgeVariance(_ image: GrayImage) -> Double {
        let w = image.width, h = image.height
        guard w >= 3, h >= 3 else { return 0 }
        var sum = 0, squares = 0
        image.pixels.withUnsafeBufferPointer { p in
            for y in 1..<(h - 1) {
                for x in 1..<(w - 1) {
                    let i = y * w + x
                    let edge = Int(p[i - 1]) + Int(p[i + 1]) + Int(p[i - w]) + Int(p[i + w]) - 4 * Int(p[i])
                    sum += edge
                    squares += edge * edge
                }
            }
        }
        let n = Double((w - 2) * (h - 2)), mean = Double(sum) / n
        return max(0, Double(squares) / n - mean * mean)
    }
}
