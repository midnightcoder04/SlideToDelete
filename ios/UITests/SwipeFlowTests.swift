import XCTest

/// Runs on a simulator whose library holds a few test photos and videos. Deletes one of them for real.
final class SwipeFlowTests: XCTestCase {
    @MainActor lazy var app: XCUIApplication = {
        let app = XCUIApplication()
        app.launchArguments = ["-resetForTests"]
        return app
    }()

    override func setUp() { continueAfterFailure = false }

    @MainActor func openDeck(_ key: String, skipTutorial: Bool = true) {
        app.launchArguments += skipTutorial ? ["-swipe.tutorialSeen", "YES"] : []
        app.launch()
        app.buttons["Swipe"].firstMatch.tap()
        let deck = app.buttons["deck-\(key)"]
        XCTAssertTrue(deck.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'left'")).firstMatch.waitForExistence(timeout: 15))
        deck.tap()
        XCTAssertTrue(card.waitForExistence(timeout: 10))
    }

    @MainActor var card: XCUIElement { app.descendants(matching: .any)["topCard"].firstMatch }

    @MainActor var left: Int {
        Int(app.staticTexts["remaining"].label.filter(\.isNumber)) ?? -1
    }

    @MainActor func waitFor(_ expected: Int, line: UInt = #line) {
        let done = expectation(for: NSPredicate { _, _ in MainActor.assumeIsolated { self.left == expected } }, evaluatedWith: nil)
        XCTAssertEqual(XCTWaiter().wait(for: [done], timeout: 5), .completed, "\(left) left, expected \(expected)", line: line)
    }

    @MainActor func shot(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    @MainActor func testSwipesUndoAndFullScreen() {
        openDeck("all")
        let start = left
        shot("card")
        card.swipeLeft(velocity: .fast)
        waitFor(start - 1)
        card.swipeRight(velocity: .fast)
        waitFor(start - 2)
        card.swipeUp(velocity: .fast)
        waitFor(start - 3)
        XCTAssertTrue(app.buttons["reviewButton"].label.contains("1"))

        // A short, slow drag springs back.
        let centre = card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        centre.press(forDuration: 0.05, thenDragTo: centre.withOffset(CGVector(dx: 50, dy: 0)), withVelocity: .slow, thenHoldForDuration: 0.3)
        waitFor(start - 3)
        XCTAssertFalse(app.buttons["action-keep"].exists)

        for i in 1...3 {
            app.buttons["Undo"].firstMatch.tap()
            waitFor(start - 3 + i)
        }
        XCTAssertFalse(app.buttons["reviewButton"].exists)
        XCTAssertFalse(app.buttons["Undo"].firstMatch.isEnabled)

        card.tap()
        XCTAssertTrue(app.staticTexts["remaining"].waitForNonExistence(timeout: 3))
        shot("fullscreen")
        card.swipeLeft(velocity: .fast)
        XCTAssertTrue(app.buttons["Undo"].firstMatch.waitForExistence(timeout: 2))
        card.swipeRight(velocity: .fast)
        sleep(1)
        // The two-finger tap has to be tried by hand: XCTest (Xcode 27.3) cannot place one here.
        app.buttons["Undo"].firstMatch.tap()
        sleep(1)
        card.doubleTap()
        XCTAssertTrue(app.staticTexts["remaining"].waitForExistence(timeout: 3))
        waitFor(start - 1)
        card.tap()
        let back = app.buttons["leaveFullScreen"]
        XCTAssertTrue(back.waitForExistence(timeout: 3))
        back.tap()
        XCTAssertTrue(app.staticTexts["remaining"].waitForExistence(timeout: 3))
        waitFor(start - 1)
        app.buttons["Undo"].firstMatch.tap()
        waitFor(start)
    }

    @MainActor func testSwipeDownSharesAndKeepsTheCard() {
        openDeck("all")
        let start = left
        card.swipeDown(velocity: .fast)
        XCTAssertTrue(app.otherElements["ActivityListView"].waitForExistence(timeout: 15))
        shot("share")
        XCTAssertEqual(left, start)
    }

    @MainActor func testTutorialRecordsNothing() {
        openDeck("all", skipTutorial: false)
        XCTAssertTrue(app.staticTexts["Step 1 of 3"].waitForExistence(timeout: 5))
        shot("tutorial")
        let start = left
        card.swipeRight(velocity: .fast)
        XCTAssertTrue(app.staticTexts["Step 1 of 3"].exists)
        card.swipeLeft(velocity: .fast)
        XCTAssertTrue(app.staticTexts["Step 2 of 3"].waitForExistence(timeout: 3))
        card.swipeRight(velocity: .fast)
        XCTAssertTrue(app.staticTexts["Step 3 of 3"].waitForExistence(timeout: 3))
        app.buttons["Start swiping"].tap()
        XCTAssertEqual(left, start)
        XCTAssertFalse(app.buttons["reviewButton"].exists)
    }

    @MainActor func testReviewCancelKeepsAndConfirmDeletesOnlyTicked() {
        openDeck("all")
        let start = left
        for i in 1...3 {
            card.swipeLeft(velocity: .fast)
            waitFor(start - i)
        }
        app.buttons["reviewButton"].tap()
        let items = app.buttons.matching(identifier: "reviewItem")
        XCTAssertTrue(items.firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(items.count, 3)
        items.element(boundBy: 0).tap()
        XCTAssertEqual(items.element(boundBy: 0).value as? String, "Will be kept")
        shot("review")

        // Cancel in iOS's own question: nothing is deleted, two stay listed.
        let system = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        app.buttons["reviewConfirm"].tap()
        let refuse = system.buttons["Don’t Allow"].firstMatch
        XCTAssertTrue(refuse.waitForExistence(timeout: 10))
        refuse.tap()
        XCTAssertTrue(app.buttons["reviewConfirm"].waitForExistence(timeout: 5))
        XCTAssertEqual(items.count, 2)

        items.element(boundBy: 1).tap()
        app.buttons["reviewConfirm"].tap()
        let confirm = system.buttons["Delete"].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 10))
        shot("system-question")
        confirm.tap()
        XCTAssertTrue(app.staticTexts["1 moved to Recently Deleted"].waitForExistence(timeout: 10))
        shot("done")
        app.buttons["Done"].firstMatch.tap()
        XCTAssertTrue(app.buttons["reviewButton"].waitForNonExistence(timeout: 5))
        XCTAssertEqual(left, start - 3)
    }

    /// Starting over with an empty database reads everything back from Photos, which shows what really changed there.
    @MainActor func testFavouriteReachesPhotosAndUndoTakesItBack() {
        app.launchArguments += ["-swipe.actions", "left=delete,up=later,down=favorite,right=keep"]
        openDeck("all")
        let start = left
        card.swipeDown(velocity: .fast)
        waitFor(start - 1)
        sleep(2)
        openDeck("all")
        waitFor(start - 1) // a favourite is protected, so it is in no deck

        app.terminate()
        app.launchArguments.append(contentsOf: ["-protect.favorites", "YES"])
        openDeck("all")
        card.swipeDown(velocity: .fast)
        waitFor(start - 2)
        app.buttons["Undo"].firstMatch.tap()
        waitFor(start - 1)
        sleep(2)
        openDeck("all")
        waitFor(start - 1)
    }

    @MainActor func testAlbumSwipeAsksOnceThenAdds() {
        app.launchArguments += ["-swipe.actions", "left=delete,up=album,down=share,right=keep"]
        openDeck("all")
        let start = left
        card.swipeUp(velocity: .fast)
        XCTAssertTrue(app.buttons["New album"].waitForExistence(timeout: 5))
        XCTAssertEqual(left, start)
        app.buttons["New album"].tap()
        app.textFields["Album name"].typeText("Test album")
        app.buttons["Create"].tap()
        XCTAssertTrue(app.buttons["New album"].waitForNonExistence(timeout: 10))
        card.swipeUp(velocity: .fast)
        waitFor(start - 1)
        sleep(2)
        XCTAssertFalse(app.alerts.firstMatch.exists)
    }

    @MainActor func testDecideLaterHasADeckOfItsOwn() {
        openDeck("all")
        let start = left
        card.swipeUp(velocity: .fast)
        waitFor(start - 1)
        card.swipeUp(velocity: .fast)
        waitFor(start - 2)
        app.buttons["Back"].firstMatch.tap()
        let pile = app.buttons["deck-later"]
        XCTAssertTrue(pile.waitForExistence(timeout: 5))
        sleep(1)
        shot("later-decks")
        pile.tap()
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        XCTAssertEqual(left, 2)
        card.swipeRight(velocity: .fast)
        waitFor(1)
        card.swipeUp(velocity: .fast)
        XCTAssertTrue(app.buttons["Back to decks"].waitForExistence(timeout: 5))
        shot("later-finished")
        app.buttons["Back to decks"].tap()
        // Opened again, it offers what was put off a second time.
        XCTAssertTrue(pile.waitForExistence(timeout: 5))
        pile.tap()
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        XCTAssertEqual(left, 1)
    }

    @MainActor func testSwipePadInTools() {
        app.launch()
        app.buttons["Tools"].firstMatch.tap()
        app.buttons["Swipe actions"].firstMatch.tap()
        let up = app.descendants(matching: .any)["pad-up"].firstMatch
        XCTAssertTrue(up.waitForExistence(timeout: 5))
        shot("pad")
        let instead = app.switches["favoriteInstead"].firstMatch
        instead.switches.firstMatch.tap()
        XCTAssertEqual(up.value as? String, "Add to Favourites")
        shot("pad-favourite")
        app.descendants(matching: .any)["pad-down"].firstMatch.tap()
        app.buttons["Delete"].firstMatch.tap()
        sleep(1)
        shot("pad-delete")
        XCTAssertEqual(app.descendants(matching: .any)["pad-left"].firstMatch.value as? String, "Delete")
        app.buttons["Reset to defaults"].tap()
        XCTAssertEqual(up.value as? String, "Decide later")
    }

    @MainActor func testScreens() {
        openDeck("all")
        shot("s-deck")
        card.swipeLeft(velocity: .fast)
        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(2)
        shot("s-landscape")
        XCUIDevice.shared.orientation = .portrait
        sleep(1)
        app.buttons["Back"].firstMatch.tap()
        XCTAssertTrue(app.buttons["deck-all"].waitForExistence(timeout: 5))
        sleep(1)
        shot("s-decks")
        app.buttons["Tools"].firstMatch.tap()
        sleep(1)
        shot("s-tools")
    }

    @MainActor func testVideoDeckPlays() {
        openDeck("videos")
        XCTAssertTrue(app.buttons["Turn on video sound"].waitForExistence(timeout: 5))
        sleep(2)
        shot("video")
        app.buttons["Turn on video sound"].tap()
        XCTAssertTrue(app.buttons["Mute videos"].exists)
    }
}
