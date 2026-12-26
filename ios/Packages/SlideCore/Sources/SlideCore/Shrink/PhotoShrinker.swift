import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// Makes a smaller HEIC of a JPEG or PNG. Everything that would not survive (HDR gain map, depth, transparency, more
/// than 8 bits, animation) means the photo is left alone.
public enum PhotoShrinker {
    static let maxPixels = 60_000_000

    /// Writes `output` and returns its size. Throws a `SkipReason` or `FailReason`; the output is then removed.
    public static func shrink(_ input: URL, to output: URL, preset: PhotoPreset) throws -> Int64 {
        do { return try run(input, output, preset) } catch {
            try? FileManager.default.removeItem(at: output)
            throw error
        }
    }

    private static func run(_ input: URL, _ output: URL, _ preset: PhotoPreset) throws -> Int64 {
        guard let source = CGImageSourceCreateWithURL(input as CFURL, nil), let type = CGImageSourceGetType(source) as String? else { throw SkipReason.unreadable }
        guard type == UTType.jpeg.identifier || type == UTType.png.identifier else { throw SkipReason.format }
        guard CGImageSourceGetCount(source) == 1 else { throw SkipReason.animated }
        let extras = [
            kCGImageAuxiliaryDataTypeHDRGainMap, kCGImageAuxiliaryDataTypeISOGainMap, kCGImageAuxiliaryDataTypeDepth,
            kCGImageAuxiliaryDataTypeDisparity, kCGImageAuxiliaryDataTypePortraitEffectsMatte,
        ]
        if extras.contains(where: { CGImageSourceCopyAuxiliaryDataInfoAtIndex(source, 0, $0) != nil }) { throw SkipReason.hdrPhoto }
        guard let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let width = properties[kCGImagePropertyPixelWidth] as? Int, let height = properties[kCGImagePropertyPixelHeight] as? Int else { throw SkipReason.unreadable }
        if let depth = properties[kCGImagePropertyDepth] as? Int, depth > 8 { throw SkipReason.deepColor }
        guard width * height <= maxPixels else { throw SkipReason.tooLarge }
        let originalBytes = size(input)
        guard originalBytes >= ShrinkPolicy.minPhotoBytes else { throw SkipReason.alreadySmall }
        guard let decoded = CGImageSourceCreateImageAtIndex(source, 0, [kCGImageSourceShouldCacheImmediately: true] as CFDictionary) else { throw SkipReason.unreadable }
        let image = try opaque(decoded)

        for quality in preset.qualities {
            try Task.checkCancellation()
            var options = properties
            options[kCGImageDestinationLossyCompressionQuality] = quality
            if let side = preset.maxLongSide, max(width, height) > side { options[kCGImageDestinationImageMaxPixelSize] = side }
            guard let destination = CGImageDestinationCreateWithURL(output as CFURL, UTType.heic.identifier as CFString, 1, nil) else { throw FailReason.encoder }
            CGImageDestinationAddImage(destination, image, options as CFDictionary)
            guard CGImageDestinationFinalize(destination) else { throw FailReason.encoder }

            let bytes = size(output)
            // A higher quality would only be larger.
            guard ShrinkPolicy.isSmallEnough(originalBytes, bytes) else { throw SkipReason.notWorthIt }
            let copy = try verified(output, properties, width, height, preset)
            guard preset == .identical else { return bytes }
            try Task.checkCancellation()
            guard let report = Similarity.compare(image, copy) else { throw FailReason.verification }
            if report.matches { return bytes }
        }
        throw SkipReason.notIdentical
    }

    private static func size(_ url: URL) -> Int64 {
        ((try? FileManager.default.attributesOfItem(atPath: url.path(percentEncoded: false)))?[.size] as? NSNumber)?.int64Value ?? 0
    }

    /// Screenshots carry an alpha channel that is solid. Drops it; refuses real transparency.
    private static func opaque(_ image: CGImage) throws -> CGImage {
        switch image.alphaInfo {
        case .none, .noneSkipLast, .noneSkipFirst: return image
        default: break
        }
        let w = image.width, h = image.height
        guard let space = image.colorSpace, space.model == .rgb,
              let context = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { throw SkipReason.format }
        context.setBlendMode(.copy)
        context.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        guard let pixels = context.data?.assumingMemoryBound(to: UInt8.self) else { throw SkipReason.unreadable }
        for i in 0..<(w * h) where pixels[i * 4 + 3] != 255 { throw SkipReason.transparent }
        guard let solid = CGContext(data: context.data, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)?.makeImage() else { throw SkipReason.unreadable }
        return solid
    }

    /// Reads the new file back: it must decode, have the right size, and still say when, where and which way up.
    private static func verified(_ url: URL, _ original: [CFString: Any], _ width: Int, _ height: Int, _ preset: PhotoPreset) throws -> CGImage {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let image = CGImageSourceCreateImageAtIndex(source, 0, [kCGImageSourceShouldCacheImmediately: true] as CFDictionary),
              let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any] else { throw FailReason.verification }
        let scale = preset.maxLongSide.map { min(1, Double($0) / Double(max(width, height))) } ?? 1
        guard abs(Double(image.width) - Double(width) * scale) <= 2, abs(Double(image.height) - Double(height) * scale) <= 2 else { throw FailReason.verification }
        func text(_ p: [CFString: Any], _ group: CFString, _ key: CFString) -> String? { (p[group] as? [CFString: Any])?[key].map { "\($0)" } }
        func number(_ p: [CFString: Any], _ key: CFString) -> Double? { ((p[kCGImagePropertyGPSDictionary] as? [CFString: Any])?[key] as? NSNumber)?.doubleValue }
        guard (original[kCGImagePropertyOrientation] as? Int ?? 1) == (properties[kCGImagePropertyOrientation] as? Int ?? 1),
              text(original, kCGImagePropertyExifDictionary, kCGImagePropertyExifDateTimeOriginal) == text(properties, kCGImagePropertyExifDictionary, kCGImagePropertyExifDateTimeOriginal) else { throw FailReason.verification }
        for key in [kCGImagePropertyGPSLatitude, kCGImagePropertyGPSLongitude] {
            guard let place = number(original, key) else { continue }
            guard let kept = number(properties, key), abs(kept - place) < 0.0001 else { throw FailReason.verification }
        }
        return image
    }
}
