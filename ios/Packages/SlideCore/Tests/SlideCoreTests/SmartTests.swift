import CoreGraphics
import CoreText
import Foundation
import Testing
@testable import SlideCore

/// Pictures made for these tests.
enum Synthetic {
    static func gray(_ w: Int = 400, _ h: Int = 300, _ value: (Int, Int) -> Double) -> GrayImage {
        GrayImage(width: w, height: h, pixels: (0..<(w * h)).map { UInt8(min(255, max(0, value($0 % w, $0 / w)))) })
    }

    static func flat(_ v: Double) -> GrayImage { gray { _, _ in v } }
    static func checkers(_ cell: Int) -> GrayImage { gray { x, y in (x / cell + y / cell) % 2 == 0 ? 230 : 25 } }
    static func waves(_ phase: Double = 0, w: Int = 400, h: Int = 300) -> GrayImage {
        gray(w, h) { x, y in 128 + 100 * sin(8 * .pi * Double(x) / Double(w) + phase) * sin(4 * .pi * Double(y) / Double(h)) }
    }

    static func stripes() -> GrayImage { gray { x, _ in (x / 40) % 2 == 0 ? 220 : 40 } }
    static func radial() -> GrayImage { gray { x, y in 255 - min(255, hypot(Double(x - 200), Double(y - 150)) * 1.25) } }

    static func blurred(_ image: GrayImage, _ r: Int) -> GrayImage {
        gray(image.width, image.height) { x, y in
            var sum = 0, n = 0
            for dy in -r...r { for dx in -r...r {
                sum += Int(image.pixels[min(image.height - 1, max(0, y + dy)) * image.width + min(image.width - 1, max(0, x + dx))])
                n += 1
            } }
            return Double(sum / n)
        }
    }

    static func text(_ lines: [String]) -> CGImage {
        let c = CGContext(data: nil, width: 1100, height: 120 * lines.count + 80, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
        c.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
        c.fill(CGRect(x: 0, y: 0, width: c.width, height: c.height))
        for (i, line) in lines.enumerated() {
            let font = CTFontCreateWithName("Helvetica" as CFString, 54, nil)
            c.textPosition = CGPoint(x: 40, y: CGFloat(c.height - 100 - i * 120))
            CTLineDraw(CTLineCreateWithAttributedString(NSAttributedString(string: line, attributes: [NSAttributedString.Key(kCTFontAttributeName as String): font])), c)
        }
        return c.makeImage()!
    }
}

struct ImageSignalTests {
    @Test func flatPicturesHaveNoHashAndNoEdges() {
        let black = ImageSignals(Synthetic.flat(0))
        #expect(black.dHash == nil && black.sharpness == 0 && black.luminance == 0)
        #expect(ImageSignals(Synthetic.flat(128)).luminance == 128)
        #expect(ImageSignals.dHash(Synthetic.gray { x, _ in Double(x) * 255 / 400 }) == nil)
        #expect(ImageSignals.dHash(Synthetic.gray { _, y in Double(y) * 255 / 300 }) == nil)
    }

