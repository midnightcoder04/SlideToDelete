import Foundation
import Observation

/// A place in the app that a widget, a Control, Siri or a reminder can open. None of them can delete anything.
nonisolated enum Route: Hashable, Sendable {
    /// A deck by its stored key.
    case deck(String)
    case round
    case review
    case cleanup
    case home

    private static let scheme = "slidetodelete"

    var url: URL {
        let path = switch self {
        case .deck(let key): "deck/" + key
        case .round: "round"
        case .review: "review"
        case .cleanup: "cleanup"
        case .home: "home"
        }
        return URL(string: "\(Self.scheme)://open/\(path)")!
    }

    init?(url: URL) {
        guard url.scheme == Self.scheme else { return nil }
        let parts = url.pathComponents.dropFirst()
        switch parts.first {
        case "deck": if let key = parts.dropFirst().first { self = .deck(key) } else { return nil }
        case "round": self = .round
        case "review": self = .review
        case "cleanup": self = .cleanup
        case "home": self = .home
        default: return nil
        }
    }
}

/// Holds a request to open something until the app can show it.
@MainActor @Observable
final class Router {
    static let shared = Router()

    var route: Route?
}
