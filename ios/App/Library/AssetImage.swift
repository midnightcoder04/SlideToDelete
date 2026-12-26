import CoreImage.CIFilterBuiltins
import Photos
import SlideCore
import SwiftUI

nonisolated enum ImageLoader {
    struct Result: Sendable {
        let image: UIImage
        let isFinal: Bool
    }

    static let manager = PHCachingImageManager()

    /// A quick preview first, then the sharp version. Only what is on the device unless `allowDownload`.
    static func images(assetID: String, pixels: CGSize, fill: Bool, allowDownload: Bool) -> AsyncStream<Result> {
        AsyncStream(bufferingPolicy: .bufferingNewest(1)) { continuation in
            guard let asset = PhotoLibrary.asset(assetID) else {
                continuation.finish()
                return
            }
            let options = PHImageRequestOptions()
            options.deliveryMode = .opportunistic
            options.resizeMode = .fast
            options.isNetworkAccessAllowed = allowDownload
            let request = manager.requestImage(for: asset, targetSize: pixels, contentMode: fill ? .aspectFill : .aspectFit, options: options) { image, info in
                let degraded = info?[PHImageResultIsDegradedKey] as? Bool ?? false
                if let image { continuation.yield(Result(image: image, isFinal: !degraded)) }
                if !degraded { continuation.finish() }
            }
            continuation.onTermination = { _ in manager.cancelImageRequest(request) }
        }
    }

    /// True when the original is only in iCloud. Asks for the data without allowing a download.
    static func isOnlyInCloud(_ assetID: String) async -> Bool {
        guard let asset = PhotoLibrary.asset(assetID) else { return false }
        return await withCheckedContinuation { continuation in
            if asset.mediaType == .video {
                let options = PHVideoRequestOptions()
                options.isNetworkAccessAllowed = false
                options.deliveryMode = .highQualityFormat
                manager.requestAVAsset(forVideo: asset, options: options) { found, _, info in
                    continuation.resume(returning: found == nil && info?[PHImageResultIsInCloudKey] as? Bool == true)
                }
            } else {
                let options = PHImageRequestOptions()
                options.isNetworkAccessAllowed = false
                options.deliveryMode = .highQualityFormat
                manager.requestImageDataAndOrientation(for: asset, options: options) { data, _, _, info in
                    continuation.resume(returning: data == nil && info?[PHImageResultIsInCloudKey] as? Bool == true)
                }
            }
        }
    }

    private static let context = CIContext()

    /// A small, already blurred and darkened copy, so nothing has to be blurred while a card moves.
    static func backdrop(from image: UIImage) -> UIImage? {
        guard let source = CIImage(image: image) else { return nil }
        let scale = 48 / max(source.extent.width, source.extent.height)
        let small = source.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        let blur = CIFilter.gaussianBlur()
        blur.inputImage = small.clampedToExtent()
        blur.radius = 3
        let dim = CIFilter.colorMatrix()
        dim.inputImage = blur.outputImage
        dim.rVector = CIVector(x: 0.55, y: 0, z: 0, w: 0)
        dim.gVector = CIVector(x: 0, y: 0.55, z: 0, w: 0)
        dim.bVector = CIVector(x: 0, y: 0, z: 0.55, w: 0)
        guard let output = dim.outputImage, let result = context.createCGImage(output, from: small.extent) else { return nil }
        return UIImage(cgImage: result)
    }
}

/// A square thumbnail for grids and lists.
struct Thumbnail: View {
    let assetID: String
    @State private var image: UIImage?
    @Environment(\.displayScale) private var scale

    var body: some View {
        GeometryReader { geometry in
            ZStack {
                Rectangle().fill(.quaternary)
                if let image {
                    Image(uiImage: image).resizable().scaledToFill()
                }
            }
            .frame(width: geometry.size.width, height: geometry.size.height)
            .clipped()
            .task(id: assetID) {
                let pixels = CGSize(width: max(1, geometry.size.width * scale), height: max(1, geometry.size.height * scale))
                for await result in ImageLoader.images(assetID: assetID, pixels: pixels, fill: true, allowDownload: false) {
                    image = result.image
                }
            }
        }
        .accessibilityHidden(true)
    }
}
