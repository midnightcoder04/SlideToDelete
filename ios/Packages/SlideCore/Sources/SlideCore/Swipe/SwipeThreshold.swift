import CoreGraphics

/// Which way a drag is heading, and how close (0...1) it is to committing.
public struct SwipeIndicator: Equatable, Sendable {
    public var direction: SwipeDirection?
    public var progress: CGFloat

    public static let none = SwipeIndicator(direction: nil, progress: 0)
}

/// Pure swipe geometry. Only active directions show an indicator or commit; the rest spring back.
public enum SwipeThreshold {
    public static let horizontalFraction: CGFloat = 0.35
    public static let verticalFraction: CGFloat = 0.25
    /// Points per second.
    public static let minimumFling: CGFloat = 600
    /// Below this the direction comes from the release velocity instead of the offset.
    private static let slopFraction: CGFloat = 0.05

    public static let all = Set(SwipeDirection.allCases)

    public static func direction(_ v: CGSize) -> SwipeDirection? {
        if v == .zero { return nil }
        if abs(v.width) >= abs(v.height) { return v.width < 0 ? .left : .right }
        return v.height < 0 ? .up : .down
    }

    public static func indicator(offset: CGSize, card: CGSize, active: Set<SwipeDirection> = all) -> SwipeIndicator {
        guard card.width > 0, card.height > 0, let direction = direction(offset), active.contains(direction) else { return .none }
        let travelled = direction.isVertical
            ? abs(offset.height) / (card.height * verticalFraction)
            : abs(offset.width) / (card.width * horizontalFraction)
        return SwipeIndicator(direction: direction, progress: min(1, travelled))
    }

    /// Direction on release, or nil to spring back. Commits past the distance threshold, or when flung in the same
    /// direction it was dragged, so flicking back towards the centre cancels.
    public static func decide(
        offset: CGSize, velocity: CGSize, card: CGSize, minimumFling: CGFloat = minimumFling, active: Set<SwipeDirection> = all
    ) -> SwipeDirection? {
        guard card.width > 0, card.height > 0 else { return nil }
        let small = abs(offset.width) < card.width * slopFraction && abs(offset.height) < card.height * slopFraction
        guard let direction = direction(small ? velocity : offset), active.contains(direction) else { return nil }
        let sign: CGFloat = direction == .left || direction == .up ? -1 : 1
        let travel = (direction.isVertical ? offset.height : offset.width) * sign
        let speed = (direction.isVertical ? velocity.height : velocity.width) * sign
        let limit = direction.isVertical ? card.height * verticalFraction : card.width * horizontalFraction
        return travel >= limit || (speed >= minimumFling && travel >= 0) ? direction : nil
    }
}
