import CoreImage.CIFilterBuiltins
import Photos
import SlideCore
import SwiftUI

nonisolated enum ImageLoader {
    struct Result: Sendable {
        let image: UIImage
        /// The sharp version is not on this device; this is the best local one.
        let isOnlyInCloud: Bool
    }

    static let manager = PHCachingImageManager()
    /// Looking an asset up reads the photo database, which must never happen on the main thread.
    private static let queue = DispatchQueue(label: "images", qos: .userInitiated, attributes: .concurrent)

    private final class Request: @unchecked Sendable {
        private let lock = NSLock()
        private var id: PHImageRequestID?
        private var cancelled = false

        var isCancelled: Bool { lock.withLock { cancelled } }

        func started(_ new: PHImageRequestID) {
            let stop = lock.withLock { id = new; return cancelled }
            if stop { manager.cancelImageRequest(new) }
        }

        func cancel() {
            let running = lock.withLock { cancelled = true; return id }
            if let running { manager.cancelImageRequest(running) }
        }
    }

    /// A quick preview first, then the sharp version, both ready to draw. Only what is on the device unless `allowDownload`.
    static func images(assetID: String, pixels: CGSize, fill: Bool, allowDownload: Bool) -> AsyncStream<Result> {
        AsyncStream(bufferingPolicy: .bufferingNewest(1)) { continuation in
            let request = Request()
            continuation.onTermination = { _ in request.cancel() }
            queue.async {
                guard !request.isCancelled, let asset = PhotoLibrary.asset(assetID) else {
                    continuation.finish()
                    return
                }
                let options = PHImageRequestOptions()
                options.deliveryMode = .opportunistic
                options.resizeMode = .fast
                options.isNetworkAccessAllowed = allowDownload
                request.started(manager.requestImage(for: asset, targetSize: pixels, contentMode: fill ? .aspectFill : .aspectFit, options: options) { image, info in
                    let degraded = info?[PHImageResultIsDegradedKey] as? Bool ?? false
                    let inCloud = info?[PHImageResultIsInCloudKey] as? Bool ?? false
                    // Unpacked here, so the main thread does not have to on first draw.
                    queue.async {
                        if let image, !request.isCancelled {
                            continuation.yield(Result(image: image.preparingForDisplay() ?? image, isOnlyInCloud: !degraded && inCloud))
                        }
                        if !degraded { continuation.finish() }
                    }
                })
            }
        }
    }

    /// About `pixels` on the long side, for the analysis and for widgets. Falls back to the preview when the photo is only in iCloud.
    static func small(_ assetID: String, pixels: CGFloat = 512) async -> CGImage? {
        for mode in [PHImageRequestOptionsDeliveryMode.highQualityFormat, .fastFormat] {
            let image: UIImage? = await withCheckedContinuation { continuation in
                queue.async {
                    guard let asset = PhotoLibrary.asset(assetID) else { return continuation.resume(returning: nil) }
                    let options = PHImageRequestOptions()
                    // Exactly one answer in both modes.
                    options.deliveryMode = mode
                    options.resizeMode = .fast
                    options.isNetworkAccessAllowed = false
                    PHImageManager.default().requestImage(for: asset, targetSize: CGSize(width: pixels, height: pixels), contentMode: .aspectFit, options: options) { image, _ in
                        continuation.resume(returning: image)
                    }
                }
            }
            if let picture = image?.cgImage { return picture }
        }
        return nil
    }

    /// Prepares pictures that are about to scroll in. The size has to be the one that is asked for later.
    static func preload(_ assetIDs: [String], pixels: CGSize, start: Bool) {
        queue.async {
            var assets: [PHAsset] = []
            PHAsset.fetchAssets(withLocalIdentifiers: assetIDs, options: nil).enumerateObjects { asset, _, _ in assets.append(asset) }
            let options = PHImageRequestOptions()
            options.deliveryMode = .opportunistic
            options.resizeMode = .fast
            if start {
                manager.startCachingImages(for: assets, targetSize: pixels, contentMode: .aspectFill, options: options)
            } else {
                manager.stopCachingImages(for: assets, targetSize: pixels, contentMode: .aspectFill, options: options)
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
