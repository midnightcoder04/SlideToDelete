public import CoreGraphics
public import Foundation
import Vision

/// The words in a picture, read on the device, with the parts people usually want to keep.
public struct FoundText: Equatable, Sendable {
    public var lines: [String] = []
    public var links: [URL] = []
    /// Codes: short runs of digits on their own, and booking-style mixes of capitals and digits.
    public var codes: [String] = []
    public var phoneNumbers: [String] = []

    public var text: String { lines.joined(separator: "\n") }
    public var isEmpty: Bool { lines.isEmpty && links.isEmpty }

    public init(lines: [String], barcodes: [String] = []) {
        self.lines = lines
        for payload in barcodes { if let url = URL(string: payload), url.scheme?.hasPrefix("http") == true { links.append(url) } }
        let types: NSTextCheckingResult.CheckingType = [.link, .phoneNumber]
        if let detector = try? NSDataDetector(types: types.rawValue) {
            let text = self.text
            detector.enumerateMatches(in: text, range: NSRange(text.startIndex..., in: text)) { match, _, _ in
                if let url = match?.url, !links.contains(url) { links.append(url) }
                if let number = match?.phoneNumber, !phoneNumbers.contains(number) { phoneNumbers.append(number) }
            }
        }
        for line in lines {
            for word in line.split(whereSeparator: { !$0.isLetter && !$0.isNumber && $0 != "-" }) {
                let digits = word.count(where: \.isNumber)
                let isPin = digits == word.count && (4...8).contains(digits) && !Self.isYear(word)
                let isBooking = (5...12).contains(word.count) && digits >= 1 && word.contains(where: \.isUppercase) && !word.contains(where: \.isLowercase)
                let code = String(word)
                if isPin || isBooking, !codes.contains(code), !phoneNumbers.contains(where: { $0.contains(code) }) { codes.append(code) }
            }
        }
    }

    private static func isYear(_ word: Substring) -> Bool { word.count == 4 && (word.hasPrefix("19") || word.hasPrefix("20")) }

    public static func read(_ image: CGImage) async throws -> FoundText {
        var request = RecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.automaticallyDetectsLanguage = true
        let text = try await request.perform(on: image).compactMap { $0.topCandidates(1).first?.string }
        let codes = (try? await DetectBarcodesRequest().perform(on: image)) ?? []
        return FoundText(lines: text, barcodes: codes.compactMap(\.payloadString))
    }
}
