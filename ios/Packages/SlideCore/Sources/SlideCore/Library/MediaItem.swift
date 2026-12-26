import Foundation
import GRDB

public enum MediaType: String, Codable, Sendable {
    case image = "IMAGE"
    case video = "VIDEO"
}

/// What PhotoKit says about one asset, ready to be written to the index.
public struct AssetRecord: Equatable, Sendable {
    public var assetID: String
    public var type: MediaType
    public var isScreenshot = false
    public var isScreenRecording = false
    public var isLivePhoto = false
    public var isAnimated = false
    public var createdMillis: Int64
    public var addedMillis: Int64
    public var modifiedMillis: Int64
    public var width: Int
    public var height: Int
    public var durationMillis: Int64?
    public var isFavorite = false
    public var burstID: String?

    public init(assetID: String, type: MediaType, createdMillis: Int64, addedMillis: Int64, modifiedMillis: Int64, width: Int, height: Int, durationMillis: Int64? = nil) {
        self.assetID = assetID
        self.type = type
        self.createdMillis = createdMillis
        self.addedMillis = addedMillis
        self.modifiedMillis = modifiedMillis
        self.width = width
        self.height = height
        self.durationMillis = durationMillis
    }
}

/// One indexed photo or video. `sizeBytes` is nil while unknown; never treat that as zero.
public struct MediaItem: Identifiable, Hashable, Codable, Sendable, FetchableRecord {
    public let id: Int64
    public let assetID: String
    public let type: MediaType
    public let isScreenshot: Bool
    public let isScreenRecording: Bool
    public let isLivePhoto: Bool
    public let isAnimated: Bool
    public let fileName: String?
    public let sizeBytes: Int64?
    public let createdMillis: Int64
    public let modifiedMillis: Int64
    public let width: Int
    public let height: Int
    public let durationMillis: Int64?
    public let isFavorite: Bool

    enum CodingKeys: String, CodingKey {
        case id, type = "media_type", width, height
        case assetID = "asset_id", isScreenshot = "is_screenshot", isScreenRecording = "is_screen_recording"
        case isLivePhoto = "is_live", isAnimated = "is_animated", fileName = "file_name", sizeBytes = "size_bytes"
        case createdMillis = "created_millis", modifiedMillis = "modified_millis", durationMillis = "duration_millis"
        case isFavorite = "is_favorite"
    }

    public var date: Date { Date(timeIntervalSince1970: Double(createdMillis) / 1000) }
}
