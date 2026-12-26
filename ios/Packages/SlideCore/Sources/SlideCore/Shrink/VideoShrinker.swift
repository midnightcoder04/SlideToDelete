public import AVFoundation
import VideoToolbox

/// Makes smaller or shorter copies of videos. HDR stays HDR, sound is copied as it is, and what cannot survive
/// (slow motion, spatial video, several picture tracks) is left alone.
public enum VideoShrinker {
    struct Facts {
        let asset: AVURLAsset
        let track: AVAssetTrack
        let audio: [AVAssetTrack]
        let video: VideoFacts
        let transform: CGAffineTransform
        let duration: CMTime
        let transfer: String?
        let color: [String: String]?

        var isHDR: Bool { transfer == AVVideoTransferFunction_ITU_R_2100_HLG || transfer == AVVideoTransferFunction_SMPTE_ST_2084_PQ }
        var displaySize: CGSize {
            let r = CGRect(x: 0, y: 0, width: video.width, height: video.height).applying(transform)
            return CGSize(width: abs(r.width), height: abs(r.height))
        }
    }

    static func facts(_ url: URL) async throws -> Facts {
        let asset = AVURLAsset(url: url, options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
        do {
            let tracks = try await asset.loadTracks(withMediaType: .video)
            guard let track = tracks.first else { throw SkipReason.unreadable }
            guard tracks.count == 1 else { throw SkipReason.unsupportedVideo }
            let (size, transform, rate, bitrate, formats, range) = try await track.load(.naturalSize, .preferredTransform, .nominalFrameRate, .estimatedDataRate, .formatDescriptions, .timeRange)
            guard let format = formats.first else { throw SkipReason.unreadable }
            if try await track.load(.mediaCharacteristics).contains(.containsStereoMultiviewVideo) { throw SkipReason.spatial }
            let audio = try await asset.loadTracks(withMediaType: .audio)
            var audioRate = 0.0
            for a in audio { audioRate += Double(try await a.load(.estimatedDataRate)) }
            func value(_ key: CFString) -> String? { CMFormatDescriptionGetExtension(format, extensionKey: key) as? String }
            let primaries = value(kCMFormatDescriptionExtension_ColorPrimaries), transfer = value(kCMFormatDescriptionExtension_TransferFunction), matrix = value(kCMFormatDescriptionExtension_YCbCrMatrix)
            var color: [String: String]?
            if let primaries, let transfer, let matrix { color = [AVVideoColorPrimariesKey: primaries, AVVideoTransferFunctionKey: transfer, AVVideoYCbCrMatrixKey: matrix] }
            let bytes = Int64(try url.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0)
            let duration = try await asset.load(.duration)
            return Facts(
                asset: asset, track: track, audio: audio,
                video: VideoFacts(bytes: bytes, width: Int(size.width), height: Int(size.height), seconds: max(range.duration.seconds, duration.seconds), frameRate: Double(rate), videoBitrate: Double(bitrate), audioBitrate: audioRate),
                transform: transform, duration: duration, transfer: transfer, color: color
            )
        } catch let reason as SkipReason { throw reason } catch is CancellationError { throw CancellationError() } catch { throw SkipReason.unreadable }
    }

    // MARK: Smaller

    /// Writes `output` and returns its size. Throws a `SkipReason`, `FailReason` or `CancellationError`; the output is then removed.
    @concurrent public static func shrink(_ input: URL, to output: URL, preset: VideoPreset, progress: @escaping @Sendable (Double) -> Void) async throws -> Int64 {
        try await cleaningUp(output) { beat in
            let source = try await facts(input)
            // Photos slows these down by itself; a plain copy would lose that.
            guard (source.video.frameRate ?? 30) < 100 else { throw SkipReason.slowMotion }
            let known: Set<String> = [AVVideoTransferFunction_ITU_R_709_2, AVVideoTransferFunction_IEC_sRGB, AVVideoTransferFunction_ITU_R_2100_HLG, AVVideoTransferFunction_SMPTE_ST_2084_PQ, kCMFormatDescriptionTransferFunction_SMPTE_240M_1995 as String]
            if let transfer = source.transfer, !known.contains(transfer) { throw SkipReason.unsupportedVideo }
            guard let plan = VideoPlan(source.video, preset) else { throw SkipReason.notWorthIt }
            try await encode(source, plan, output, beat, progress)
            let bytes = Int64(try output.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0)
            guard ShrinkPolicy.isSmallEnough(source.video.bytes, bytes) else { throw SkipReason.notWorthIt }
            let scale = Double(plan.width) / Double(source.video.width)
            try await verify(output, against: source, size: CGSize(width: source.displaySize.width * scale, height: source.displaySize.height * scale), from: 0, seconds: source.video.seconds)
            return bytes
        }
    }

    /// Seconds without any progress before a video is given up. Finishing a large file takes a while too.
    private static let patience = 120

    private static func cleaningUp(_ output: URL, _ work: @escaping @Sendable (_ beat: @escaping @Sendable () -> Void) async throws -> Int64) async throws -> Int64 {
        try? FileManager.default.removeItem(at: output)
        do { return try await withPatience(patience, orThrow: FailReason.encoder, work) } catch {
            try? FileManager.default.removeItem(at: output)
            if Task.isCancelled { throw CancellationError() }
            if error is SkipReason || error is FailReason || error is CancellationError { throw error }
            throw FailReason.encoder
        }
    }

    private static func encode(_ source: Facts, _ plan: VideoPlan, _ output: URL, _ beat: @escaping @Sendable () -> Void, _ progress: @escaping @Sendable (Double) -> Void) async throws {
        let reader = try AVAssetReader(asset: source.asset), writer = try AVAssetWriter(outputURL: output, fileType: .mov)
        writer.metadata = try await source.asset.load(.metadata)
        writer.shouldOptimizeForNetworkUse = true

        let format = source.isHDR ? kCVPixelFormatType_420YpCbCr10BiPlanarVideoRange : kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
        let pictures = AVAssetReaderTrackOutput(track: source.track, outputSettings: [kCVPixelBufferPixelFormatTypeKey as String: format, kCVPixelBufferIOSurfacePropertiesKey as String: [String: String]()])
        var settings: [String: Any] = [
            AVVideoCodecKey: AVVideoCodecType.hevc, AVVideoWidthKey: plan.width, AVVideoHeightKey: plan.height,
            AVVideoCompressionPropertiesKey: [
                AVVideoAverageBitRateKey: plan.bitrate,
                AVVideoExpectedSourceFrameRateKey: Int((source.video.frameRate ?? 30).rounded()),
                AVVideoMaxKeyFrameIntervalDurationKey: 2,
                AVVideoProfileLevelKey: (source.isHDR ? kVTProfileLevel_HEVC_Main10_AutoLevel : kVTProfileLevel_HEVC_Main_AutoLevel) as String,
            ] as [String: Any],
        ]
        if let color = source.color { settings[AVVideoColorPropertiesKey] = color }
        let pictureInput = AVAssetWriterInput(mediaType: .video, outputSettings: settings)
        pictureInput.transform = source.transform
        guard reader.canAdd(pictures), writer.canAdd(pictureInput) else { throw FailReason.encoder }

        nonisolated(unsafe) let pictureSource = reader.outputProvider(for: pictures), pictureTarget = writer.inputReceiver(for: pictureInput)
        nonisolated(unsafe) var sounds: [(AVAssetReaderOutput.Provider<CMReadySampleBuffer<CMSampleBuffer.DynamicContent>>, AVAssetWriterInput.SampleBufferReceiver)] = []
        for track in source.audio {
            let out = AVAssetReaderTrackOutput(track: track, outputSettings: nil)
            let hint = try await track.load(.formatDescriptions).first
            let input = AVAssetWriterInput(mediaType: .audio, outputSettings: nil, sourceFormatHint: hint)
            guard reader.canAdd(out), writer.canAdd(input) else { throw SkipReason.unsupportedVideo }
            input.languageCode = try await track.load(.languageCode)
            input.marksOutputTrackAsEnabled = try await track.load(.isEnabled)
            sounds.append((reader.outputProvider(for: out), writer.inputReceiver(for: input)))
        }
        try reader.start()
        try writer.start()
        writer.startSession(atSourceTime: .zero)
        let seconds = source.video.seconds
        do {
            try await withThrowingTaskGroup(of: Void.self) { group in
                group.addTask {
                    var shown = 0.0
                    while let sample = try await pictureSource.next() {
                        try Task.checkCancellation()
                        try await pictureTarget.append(sample)
                        beat()
                        let done = min(1, max(0, sample.presentationTimeStamp.seconds / seconds))
                        if done - shown >= 0.01 { shown = done; progress(done) }
                    }
                    pictureTarget.finish()
                }
                for i in sounds.indices {
                    group.addTask {
                        while let sample = try await sounds[i].0.next() {
                            try Task.checkCancellation()
                            try await sounds[i].1.append(sample)
                            beat()
                        }
                        sounds[i].1.finish()
                    }
                }
                try await group.waitForAll()
            }
        } catch {
            reader.cancelReading()
            writer.cancelWriting()
            throw error
        }
        writer.endSession(atSourceTime: source.duration)
        await writer.finishWriting()
        guard writer.status == .completed, reader.status != .failed else { throw FailReason.encoder }
    }

    // MARK: Shorter

    public static let minTrimSeconds = 1.0

    /// Cuts without encoding again, so the picture stays exactly as good.
    @concurrent public static func trim(_ input: URL, to output: URL, from start: Double, until end: Double, progress: @escaping @Sendable (Double) -> Void) async throws -> Int64 {
        try await cleaningUp(output) { beat in
            let source = try await facts(input)
            guard start >= 0, end <= source.duration.seconds + 0.1, end - start >= minTrimSeconds, end - start < source.duration.seconds - 0.05 else { throw SkipReason.badRange }
            guard (source.video.frameRate ?? 30) < 100 else { throw SkipReason.slowMotion }
            guard let session = AVAssetExportSession(asset: source.asset, presetName: AVAssetExportPresetPassthrough) else { throw FailReason.encoder }
            session.timeRange = CMTimeRange(start: CMTime(seconds: start, preferredTimescale: 600), end: CMTime(seconds: end, preferredTimescale: 600))
            session.metadata = try await source.asset.load(.metadata)
            let states = session.states(updateInterval: 0.2)
            let watching = Task { for await state in states { beat(); if case .exporting(let p) = state { progress(p.fractionCompleted) } } }
            defer { watching.cancel() }
            try await session.export(to: output, as: .mov)
            try await verify(output, against: source, size: source.displaySize, from: start, seconds: end - start)
            return Int64(try output.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0)
        }
    }

    // MARK: Checking

    /// The finished file must have the same shape, length, sound, HDR and place, and show the same pictures.
    private static func verify(_ url: URL, against source: Facts, size: CGSize, from start: Double, seconds: Double) async throws {
        let copy: Facts
        do { copy = try await facts(url) } catch is CancellationError { throw CancellationError() } catch { throw FailReason.verification }
        guard abs(copy.displaySize.width - size.width) <= 8, abs(copy.displaySize.height - size.height) <= 8,
              copy.audio.count == source.audio.count, copy.isHDR == source.isHDR,
              abs(copy.duration.seconds - seconds) <= max(0.5, seconds * 0.02),
              try await place(copy.asset) == place(source.asset) else { throw FailReason.verification }
        for part in [0.1, 0.5, 0.9] {
            try Task.checkCancellation()
            let at = seconds * part
            guard let new = try? await frame(copy.asset, at), let old = try? await frame(source.asset, start + at) else { throw FailReason.verification }
            if let a = ImageSignals.dHash(new), let b = ImageSignals.dHash(old), ImageSignals.distance(a, b) > 14 { throw FailReason.verification }
        }
    }

    private static func place(_ asset: AVURLAsset) async throws -> String? {
        let items = AVMetadataItem.metadataItems(from: try await asset.load(.metadata), filteredByIdentifier: .quickTimeMetadataLocationISO6709)
        return try await items.first?.load(.stringValue)
    }

    private static func frame(_ asset: AVURLAsset, _ seconds: Double) async throws -> GrayImage? {
        let generator = AVAssetImageGenerator(asset: asset)
        generator.maximumSize = CGSize(width: 512, height: 512)
        generator.appliesPreferredTrackTransform = true
        generator.requestedTimeToleranceBefore = .zero
        generator.requestedTimeToleranceAfter = CMTime(seconds: 0.1, preferredTimescale: 600)
        return GrayImage(try await generator.image(at: CMTime(seconds: seconds, preferredTimescale: 600)).image)
    }
}
