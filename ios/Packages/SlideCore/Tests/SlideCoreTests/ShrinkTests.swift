import AVFoundation
import CoreGraphics
import Foundation
import ImageIO
import Testing
import UniformTypeIdentifiers
@testable import SlideCore

private struct Folder: ~Copyable {
    let url = URL.temporaryDirectory.appending(path: "shrink-" + UUID().uuidString, directoryHint: .isDirectory)
    init() throws { try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true) }
    func callAsFunction(_ name: String) -> URL { url.appending(path: name) }
    deinit { try? FileManager.default.removeItem(at: url) }
}

private func exists(_ url: URL) -> Bool { FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) }

/// Soft shapes with camera-like grain.
private func picture(_ w: Int, _ h: Int, grain: Int = 14, alpha: UInt8 = 255, hasAlpha: Bool = false, change: ((Int, Int, inout (Int, Int, Int)) -> Void)? = nil) -> CGImage {
    var seed: UInt64 = 42
    var bytes = [UInt8](repeating: 255, count: w * h * 4)
    for y in 0..<h { for x in 0..<w {
        seed = seed &* 6364136223846793005 &+ 1442695040888963407
        let noise = Int(seed >> 33) % (2 * grain + 1) - grain
        var c = (110 + 90 * (x / 97 + y / 61) % 120 + noise, 60 + 130 * x / w + noise, 200 - 120 * y / h + noise)
        change?(x, y, &c)
        let i = (y * w + x) * 4
        bytes[i] = UInt8(clamping: c.0); bytes[i + 1] = UInt8(clamping: c.1); bytes[i + 2] = UInt8(clamping: c.2)
        bytes[i + 3] = x < 40 ? alpha : 255
    } }
    return bytes.withUnsafeMutableBytes {
        CGContext(data: $0.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: (hasAlpha ? CGImageAlphaInfo.premultipliedLast : .noneSkipLast).rawValue)!.makeImage()!
    }
}

private func write(_ image: CGImage, _ url: URL, _ type: UTType, _ properties: [CFString: Any] = [:]) {
    let d = CGImageDestinationCreateWithURL(url as CFURL, type.identifier as CFString, 1, nil)!
    CGImageDestinationAddImage(d, image, properties as CFDictionary)
    CGImageDestinationFinalize(d)
}

struct ShrinkRuleTests {
    @Test func planLowersBitrateAndCapsTheShortSide() throws {
        let clip = VideoFacts(bytes: 400_000_000, width: 3840, height: 2160, seconds: 60, frameRate: 30)
        let same = try #require(VideoPlan(clip, .balanced)), hd = try #require(VideoPlan(clip, .smaller)), small = try #require(VideoPlan(clip, .smallest))
        #expect(same.width == 3840 && same.height == 2160)
        #expect(hd.width == 1920 && hd.height == 1080)
        #expect(small.width == 1280 && small.height == 720)
        #expect(same.estimate > hd.estimate && hd.estimate > small.estimate)
        let upright = try #require(VideoPlan(VideoFacts(bytes: 400_000_000, width: 1080, height: 1920, seconds: 60), .smallest))
        #expect(upright.width == 720 && upright.height == 1280)
    }

    @Test func efficientOrTinyFilesAreLeftAlone() {
        #expect(VideoPlan(VideoFacts(bytes: 3_000_000, width: 1920, height: 1080, seconds: 60), .balanced) == nil)
        #expect(VideoPlan(VideoFacts(bytes: 0, width: 1920, height: 1080, seconds: 60), .balanced) == nil)
        #expect(ShrinkEstimate.photo(bytes: 900_000, width: 4000, height: 3000, fileName: "a.jpg", preset: .identical) == nil)
        #expect(ShrinkEstimate.photo(bytes: 6_000_000, width: 4000, height: 3000, fileName: "a.HEIC", preset: .identical) == nil)
        #expect(ShrinkEstimate.photo(bytes: 1_200_000, width: 4000, height: 3000, fileName: "a.jpg", preset: .identical) == nil)
        #expect(ShrinkEstimate.photo(bytes: 6_000_000, width: 4000, height: 3000, fileName: "a.JPG", preset: .identical) != nil)
    }

