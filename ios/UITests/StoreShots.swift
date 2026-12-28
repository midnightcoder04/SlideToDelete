import XCTest

/// Takes the App Store screenshots. Only with TEST_RUNNER_STORE=1, on a simulator that holds the demo photos.
extension SwipeFlowTests {
    @MainActor func testStoreShots() throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["STORE"] == "1")
        app.launchArguments += ["-seedStats", "-swipe.tutorialSeen", "YES", "-quickWin.done", "YES"]
        app.launch()
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow Full Access"]
        let ask = app.buttons.matching(NSPredicate(format: "label CONTAINS 'photos'")).firstMatch
        if !app.buttons["Swipe"].firstMatch.waitForExistence(timeout: 5), ask.exists { ask.tap() }
        if allow.waitForExistence(timeout: 5) { allow.tap() }
        XCTAssertTrue(app.buttons["Swipe"].firstMatch.waitForExistence(timeout: 20))
        XCTAssertTrue(app.descendants(matching: .any)["similarCard"].firstMatch.waitForExistence(timeout: 90))
        app.buttons["setGoal"].firstMatch.tap()
        app.buttons["goal-5"].tap()
        sleep(2)
        shot("home")

        app.buttons["Swipe"].firstMatch.tap()
        XCTAssertTrue(app.buttons["deck-all"].waitForExistence(timeout: 15))
        app.buttons["deck-all"].tap()
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        sleep(2)
        holdCard()
        for i in 0..<12 {
            if i % 3 == 1 { card.swipeRight(velocity: .fast) } else { card.swipeLeft(velocity: .fast) }
            usleep(500_000)
        }
        app.buttons["Back"].firstMatch.tap()
        sleep(2)
        shot("decks")
        for _ in 0..<3 where !app.buttons["deck-month:2026-11"].isHittable { app.swipeUp() }
        sleep(1)
        shot("months")
        app.descendants(matching: .any)["reviewPill"].firstMatch.tap()
        sleep(2)
        shot("review")
        app.buttons["Close"].firstMatch.tap()

        // Scrolling up brings the full tab bar back.
        app.swipeDown(); app.swipeDown()
        app.buttons["Tools"].firstMatch.tap()
        app.buttons["cleanup"].firstMatch.tap()
        sleep(1)
        shot("cleanup")
        app.staticTexts["Similar photos"].firstMatch.tap()
        sleep(3)
        shot("similar")
        app.navigationBars.buttons.firstMatch.tap()
        sleep(1)
        app.navigationBars.buttons.firstMatch.tap()
        app.buttons["saveSpace"].firstMatch.tap()
        sleep(2)
        shot("space")
        app.navigationBars.buttons.firstMatch.tap()
        let stats = app.buttons["stats"]
        for _ in 0..<4 where !(stats.exists && stats.isHittable) { app.swipeUp() }
        stats.tap()
        sleep(2)
        shot("stats")
    }

    /// Only the first picture: a card held on its way to the left.
    @MainActor func testStoreCard() throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["STORE"] == "1")
        openDeck("all")
        sleep(2)
        holdCard()
    }

    /// Pictures of the held card are taken from outside while it is held.
    @MainActor private func holdCard() {
        let centre = card.coordinate(withNormalizedOffset: CGVector(dx: 0.55, dy: 0.6))
        let width = card.frame.width
        centre.press(forDuration: 0.05, thenDragTo: centre.withOffset(CGVector(dx: -width * 0.3, dy: 0)), withVelocity: .slow, thenHoldForDuration: 6)
        sleep(1)
    }
}