    @Test func blurLowersSharpness() throws {
        let sharp = Synthetic.checkers(12)
        let scores = try [sharp, Synthetic.blurred(sharp, 4), Synthetic.blurred(sharp, 8)].map { try #require(ImageSignals($0).sharpness) }
        #expect(scores[0] > scores[1] * 2 && scores[1] > scores[2])
    }

    /// iOS keeps only a small preview of photos in iCloud. Judging that would call every one of them blurry.
    @Test func smallPreviewsAreNotJudged() {
        #expect(ImageSignals(Synthetic.waves(w: 200, h: 150)).sharpness == nil)
        #expect(ImageSignals(Synthetic.waves(w: 200, h: 150)).dHash != nil)
    }

    @Test func hashesSurviveScalingAndTellPicturesApart() throws {
        let base = try #require(ImageSignals.dHash(Synthetic.waves()))
        #expect(ImageSignals.distance(base, try #require(ImageSignals.dHash(Synthetic.waves(w: 800, h: 600)))) <= 4)
        let hashes = try [Synthetic.checkers(50), Synthetic.waves(), Synthetic.waves(.pi), Synthetic.stripes(), Synthetic.radial()].map { try #require(ImageSignals.dHash($0)) }
        for i in hashes.indices { for j in hashes.indices where i < j { #expect(ImageSignals.distance(hashes[i], hashes[j]) > 12) } }
    }

    @Test func readsTextLinksAndCodes() async throws {
        let found = try await FoundText.read(Synthetic.text(["Your booking XK42QP", "Code 482913", "Visit www.example.com"]))
        #expect(found.text.contains("booking"))
        #expect(found.codes == ["XK42QP", "482913"])
        #expect(found.links.map { $0.host() } == ["www.example.com"])
    }

    @Test func yearsAndWordsAreNotCodes() {
        let found = FoundText(lines: ["Summer 2024 HELLO", "Call +49 30 1234567"], barcodes: ["https://example.com/a", "plain"])
        #expect(found.codes.isEmpty)
        #expect(found.links.map(\.absoluteString) == ["https://example.com/a"])
        #expect(found.phoneNumbers.count == 1)
    }

    @Test func writingBeatsWhatElseIsInThePicture() {
        #expect(PhotoCategory.pick([.documents: 0.65, .people: 0.9])?.category == .documents)
        #expect(PhotoCategory.pick([.documents: 0.5, .people: 0.9])?.category == .people)
        #expect(PhotoCategory.pick([.food: 0.4]) == nil)
        #expect(PhotoCategory.pick([.documents: 0.3])?.category == .documents)
    }

    @Test func aPageOfTextIsADocument() async throws {
        let page = Synthetic.text((1...9).map { "Invoice line \($0): total amount due 1\($0).50" })
        #expect(try await PhotoCategory.classify(page)?.category == .documents)
    }
}

struct SmartSnapshotTests {
    func item(_ id: Int64, millis: Int64 = 0, size: Int64? = 1000, added: Int64 = 0, video: Bool = false, kept: Bool = false, protected: Bool = false, filed: Bool = false, pixels: Int64 = 100) -> SmartItem {
        SmartItem(id: id, assetID: "a\(id)", isVideo: video, sizeBytes: size, createdMillis: millis, durationMillis: nil, pixels: pixels, isKept: kept, isProtected: protected, isFiled: filed, addedMillis: added)
    }

    func photo(_ item: SmartItem, hash: UInt64? = nil, sharpness: Double? = nil, luminance: Double? = nil, full: String? = nil) -> SmartSnapshot.Row {
        var row = SmartSnapshot.Row(item: item, kind: item.isVideo ? .video : .photo)
        row.isAnalysed = true
        (row.hash, row.sharpness, row.luminance, row.fullHash) = (hash, sharpness, luminance, full)
        return row
    }

    func bits(_ n: Int) -> UInt64 { n == 0 ? 0 : UInt64.max >> UInt64(64 - n) }

    @Test func clustersOnlyWhatIsCloseInTimeAndLook() {
        func cluster(_ photos: [(UInt64, Int64)]) -> [[Int64]] {
            SimilarityClusterer().cluster(photos.enumerated().map { PhotoSignature(id: Int64($0 + 1), hash: $1.0, millis: $1.1) })
        }
        #expect(cluster([(0, 0), (bits(10), 9_000)]) == [[1, 2]]) // burst
        #expect(cluster([(0, 0), (bits(10), 11_000)]) == []) // too different for shots further apart
        #expect(cluster([(0, 0), (bits(6), 299_000)]) == [[1, 2]])
        #expect(cluster([(0, 0), (0, 301_000)]) == [])
        // A drifts to C by way of B, but C is too far from A.
        #expect(cluster([(0, 0), (bits(8), 1000), (bits(16), 2000)]) == [[1, 2]])
        #expect(cluster([(0, 0), (~0, 500), (1, 1000), (~1, 1500)]) == [[1, 3], [2, 4]])
    }

    @Test func theKeeperIsProtectedThenFiledThenFirst() {
        #expect(SmartSnapshot.keeper(of: [item(1, added: 5), item(2, added: 3), item(3, added: 3)]) == 2)
        #expect(SmartSnapshot.keeper(of: [item(1), item(2, added: 9, filed: true)]) == 2)
        #expect(SmartSnapshot.keeper(of: [item(1, filed: true), item(2, added: 9, protected: true)]) == 2)
    }

    @Test func duplicatesNeverSuggestKeptOrProtectedCopies() {
        let s = SmartSnapshot([
            photo(item(1), full: "x"), photo(item(2, kept: true), full: "x"), photo(item(3), full: "x"),
            photo(item(4, protected: true), full: "y"), photo(item(5, protected: true), full: "y"),
            photo(item(6), full: "z"),
        ])
        #expect(s.duplicates.map(\.id) == ["x"])
        #expect(s.duplicates[0].keeper == 1)
        #expect(s.duplicates[0].removable().map(\.id) == [3])
        #expect(s.duplicates[0].removable(keeping: 3).map(\.id) == [1])
    }

    @Test func similarSuggestsTheSharpestAndSkipsExactCopies() {
        let s = SmartSnapshot([
            photo(item(1, millis: 0), hash: 0xFF00, sharpness: 10), photo(item(2, millis: 1000), hash: 0xFF01, sharpness: 90),
            photo(item(3, millis: 2000), hash: 0xFF00, sharpness: 20, full: "x"), photo(item(4, millis: 2000), hash: 0xFF00, sharpness: 20, full: "x"),
        ])
        #expect(s.similar.map { $0.items.map(\.id) } == [[1, 2, 3]])
        #expect(s.similar[0].best == 2)
        #expect(s.similar[0].allButBest.map(\.id) == [1, 3])
    }

    @Test func similarPrefersTheOriginalOverANearlyEquallySharpSmallerCopy() {
        func best(_ scores: [(Double?, Int64)]) -> Int64 {
            SmartSnapshot(scores.enumerated().map { n, s in
                photo(item(Int64(n + 1), millis: Int64(n) * 1000, pixels: s.1), hash: 0xFF00, sharpness: s.0)
            }).similar[0].best
        }
        #expect(best([(1150, 100), (1126, 200)]) == 2)
        #expect(best([(80, 100), (50, 200)]) == 1) // clearly sharper wins
        #expect(best([(80, 100), (nil, 200)]) == 1) // no score ranks last
        #expect(best([(nil, 100), (nil, 200)]) == 2)
        #expect(best([(0, 100), (0, 200)]) == 2)
    }

    @Test func blurryLeavesOutDarkAndDarkLeavesOutText() {
        let s = SmartSnapshot([
            photo(item(1), sharpness: 20, luminance: 120), photo(item(2), sharpness: 5, luminance: 8), photo(item(3), sharpness: 3000, luminance: 10),
            photo(item(4), sharpness: 900, luminance: 120), photo(item(5, kept: true), sharpness: 1, luminance: 120), photo(item(6), luminance: 120),
        ])
        #expect(s.blurry().map(\.id) == [1])
        #expect(s.dark().map(\.id) == [2])
        #expect(s.blurry(1).map(\.id) == [1])
        #expect(s.blurry(0).isEmpty)
    }

    @Test func theQuickWinNeverOffersAKeeperTwice() {
        let mb: Int64 = 1_000_000
        let s = SmartSnapshot([
            photo(item(1, size: 80 * mb, video: true), full: "v"), photo(item(2, size: 80 * mb, video: true), full: "v"),
            photo(item(3, size: 60 * mb, video: true)), photo(item(4, size: 10 * mb, video: true)),
        ])
        let win = QuickWin(s)
        #expect(win.extras.map(\.id) == [2] && win.videos.map(\.id) == [3])
        #expect(win.bytes == 140 * mb && win.isWorthwhile)
    }
}

struct SmartStoreTests {
    let library: LibraryStore
    let swipes: SwipeStore
    let browse: BrowseStore
    let smart: SmartStore

    init() throws {
        let database = try AppDatabase.inMemory()
        library = LibraryStore(database)
        swipes = SwipeStore(database)
        browse = BrowseStore(database)
        smart = SmartStore(database)
    }

    func add(_ sizes: [Int64?], modified: Int64 = 1) async throws {
        try await library.upsert(sizes.indices.map { AssetRecord(assetID: "a\($0 + 1)", type: .image, createdMillis: Int64($0) * 1000, addedMillis: 0, modifiedMillis: modified, width: 10, height: 10) })
        try await library.setDetails(sizes.enumerated().map { .init(assetID: "a\($0 + 1)", sizeBytes: $1, fileName: nil) })
    }

    @Test func anEditedPhotoIsLookedAtAgain() async throws {
        try await add([1, 2])
        let first = try await smart.needingAnalysis(limit: 10, classifying: true)
        #expect(first.map(\.id) == [2, 1])
        let signals = ImageSignals(Synthetic.waves())
        try await smart.save(first.map { .init(target: $0, signals: signals, category: .some(.some((.food, 0.9)))) })
        #expect(try await smart.needingAnalysis(limit: 10, classifying: true).isEmpty)
        #expect(try await smart.snapshot().categories[.food]?.count == 2)
        try await library.upsert([AssetRecord(assetID: "a1", type: .image, createdMillis: 0, addedMillis: 0, modifiedMillis: 5, width: 10, height: 10)])
        #expect(try await smart.needingAnalysis(limit: 10, classifying: true).map(\.id) == [1])
        #expect(try await smart.snapshot().photosAnalysed == 1)
    }

    @Test func theClassifierCanCatchUpLater() async throws {
        try await add([1])
        let target = try await smart.needingAnalysis(limit: 10, classifying: false)[0]
        try await smart.save([.init(target: target, signals: ImageSignals(Synthetic.waves()), category: nil)])
        #expect(try await smart.needingAnalysis(limit: 10, classifying: false).isEmpty)
        #expect(try await smart.needingAnalysis(limit: 10, classifying: true).count == 1)
    }

    @Test func onlyPossibleCopiesAreRead() async throws {
        try await add([5, 5, 7, nil, nil, 5])
        #expect(try await smart.needingPartialHash(limit: 10).map(\.id) == [1, 2, 6])
        for (id, start) in [(1, "p"), (2, "p"), (6, "q")] as [(Int64, String)] {
            try await smart.save(.found(start), isFull: false, for: .init(id: id, assetID: "", modifiedMillis: 1))
        }
        #expect(try await smart.needingPartialHash(limit: 10).isEmpty)
        #expect(try await smart.needingFullHash(limit: 10).map(\.id) == [1, 2])
        for id in [1, 2] as [Int64] { try await smart.save(.found("full"), isFull: true, for: .init(id: id, assetID: "", modifiedMillis: 1)) }
        #expect(try await smart.needingFullHash(limit: 10).isEmpty)
        #expect(try await smart.snapshot().duplicates.map { $0.items.map(\.id) } == [[1, 2]])
        _ = try await browse.stage([2])
        #expect(try await smart.snapshot().duplicates.isEmpty)
    }

    @Test func originalsInCloudAreCountedNotGuessed() async throws {
        try await add([5, 5])
        try await smart.save(.onlyInCloud, isFull: false, for: .init(id: 1, assetID: "", modifiedMillis: 1))
        #expect(try await smart.snapshot().duplicatesUnchecked == 1)
        #expect(try await smart.needingPartialHash(limit: 10).map(\.id) == [2])
        try await smart.retryFailures()
        #expect(try await smart.needingPartialHash(limit: 10).map(\.id) == [1, 2])
    }

    @Test func biggestHerePutsCloudItemsLast() async throws {
        try await add([10, 40, 30, 20])
        #expect(try await smart.needingPlace(limit: 2, notSince: .now).map(\.id) == [2, 3])
        try await smart.save([2: .cloud, 3: .here])
        #expect(try await swipes.queue(DeckID.biggestHere.definition(), seed: 0, limit: 9).map(\.id) == [3, 4, 1, 2])
        #expect(try await smart.needingPlace(limit: 9, notSince: .now.addingTimeInterval(-60)).map(\.id) == [4, 1])
        #expect(try await smart.place(of: 2) == .cloud)
    }

    @Test func aResultCanBeSwiped() async throws {
        try await add([10, 40, 30])
        let deck = try await browse.deck(for: smart.storeSet("blurry", ids: [1, 3]))
        #expect(try await swipes.queue(swipes.definition(of: deck), seed: 0, limit: 9).map(\.id) == [3, 1])
    }

    @Test func aLargeLibraryIsSummedUpQuickly() async throws {
        try await library.upsert((0..<50_000).map { AssetRecord(assetID: "a\($0)", type: .image, createdMillis: Int64($0) * 20_000, addedMillis: 0, modifiedMillis: 1, width: 1, height: 1) })
        let targets = try await smart.needingAnalysis(limit: 50_000, classifying: true)
        let pictures = [Synthetic.waves(), Synthetic.checkers(50), Synthetic.radial(), Synthetic.stripes()].map(ImageSignals.init)
        try await smart.save(targets.enumerated().map { .init(target: $1, signals: pictures[$0 % 4], category: .some(nil)) })
        let time = try await ContinuousClock().measure { _ = try await smart.snapshot() }
        print("smart 50,000: \(time)")
        #expect(time < .seconds(4))
        let next = try await ContinuousClock().measure { _ = try await smart.needingPartialHash(limit: 50) }
        print("hash candidates 50,000: \(next)")
        #expect(next < .seconds(1))
    }
}