    @Test func resultMustSaveATenth() {
        #expect(ShrinkPolicy.isSmallEnough(1000, 900) && !ShrinkPolicy.isSmallEnough(1000, 901) && !ShrinkPolicy.isSmallEnough(1000, 0))
    }
}

struct SimilarityTests {
    let base = picture(512, 384)

    @Test func samePictureMatches() throws {
        let r = try #require(Similarity.compare(base, base))
        #expect(r.matches && r.meanLuma > 0.9999 && r.lumaShift == 0)
    }

    @Test func aColourCastFails() throws {
        let r = try #require(Similarity.compare(base, picture(512, 384) { _, _, c in c.2 += 8 }))
        #expect(r.failures.contains("chromaShift"))
    }

    @Test func damageInOneCornerFails() throws {
        let r = try #require(Similarity.compare(base, picture(512, 384) { x, y, c in if x > 400, y > 270 { c = (128, 128, 128) } }))
        #expect(r.failures.contains("worstLuma"))
    }

    @Test func rowsAreComparedInPlace() throws {
        // One wrong row band near the top: found there, whatever the drawing direction.
        let r = try #require(Similarity.compare(base, picture(512, 384) { _, y, c in if y < 100 { c.0 += 60 } }))
        #expect(!r.matches && r.worstLumaShift > r.lumaShift)
    }

    @Test func differentSizesCannotBeCompared() { #expect(Similarity.compare(base, picture(384, 512)) == nil) }
}

struct PhotoShrinkerTests {
    static var details: [CFString: Any] { [
        kCGImagePropertyOrientation: 6,
        kCGImagePropertyExifDictionary: [kCGImagePropertyExifDateTimeOriginal: "2024:05:06 07:08:09", kCGImagePropertyExifUserComment: "Screenshot"],
        kCGImagePropertyGPSDictionary: [kCGImagePropertyGPSLatitude: 12.97, kCGImagePropertyGPSLatitudeRef: "N", kCGImagePropertyGPSLongitude: 77.59, kCGImagePropertyGPSLongitudeRef: "E"],
    ] }

    @Test func jpegBecomesASmallerHEICWithItsDetails() throws {
        let f = try Folder()
        write(picture(1600, 1200, grain: 5), f("a.jpg"), .jpeg, Self.details.merging([kCGImageDestinationLossyCompressionQuality: 1.0]) { a, _ in a })
        let before = try #require(try f("a.jpg").resourceValues(forKeys: [.fileSizeKey]).fileSize)
        let bytes = try PhotoShrinker.shrink(f("a.jpg"), to: f("b.heic"), preset: .smaller)
        #expect(bytes < Int64(before) * 9 / 10)
        let p = try #require(CGImageSourceCopyPropertiesAtIndex(CGImageSourceCreateWithURL(f("b.heic") as CFURL, nil)!, 0, nil) as? [CFString: Any])
        #expect(p[kCGImagePropertyOrientation] as? Int == 6)
        #expect((p[kCGImagePropertyExifDictionary] as? [CFString: Any])?[kCGImagePropertyExifUserComment] as? String == "Screenshot")
    }

    @Test func identicalKeepsOnlyWhatMatches() throws {
        let f = try Folder()
        write(picture(1600, 1200, grain: 3), f("a.png"), .png)
        _ = try PhotoShrinker.shrink(f("a.png"), to: f("b.heic"), preset: .identical)
        let a = CGImageSourceCreateImageAtIndex(CGImageSourceCreateWithURL(f("a.png") as CFURL, nil)!, 0, nil)!, b = CGImageSourceCreateImageAtIndex(CGImageSourceCreateWithURL(f("b.heic") as CFURL, nil)!, 0, nil)!
        #expect(try #require(Similarity.compare(a, b)).matches)
    }

    @Test func screenshotAlphaIsFineButTransparencyIsNot() throws {
        let f = try Folder()
        write(picture(1400, 1000, hasAlpha: true), f("solid.png"), .png)
        #expect(try PhotoShrinker.shrink(f("solid.png"), to: f("s.heic"), preset: .smaller) > 0)
        write(picture(1400, 1000, alpha: 120, hasAlpha: true), f("clear.png"), .png)
        #expect(throws: SkipReason.transparent) { try PhotoShrinker.shrink(f("clear.png"), to: f("c.heic"), preset: .smaller) }
        #expect(!exists(f("c.heic")))
    }

