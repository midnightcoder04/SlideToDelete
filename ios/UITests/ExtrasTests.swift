import XCTest

/// Stats, reminders, links from outside, and the widgets on a real Home Screen.
extension SwipeFlowTests {
    @MainActor private var springboard: XCUIApplication { XCUIApplication(bundleIdentifier: "com.apple.springboard") }

    @MainActor func testStats() {
        app.launchArguments += ["-seedStats"]
        app.launch()
        let link = app.buttons["homeStats"]
        for _ in 0..<6 where !(link.exists && link.isHittable) { app.swipeUp() }
        link.tap()
        XCTAssertTrue(app.staticTexts["statsTotal"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["statsShare"].waitForExistence(timeout: 5))
        shot("stats")
        app.buttons["statsShare"].tap()
        sleep(3)
        shot("stats-share")
    }

    @MainActor func testReminders() {
        app.launch()
        app.buttons["Tools"].firstMatch.tap()
        let entry = app.buttons["reminders"]
        for _ in 0..<5 where !(entry.exists && entry.isHittable) { app.swipeUp() }
        shot("tools")
        entry.tap()
        app.switches["remindWeekly"].switches.firstMatch.tap()
        let allow = springboard.buttons["Allow"]
        if allow.waitForExistence(timeout: 4) { allow.tap() }
        app.switches["remindMonthly"].switches.firstMatch.tap()
        app.switches["remindLow"].switches.firstMatch.tap()
        XCTAssertTrue(app.staticTexts["When less is free than"].waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["Open Settings"].exists)
        shot("reminders")
        app.terminate()
        app.launchArguments.removeAll { $0 == "-resetForTests" }
        app.launch()
        app.buttons["Tools"].firstMatch.tap()
        for _ in 0..<5 where !(entry.exists && entry.isHittable) { app.swipeUp() }
        entry.tap()
        XCTAssertEqual(app.switches["remindWeekly"].value as? String, "1")
    }

    @MainActor func testLinkOpensReviewOverADeck() {
        app.launchArguments += ["-openLater", "slidetodelete://open/review", "-openLaterAfter", "20", "-swipe.buttons", "YES"]
        openDeck("all")
        app.buttons["action-delete"].firstMatch.tap()
        XCTAssertTrue(app.buttons["reviewConfirm"].waitForExistence(timeout: 30))
        sleep(1)
        shot("link-review")
        app.buttons["Close"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Swipe"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(card.exists)
    }

    @MainActor func testLinkOpensARoundOverASheet() {
        app.launchArguments += ["-swipe.tutorialSeen", "YES", "-openLater", "slidetodelete://open/round"]
        app.launch()
        app.buttons["setGoal"].firstMatch.tap()
        XCTAssertTrue(app.buttons["goal-5"].waitForExistence(timeout: 5))
        XCTAssertTrue(card.waitForExistence(timeout: 20))
        XCTAssertTrue(app.staticTexts["Quick round"].exists)
        app.buttons["Back"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Swipe"].firstMatch.waitForExistence(timeout: 5))
    }

    @MainActor func testLinkOpensCleanupOnAColdStart() {
        app.open(URL(string: "slidetodelete://open/cleanup")!)
        XCTAssertTrue(app.navigationBars["Clean up"].waitForExistence(timeout: 15))
        shot("link-cleanup")
    }

    /// Adds the widgets to the simulator's Home Screen and taps one. They stay there, so it only runs with
    /// TEST_RUNNER_WIDGETS=1.
    @MainActor func testWidgets() throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["WIDGETS"] == "1")
        app.launchArguments += ["-seedStats", "-swipe.tutorialSeen", "YES"]
        app.launch()
        app.buttons["setGoal"].firstMatch.tap()
        app.buttons["goal-5"].tap()
        sleep(8)
        XCUIDevice.shared.press(.home)
        sleep(1)
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72)).press(forDuration: 2)
        for page in [0, 1, 3, 4] { addWidget(page) }
        XCUIDevice.shared.press(.home)
        sleep(3)
        shot("widgets")
        let widget = springboard.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'from earlier years'")).firstMatch
        XCTAssertTrue(widget.waitForExistence(timeout: 5))
        widget.tap()
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["On this day"].exists)
    }

    @MainActor private func addWidget(_ page: Int) {
        let edit = springboard.buttons["Edit"].firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 5))
        edit.tap()
        springboard.buttons["Add Widget"].firstMatch.tap()
        let search = springboard.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 8))
        search.tap()
        search.typeText("SlideToDelete")
        let result = springboard.cells["SlideToDelete Test"].firstMatch
        XCTAssertTrue(result.waitForExistence(timeout: 8))
        result.tap()
        sleep(2)
        for _ in 0..<page {
            springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)).press(forDuration: 0.02, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)), withVelocity: .fast, thenHoldForDuration: 0)
            sleep(1)
        }
        shot("gallery-\(page)")
        springboard.buttons.matching(NSPredicate(format: "label CONTAINS 'Add Widget'")).allElementsBoundByIndex.last?.tap()
        sleep(2)
    }
}
