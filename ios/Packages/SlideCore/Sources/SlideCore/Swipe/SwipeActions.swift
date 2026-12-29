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

/// Which action each direction does. Several directions may do the same; a direction may do nothing.
public struct SwipeActionMap: Equatable, Sendable {
    private var byDirection: [SwipeDirection: SwipeAction]

    public static let standard = SwipeActionMap(byDirection: [.left: .delete, .right: .keep, .up: .later, .down: .share])

    public func action(for direction: SwipeDirection) -> SwipeAction? { byDirection[direction] }

    /// The first direction, in the order of `SwipeDirection`, that does `action`.
    public func direction(of action: SwipeAction) -> SwipeDirection? { assigned.first { $0.action == action }?.direction }

    /// The first direction a recorded decision would be swiped now, or nil when no direction does it any more.
    public func direction(of decision: SwipeDecision) -> SwipeDirection? {
        assigned.first { $0.action.decision == decision }?.direction
    }

    public var assigned: [(direction: SwipeDirection, action: SwipeAction)] {
        SwipeDirection.allCases.compactMap { d in byDirection[d].map { (d, $0) } }
    }

    /// `assigned` with every action once, on its first direction: for buttons and accessibility actions.
    public var distinct: [(direction: SwipeDirection, action: SwipeAction)] {
        assigned.filter { direction(of: $0.action) == $0.direction }
    }

    /// Whether Favourites take the place of "Decide later" (the switch in the settings). Nil when the question makes
    /// no sense: no direction does either, or both have directions of their own.
    public var favoriteInsteadOfLater: Bool? {
        let favorite = direction(of: .favorite as SwipeAction) != nil
        return favorite == (direction(of: .later as SwipeAction) != nil) ? nil : favorite
    }

    /// Every direction with "Decide later" adds to Favourites from now on, or the other way round.
    public func withFavoriteInsteadOfLater(_ on: Bool) -> SwipeActionMap {
        let (from, to): (SwipeAction, SwipeAction) = on ? (.later, .favorite) : (.favorite, .later)
        return SwipeActionMap(byDirection: byDirection.mapValues { $0 == from ? to : $0 })
    }

    /// The buttons under the card, one per action. Undo (nil) comes first and Keep sits in the middle of the row.
    public var buttons: [SwipeDirection?] {
        let keep = direction(of: .keep as SwipeAction)
        var row: [SwipeDirection?] = [nil] + distinct.map(\.direction).filter { $0 != keep }
        if let keep { row.insert(keep, at: (row.count + 1) / 2) }
        return row
    }

    public var activeDirections: Set<SwipeDirection> { Set(byDirection.keys) }

    /// `direction` does `action` from now on (nil: nothing). The other directions stay as they are.
    public func assigning(_ action: SwipeAction?, to direction: SwipeDirection) -> SwipeActionMap {
        var updated = byDirection
        updated[direction] = action
        return SwipeActionMap(byDirection: updated)
    }

    /// "left=delete,up=later,down=share,right=keep"; empty directions are written as "none".
    public var encoded: String {
        SwipeDirection.allCases.map { "\($0.rawValue)=\(byDirection[$0]?.rawValue ?? "none")" }.joined(separator: ",")
    }

    /// Nil or blank gives the defaults. Unknown parts are ignored; of a direction named twice the first one counts.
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
            if map[direction] == nil { map[direction] = action }
        }
        byDirection = map
    }

    private init(byDirection: [SwipeDirection: SwipeAction]) { self.byDirection = byDirection }
}