    @Test func refusesOtherKinds() throws {
        let f = try Folder()
        write(picture(200, 200), f("small.jpg"), .jpeg)
        #expect(throws: SkipReason.alreadySmall) { try PhotoShrinker.shrink(f("small.jpg"), to: f("o.heic"), preset: .smaller) }
        write(picture(200, 200), f("a.heic"), .heic)
        #expect(throws: SkipReason.format) { try PhotoShrinker.shrink(f("a.heic"), to: f("o.heic"), preset: .smaller) }
        try Data("no picture".utf8).write(to: f("x.jpg"))
        #expect(throws: SkipReason.unreadable) { try PhotoShrinker.shrink(f("x.jpg"), to: f("o.heic"), preset: .smaller) }
    }
}

@Suite(.serialized) struct VideoShrinkerTests {
    /// A wasteful clip with moving grain, a tone, a place and a quarter turn.
    private func clip(_ url: URL, seconds: Int = 4, hdr: Bool = false, fps: Int32 = 30) async throws {
        let w = 640, h = 480
        let writer = try AVAssetWriter(outputURL: url, fileType: .mov)
        let place = AVMutableMetadataItem()
        place.identifier = .quickTimeMetadataLocationISO6709
        place.dataType = kCMMetadataDataType_QuickTimeMetadataLocation_ISO6709 as String
        place.value = "+12.9700+077.5900/" as NSString
        writer.metadata = [place]
        let color = hdr
            ? [AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_2020, AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_2100_HLG, AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_2020]
            : [AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_709_2, AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_709_2, AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_709_2]
        var compression: [String: Any] = [AVVideoAverageBitRateKey: 24_000_000]
        if hdr { compression[AVVideoProfileLevelKey] = "HEVC_Main10_AutoLevel" }
        let video = AVAssetWriterInput(mediaType: .video, outputSettings: [AVVideoCodecKey: hdr ? AVVideoCodecType.hevc : .h264, AVVideoWidthKey: w, AVVideoHeightKey: h, AVVideoColorPropertiesKey: color, AVVideoCompressionPropertiesKey: compression])
        video.transform = CGAffineTransform(rotationAngle: .pi / 2)
        let format = hdr ? kCVPixelFormatType_420YpCbCr10BiPlanarVideoRange : kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: video, sourcePixelBufferAttributes: [kCVPixelBufferPixelFormatTypeKey as String: format, kCVPixelBufferWidthKey as String: w, kCVPixelBufferHeightKey as String: h])
        let audio = AVAssetWriterInput(mediaType: .audio, outputSettings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 44100, AVNumberOfChannelsKey: 1, AVEncoderBitRateKey: 64000])
        video.expectsMediaDataInRealTime = true
        audio.expectsMediaDataInRealTime = true
        writer.add(video)
        writer.add(audio)
        writer.startWriting()
        writer.startSession(atSourceTime: .zero)
        let pcm = AVAudioFormat(standardFormatWithSampleRate: 44100, channels: 1)!
        var description: CMAudioFormatDescription?
        CMAudioFormatDescriptionCreate(allocator: nil, asbd: pcm.streamDescription, layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &description)
        var seed: UInt32 = 7
        for n in 0..<(seconds * Int(fps)) {
            // Sound goes along with the pictures: the writer holds one back until the other catches up.
            if n % (Int(fps) / 10) == 0 {
                let part = n / (Int(fps) / 10)
                while !audio.isReadyForMoreMediaData { try await Task.sleep(for: .milliseconds(2)) }
                let samples = (0..<4410).map { Float(sin(Double(part * 4410 + $0) * 0.06)) * 0.2 }
                var block: CMBlockBuffer?
                CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: 17640, blockAllocator: nil, customBlockSource: nil, offsetToData: 0, dataLength: 17640, flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &block)
                _ = samples.withUnsafeBytes { CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: block!, offsetIntoDestination: 0, dataLength: 17640) }
                var sample: CMSampleBuffer?
                CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: nil, dataBuffer: block!, formatDescription: description!, sampleCount: 4410, presentationTimeStamp: CMTime(value: CMTimeValue(part * 4410), timescale: 44100), packetDescriptions: nil, sampleBufferOut: &sample)
                audio.append(sample!)
            }
            while !video.isReadyForMoreMediaData { try await Task.sleep(for: .milliseconds(2)) }
            var buffer: CVPixelBuffer?
            CVPixelBufferPoolCreatePixelBuffer(nil, adaptor.pixelBufferPool!, &buffer)
            CVPixelBufferLockBaseAddress(buffer!, [])
            for plane in 0..<2 {
                let base = CVPixelBufferGetBaseAddressOfPlane(buffer!, plane)!, row = CVPixelBufferGetBytesPerRowOfPlane(buffer!, plane)
                for y in 0..<CVPixelBufferGetHeightOfPlane(buffer!, plane) {
                    for x in 0..<w {
                        seed = seed &* 1664525 &+ 1013904223
                        let v = plane == 1 ? 128 : 60 + (x / 80 + y / 60) % 3 * 50 + (x * 40 / w) + n / 4 + Int(seed >> 28)
                        if hdr { (base + y * row).assumingMemoryBound(to: UInt16.self)[x] = UInt16(v * 4) << 6 } else { (base + y * row).assumingMemoryBound(to: UInt8.self)[x] = UInt8(v) }
                    }
                }
            }
            CVPixelBufferUnlockBaseAddress(buffer!, [])
            adaptor.append(buffer!, withPresentationTime: CMTime(value: CMTimeValue(n), timescale: fps))
        }
        video.markAsFinished()
        audio.markAsFinished()
        await writer.finishWriting()
        #expect(writer.status == .completed, "\(String(describing: writer.error))")
    }

    @Test func becomesSmallerAndKeepsShapeSoundAndPlace() async throws {
        let f = try Folder()
        try await clip(f("a.mov"))
        let bytes = try await VideoShrinker.shrink(f("a.mov"), to: f("b.mov"), preset: .balanced) { _ in }
        let a = try await VideoShrinker.facts(f("a.mov")), b = try await VideoShrinker.facts(f("b.mov"))
        #expect(bytes == b.video.bytes && bytes < a.video.bytes * 9 / 10)
        #expect(b.displaySize == CGSize(width: 480, height: 640) && b.audio.count == 1)
    }

    @Test func hdrStaysHDR() async throws {
        let f = try Folder()
        try await clip(f("a.mov"), hdr: true)
        #expect(try await VideoShrinker.facts(f("a.mov")).isHDR)
        _ = try await VideoShrinker.shrink(f("a.mov"), to: f("b.mov"), preset: .balanced) { _ in }
        #expect(try await VideoShrinker.facts(f("b.mov")).isHDR)
    }

    @Test func trimKeepsTheChosenPart() async throws {
        let f = try Folder()
        try await clip(f("a.mov"))
        _ = try await VideoShrinker.trim(f("a.mov"), to: f("b.mov"), from: 1.2, until: 3.2) { _ in }
        #expect(abs(try await VideoShrinker.facts(f("b.mov")).duration.seconds - 2) < 0.2)
        await #expect(throws: SkipReason.badRange) { try await VideoShrinker.trim(f("a.mov"), to: f("c.mov"), from: 3, until: 3.5) { _ in } }
        #expect(!exists(f("c.mov")))
    }

    @Test func slowMotionAndBrokenFilesAreLeftAlone() async throws {
        let f = try Folder()
        try await clip(f("slow.mov"), seconds: 1, fps: 120)
        await #expect(throws: SkipReason.slowMotion) { try await VideoShrinker.shrink(f("slow.mov"), to: f("o.mov"), preset: .balanced) { _ in } }
        try Data(repeating: 1, count: 5000).write(to: f("x.mov"))
        await #expect(throws: SkipReason.unreadable) { try await VideoShrinker.shrink(f("x.mov"), to: f("o.mov"), preset: .balanced) { _ in } }
        #expect(!exists(f("o.mov")))
    }

    @Test func stoppingAtAnyMomentCleansUp() async throws {
        let f = try Folder()
        try await clip(f("a.mov"))
        let input = f("a.mov"), output = f("b.mov")
        for step in 0..<20 {
            let task = Task { try await VideoShrinker.shrink(input, to: output, preset: .smaller) { _ in } }
            try await Task.sleep(for: .milliseconds(step * 12))
            task.cancel()
            if (try? await task.value) == nil { #expect(!exists(output)) }
        }
    }

    @Test func stoppingLeavesNothingBehind() async throws {
        let f = try Folder()
        try await clip(f("a.mov"))
        let input = f("a.mov"), output = f("b.mov")
        let task = Task { try await VideoShrinker.shrink(input, to: output, preset: .balanced) { _ in withUnsafeCurrentTask { $0?.cancel() } } }
        await #expect(throws: CancellationError.self) { try await task.value }
        #expect(!exists(output) && exists(input))
    }
}

