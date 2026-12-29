import CoreGraphics
import Testing
@testable import SlideCore

struct SwipeThresholdTests {
    let card = CGSize(width: 1000, height: 1600)

    func decide(_ dx: CGFloat, _ dy: CGFloat, vx: CGFloat = 0, vy: CGFloat = 0, active: Set<SwipeDirection> = SwipeThreshold.all) -> SwipeDirection? {
        SwipeThreshold.decide(offset: CGSize(width: dx, height: dy), velocity: CGSize(width: vx, height: vy), card: card, minimumFling: 1500, active: active)
    }

    @Test func keepIsTheMiddleButton() {
        #expect(SwipeActionMap.standard.buttons == [nil, .left, .right, .up, .down])
        #expect(SwipeActionMap(decoding: "left=keep,right=delete,up=none,down=none").buttons == [nil, .left, .right])
        #expect(SwipeActionMap(decoding: "left=delete,right=share,up=none,down=none").buttons == [nil, .left, .right])
    }

    @Test func distancePastThresholdCommits() {
        #expect(decide(-360, 40) == .left)
        #expect(decide(360, -40) == .right)
        #expect(decide(30, -410) == .up)
        #expect(decide(30, 410) == .down)
    }

    @Test func shortDragSpringsBack() {
        for (x, y) in [(-340, 0), (340, 0), (0, -390), (0, 390), (0, 0)] { #expect(decide(CGFloat(x), CGFloat(y)) == nil) }
    }

    @Test func directionWithoutActionNeverCommits() {
        let active: Set<SwipeDirection> = [.left, .right, .up]
        #expect(decide(0, 900, active: active) == nil)
        #expect(decide(10, 300, vy: 5000, active: active) == nil)
        #expect(SwipeThreshold.indicator(offset: CGSize(width: 0, height: 900), card: card, active: active) == .none)
        #expect(decide(0, -900, active: active) == .up)
    }

    @Test func flingCommitsAndFlickBackCancels() {
        #expect(decide(-120, 0, vx: -2000) == .left)
        #expect(decide(0, 120, vy: 2000) == .down)
        #expect(decide(-200, 0, vx: 3000) == nil)
        #expect(decide(0, -200, vy: 3000) == nil)
        #expect(decide(-200, 0, vx: -1000) == nil)
    }

    @Test func tinyDragUsesVelocityDirection() {
        #expect(decide(5, 5, vx: 2500, vy: 100) == .right)
        #expect(decide(-2, -3, vx: 100, vy: -2500) == .up)
    }

    @Test func indicatorScalesWithDistance() {
        let half = SwipeThreshold.indicator(offset: CGSize(width: -175, height: 0), card: card)
        #expect(half.direction == .left && abs(half.progress - 0.5) < 0.001)
        #expect(SwipeThreshold.indicator(offset: CGSize(width: 800, height: 0), card: card).progress == 1)
    }

    @Test func unmeasuredCardNeverCommits() {
        #expect(SwipeThreshold.decide(offset: CGSize(width: -900, height: 0), velocity: CGSize(width: -9000, height: 0), card: .zero) == nil)
    }
}

struct SwipeActionMapTests {
    let standard = SwipeActionMap.standard

    @Test func defaults() {
        #expect(standard.encoded == "left=delete,up=later,down=share,right=keep")
        #expect(SwipeActionMap(decoding: nil) == standard)
        #expect(SwipeActionMap(decoding: " ") == standard)
    }

    @Test func severalDirectionsCanDoTheSame() {
        let map = standard.assigning(.delete, to: .down)
        #expect(map.encoded == "left=delete,up=later,down=delete,right=keep")
        #expect(SwipeActionMap(decoding: map.encoded) == map)
        // Buttons and undo use the first one.
        #expect(map.buttons == [nil, .left, .right, .up])
        #expect(map.distinct.map(\.direction) == [.left, .up, .right])
        #expect(map.direction(of: .delete as SwipeDecision) == .left)
        #expect(map.assigning(nil, to: .left).direction(of: .delete as SwipeAction) == .down)
    }

    @Test func favouritesCanTakeThePlaceOfLater() {
        #expect(standard.favoriteInsteadOfLater == false)
        let both = standard.assigning(.later, to: .down)
        let on = both.withFavoriteInsteadOfLater(true)
        #expect(on.encoded == "left=delete,up=favorite,down=favorite,right=keep")
        #expect(on.favoriteInsteadOfLater == true)
        #expect(on.withFavoriteInsteadOfLater(false) == both)
        #expect(standard.assigning(.favorite, to: .down).favoriteInsteadOfLater == nil)
        #expect(standard.assigning(nil, to: .up).favoriteInsteadOfLater == nil)
    }

    @Test func anySequenceRoundTrips() {
        var map = standard
        for _ in 0..<500 {
            let direction = SwipeDirection.allCases.randomElement()!
            let action = Bool.random() ? SwipeAction.allCases.randomElement() : nil
            let before = map
            map = map.assigning(action, to: direction)
            for d in SwipeDirection.allCases { #expect(map.action(for: d) == (d == direction ? action : before.action(for: d))) }
            #expect(SwipeActionMap(decoding: map.encoded) == map)
        }
    }

    @Test func damagedValuesAreRepaired() {
        let map = SwipeActionMap(decoding: "left=delete,right=delete,up=bogus,sideways=keep,down=shrink,left=keep,garbage")
        #expect(map.encoded == "left=delete,up=none,down=shrink,right=delete")
    }

    @Test func onlyShareStays() { #expect(SwipeAction.allCases.filter { !$0.advances } == [.share]) }

    @Test func tutorialHasOneToThreeSteps() {
        let steps = SwipeTutorial.steps(for: standard)
        #expect(steps.count == 3 && steps[2].asks(for: .up) && steps[2].asks(for: .down))
        #expect(SwipeTutorial.index(after: .right, in: steps, at: 0) == 0)
        #expect(SwipeTutorial.index(after: .left, in: steps, at: 0) == 1)
        #expect(SwipeTutorial.index(after: .down, in: steps, at: 2) == 2)
        let none = SwipeDirection.allCases.reduce(standard) { $0.assigning(nil, to: $1) }
        #expect(SwipeTutorial.steps(for: none).count == 1)
    }

    @Test func deckKeysRoundTrip() {
        for deck in DeckID.builtIns + [.later, .round, .onThisDay, .album(7), .month(year: 2024, month: 3)] { #expect(DeckID(key: deck.key) == deck) }
        for bad in ["", "album:", "month:2024-13", "month:24-01", "month:2024-1", "nope"] { #expect(DeckID(key: bad) == nil) }
    }
}
