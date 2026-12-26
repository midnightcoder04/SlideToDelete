/// The four ways a card can be swiped, in the order buttons and settings rows are shown.
public enum SwipeDirection: String, CaseIterable, Codable, Sendable {
    case left, up, down, right

    public var isVertical: Bool { self == .up || self == .down }
}

/// What a swipe does to an item. Stored by raw value in `swipe_action.decision`; never rename.
public enum SwipeDecision: String, CaseIterable, Codable, Sendable {
    case delete = "DELETE"
    case keep = "KEEP"
    case later = "LATER"
    case favorite = "FAVORITE"
    case album = "ALBUM"
    case shrink = "SHRINK"
}

/// What a direction can be set to do. The raw value is persisted; never rename.
///
/// `share` is the only action that does not advance the card: it opens the share sheet and records nothing.
public enum SwipeAction: String, CaseIterable, Codable, Sendable {
    case delete, keep, later, share, favorite, album, shrink

    public var decision: SwipeDecision? {
        switch self {
        case .delete: .delete
        case .keep: .keep
        case .later: .later
        case .share: nil
        case .favorite: .favorite
        case .album: .album
        case .shrink: .shrink
        }
    }

    public var advances: Bool { decision != nil }
}

/// Which action each direction does. An action sits on at most one direction; a direction may do nothing.
///
/// Assigning an action that is already on another direction swaps the two, so nothing is ever silently lost.
public struct SwipeActionMap: Equatable, Sendable {
    private var byDirection: [SwipeDirection: SwipeAction]

    public static let standard = SwipeActionMap(byDirection: [.left: .delete, .right: .keep, .up: .later, .down: .share])

    public func action(for direction: SwipeDirection) -> SwipeAction? { byDirection[direction] }

    public func direction(of action: SwipeAction) -> SwipeDirection? { byDirection.first { $0.value == action }?.key }

    /// The direction a recorded decision would be swiped now, or nil when no direction does it any more.
    public func direction(of decision: SwipeDecision) -> SwipeDirection? {
        byDirection.first { $0.value.decision == decision }?.key
    }

    public var assigned: [(direction: SwipeDirection, action: SwipeAction)] {
        SwipeDirection.allCases.compactMap { d in byDirection[d].map { (d, $0) } }
    }

    /// The buttons under the card. Undo (nil) comes first and Keep sits in the middle of the row.
    public var buttons: [SwipeDirection?] {
        let keep = direction(of: .keep as SwipeAction)
        var row: [SwipeDirection?] = [nil] + SwipeDirection.allCases.filter { byDirection[$0] != nil && $0 != keep }
        if let keep { row.insert(keep, at: (row.count + 1) / 2) }
        return row
    }

    public var activeDirections: Set<SwipeDirection> { Set(byDirection.keys) }

    public func assigning(_ action: SwipeAction?, to direction: SwipeDirection) -> SwipeActionMap {
        var updated = byDirection
        let previous = updated[direction]
        guard let action else {
            updated[direction] = nil
            return SwipeActionMap(byDirection: updated)
        }
        if let other = self.direction(of: action), other != direction { updated[other] = previous }
        updated[direction] = action
        return SwipeActionMap(byDirection: updated)
    }

    /// The direction `action` would be taken from (for the "swaps with" note), or nil.
    public func swapPartner(assigning action: SwipeAction, to direction: SwipeDirection) -> SwipeDirection? {
        self.direction(of: action).flatMap { $0 == direction ? nil : $0 }
    }

    /// "left=delete,up=later,down=share,right=keep"; empty directions are written as "none".
    public var encoded: String {
        SwipeDirection.allCases.map { "\($0.rawValue)=\(byDirection[$0]?.rawValue ?? "none")" }.joined(separator: ",")
    }

    /// Nil or blank gives the defaults. Unknown parts are ignored; a repeated action stays on the first direction.
    public init(decoding text: String?) {
        guard let text, !text.allSatisfy(\.isWhitespace) else {
            self = .standard
            return
        }
        var map: [SwipeDirection: SwipeAction] = [:]
        for part in text.split(separator: ",") {
            let pair = part.split(separator: "=", maxSplits: 1).map { $0.filter { !$0.isWhitespace } }
            guard pair.count == 2, let direction = SwipeDirection(rawValue: pair[0]),
                  let action = SwipeAction(rawValue: pair[1]) else { continue }
            if map[direction] == nil, !map.values.contains(action) { map[direction] = action }
        }
        byDirection = map
    }

    private init(byDirection: [SwipeDirection: SwipeAction]) { self.byDirection = byDirection }
}
