/// One step of the first-run tutorial: one horizontal direction, or both vertical ones together. Nothing is recorded.
public struct TutorialStep: Equatable, Sendable {
    public struct Move: Equatable, Sendable {
        public let direction: SwipeDirection
        public let action: SwipeAction
    }

    /// Empty only when no direction does anything: just the closing message.
    public let moves: [Move]

    public func asks(for direction: SwipeDirection) -> Bool { moves.contains { $0.direction == direction } }
}

public enum SwipeTutorial {
    /// Left, right, then the vertical directions as one step; directions that do nothing are left out.
    public static func steps(for map: SwipeActionMap) -> [TutorialStep] {
        func moves(_ directions: [SwipeDirection]) -> [TutorialStep.Move] {
            directions.compactMap { d in map.action(for: d).map { .init(direction: d, action: $0) } }
        }
        let steps = [moves([.left]), moves([.right]), moves([.up, .down])].filter { !$0.isEmpty }.map(TutorialStep.init)
        return steps.isEmpty ? [TutorialStep(moves: [])] : steps
    }

    /// The next step if the swipe was the one asked for. The last step stays so its message can be read.
    public static func index(after swiped: SwipeDirection, in steps: [TutorialStep], at index: Int) -> Int {
        guard steps.indices.contains(index), steps[index].asks(for: swiped) else { return index }
        return min(index + 1, steps.count - 1)
    }
}