struct PatienceTests {
    @Test func givesUpOnWorkThatNeverAnswers() async {
        await #expect(throws: FailReason.encoder) {
            try await withPatience(3, tick: .milliseconds(20), orThrow: FailReason.encoder) { beat in
                beat()
                // Never resumed, like an encoder that has stalled. It cannot even be cancelled.
                return await withUnsafeContinuation { (_: UnsafeContinuation<Int, Never>) in }
            }
        }
    }

    @Test func waitsWhileThereIsProgress() async throws {
        let value = try await withPatience(10, tick: .milliseconds(20), orThrow: FailReason.encoder) { beat in
            for _ in 0..<40 { try await Task.sleep(for: .milliseconds(20)); beat() }
            return 7
        }
        #expect(value == 7)
    }

    @Test func passesErrorsAndCancellingOn() async {
        await #expect(throws: SkipReason.notWorthIt) { try await withPatience(50, orThrow: FailReason.encoder) { _ -> Int in throw SkipReason.notWorthIt } }
        let task = Task { try await withPatience(50, orThrow: FailReason.encoder) { _ in try await Task.sleep(for: .seconds(30)); return 1 } }
        task.cancel()
        await #expect(throws: CancellationError.self) { try await task.value }
    }
}

struct ShrinkStoreTests {
    let base: StoreTests
    let store: ShrinkStore
    let settings = ShrinkSettings()

