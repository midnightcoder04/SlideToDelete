public import CoreGraphics
import Vision

/// What a photo shows, as judged by the system's own classifier. A guess, and labelled as one.
public enum PhotoCategory: String, CaseIterable, Sendable {
    case documents, food, animals, people, scenery, vehicles

    /// Stored with each result; raise it when the labels change and photos are looked at again.
    static let version = 1

    private static let labels: [PhotoCategory: Set<String>] = [
        .documents: ["document", "printed_page", "receipt", "handwriting", "whiteboard", "flipchart", "diagram", "chart", "credit_card", "passport", "checkbook", "ticket", "newspaper", "sticky_note", "coupon"],
        .food: ["food", "dessert", "baked_goods", "fruit", "vegetable", "meat", "seafood", "coffee", "cocktail"],
        .animals: ["animal"],
        .people: ["people", "adult", "child", "baby", "teen", "crowd"],
        .scenery: ["mountain", "ocean", "beach", "forest", "sunset_sunrise", "water_body", "desert", "canyon", "hill", "waterfall", "shore", "night_sky", "snow", "glacier", "cliff", "island"],
        .vehicles: ["automobile", "truck", "bus", "motorcycle", "aircraft", "watercraft", "train", "bicycle"],
    ]

    /// Nil when nothing is certain enough. Throws where the classifier cannot run.
    public static func classify(_ image: CGImage) async throws -> (category: PhotoCategory, score: Double)? {
        let found = try await ClassifyImageRequest().perform(on: image)
        var scores: [PhotoCategory: Double] = [:]
        for observation in found where observation.confidence >= 0.25 {
            for (category, names) in labels where names.contains(observation.identifier) {
                scores[category] = max(scores[category] ?? 0, Double(observation.confidence))
            }
        }
        return pick(scores)
    }

    /// The most certain one. Pages of text score low, but nothing else gives them more than traces. Writing beats people and food: a photographed page with a hand on it is still a document.
    static func pick(_ scores: [PhotoCategory: Double]) -> (category: PhotoCategory, score: Double)? {
        if let document = scores[.documents], document >= 0.6 { return (.documents, document) }
        return scores.filter { $0.value >= ($0.key == .documents ? 0.25 : 0.5) }.max { ($0.value, $1.key.rawValue) < ($1.value, $0.key.rawValue) }.map { ($0.key, $0.value) }
    }
}