    init() throws {
        base = try StoreTests()
        store = ShrinkStore(base.database)
    }

    private func fill(_ n: Int, _ change: @escaping (Int, inout AssetRecord) -> Void = { _, _ in }) async throws {
        try await base.fill(n) { i, r in
            r.width = 4000
            r.height = 3000
            change(i, &r)
        }
        try await base.library.setDetails((0..<n).map { .init(assetID: "a\($0)", sizeBytes: 6_000_000, fileName: "IMG_\($0).JPG") })
    }

    @Test func originalIsListedOnlyWithItsCopy() async throws {
        try await fill(3)
        #expect(try await store.add([1, 2, 3], kind: .photo, settings: settings) == 3)
        #expect(try await store.add([1], kind: .photo, settings: settings) == 0)
        for outcome in [ShrinkOutcome.skipped(.notIdentical), .failed(.verification)] {
            try await store.finish(try #require(try await store.startNext()), outcome)
            #expect(try await base.stagedIDs().isEmpty)
        }
        let job = try #require(try await store.startNext())
        #expect(try await base.stagedIDs().isEmpty)
        try await base.library.upsert([AssetRecord(assetID: "copy", type: .image, createdMillis: 0, addedMillis: 0, modifiedMillis: 1, width: 1, height: 1)])
        try await store.finish(job, .done(copyAssetID: "copy", copyBytes: 2_000_000))
        #expect(try await base.stagedIDs() == ["a2"])
        #expect(try await store.copies(ofOriginals: [1, 2, 3]) == [3: ["copy"]])
        #expect(try await base.queue() == ["a1", "a0"])
        let q = try await store.currentQueue()
        #expect(q.waitingBytes == 4_000_000 && q.savedBytes == 0 && q.recent.map(\.state) == [.done, .failed, .skipped] && !q.isBusy)
        try await base.library.remove(assetIDs: ["a2"])
        #expect(try await store.currentQueue().savedBytes == 4_000_000)
    }

    @Test func protectedOriginalsStay() async throws {
        try await fill(1)
        try await store.add([1], kind: .photo, settings: settings)
        let job = try #require(try await store.startNext())
        try await base.fill(1) { _, r in r.isFavorite = true }
        try await base.library.setProtectFavorites(true)
        try await store.finish(job, .done(copyAssetID: "copy", copyBytes: 1))
        #expect(try await base.stagedIDs().isEmpty)
    }

    @Test func keepingBothListsNothing() async throws {
        try await fill(1)
        var both = settings
        both.listsOriginals = false
        try await store.add([1], kind: .photo, settings: both)
        try await store.finish(try #require(try await store.startNext()), .done(copyAssetID: "copy", copyBytes: 1))
        #expect(try await base.stagedIDs().isEmpty)
    }

    @Test func stoppedWaitsAndCrashedIsTriedOnceMore() async throws {
        try await fill(1)
        try await store.add([1], kind: .photo, settings: settings)
        for _ in 0..<5 { try await store.interrupt(try #require(try await store.startNext())) }
        for _ in 0..<2 {
            #expect(try await store.startNext() != nil)
            try await store.recover()
        }
        #expect(try await store.startNext() == nil)
        #expect(try await store.currentQueue().recent.first?.failReason == .interrupted)
    }

    @Test func aStoppedJobCannotFinishLater() async throws {
        try await fill(1)
        try await store.add([1], kind: .photo, settings: settings)
        let job = try #require(try await store.startNext())
        try await store.cancelWaiting()
        try await store.finish(job, .done(copyAssetID: "copy", copyBytes: 1))
        #expect(try await base.stagedIDs().isEmpty)
    }

    @Test func swipedItemsBecomeJobsOfTheRightKind() async throws {
        try await fill(3) { i, r in
            if i == 1 { r.isLivePhoto = true }
            if i == 2 { r = AssetRecord(assetID: "a2", type: .video, createdMillis: 2000, addedMillis: 0, modifiedMillis: 1, width: 10, height: 10, durationMillis: 1000) }
        }
        for id in 1...3 { _ = try await base.swipes.record(.shrink, item: Int64(id), deck: .all) }
        #expect(try await store.takeSwiped(settings) == 3)
        #expect(try await store.takeSwiped(settings) == 0)
        var kinds: [ShrinkKind] = []
        while let job = try await store.startNext() { kinds.append(job.kind) ; try await store.finish(job, .skipped(.format)) }
        #expect(kinds == [.photo, .still, .video])
    }

    @Test func candidatesLeaveOutCopiesAndTriedOnes() async throws {
        try await fill(5) { i, r in if i == 4 { r.isLivePhoto = true } }
        #expect(try await store.candidates(.photo, settings: settings).count == 4)
        #expect(try await store.candidates(.still, settings: settings).map(\.id) == [5])
        try await store.add([1, 2], kind: .photo, settings: settings)
        try await store.finish(try #require(try await store.startNext()), .done(copyAssetID: "a2", copyBytes: 1))
        try await store.finish(try #require(try await store.startNext()), .skipped(.onlyInCloud))
        #expect(Set(try await store.candidates(.photo, settings: settings).map(\.id)) == [2, 4])
        #expect(try await store.candidates(.photo, settings: settings, before: Date(timeIntervalSince1970: 2)).map(\.id) == [2])
    }

    @Test func nightlyRunIsCapped() {
        func c(_ id: Int64, _ size: Int64) -> ShrinkCandidate {
            ShrinkCandidate(item: SmartItem(id: id, assetID: "", isVideo: true, sizeBytes: size, createdMillis: 0, durationMillis: 1, pixels: 1, isKept: false, isProtected: false, isFiled: false, addedMillis: 0), estimate: size / 2)
        }
        #expect(AutoShrink.pick((1...80).map { c($0, 10_000_000) }, free: 100_000_000_000).count == 50)
        #expect(AutoShrink.pick((1...5).map { c($0, 1_400_000_000) }, free: 100_000_000_000).count == 2)
        #expect(AutoShrink.pick([c(1, 1_400_000_000)], free: 1_000_000_000).isEmpty)
    }
}
