import XCTest

/// The deck lists, rounds, Home and the first start.
extension SwipeFlowTests {
    @MainActor func openSwipeTab() {
        app.launchArguments += ["-swipe.tutorialSeen", "YES", "-swipe.buttons", "YES"]
        app.launch()
        app.buttons["Swipe"].firstMatch.tap()
        XCTAssertTrue(app.buttons["quickRound"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["deck-all"].waitForExistence(timeout: 15))
    }

    @MainActor func testRoundEndsWithARecapAndAnotherRound() {
        openSwipeTab()
        app.buttons["quickRound"].tap()
        app.buttons["10 items"].tap()
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        waitFor(10)
        for i in 0..<10 {
            app.buttons[i % 3 == 0 ? "action-delete" : "action-keep"].firstMatch.tap()
            if i < 9 { waitFor(9 - i) }
        }
        XCTAssertTrue(app.staticTexts["All sorted"].waitForExistence(timeout: 5))
        shot("finished")
        XCTAssertTrue(app.staticTexts["6, kept"].exists || app.descendants(matching: .any)["6, kept"].exists)
        app.buttons["Undo last swipe"].tap()
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        app.buttons["action-keep"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Another round of 10"].waitForExistence(timeout: 5))
        app.buttons["Another round of 10"].tap()
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        card.swipeRight(velocity: .fast)
        app.buttons["Back"].tap()
        XCTAssertTrue(app.staticTexts["Continue where you left off"].waitForExistence(timeout: 5) || app.buttons.matching(NSPredicate(format: "label CONTAINS 'Continue where'")).firstMatch.exists)
        shot("decks-continue")
    }

    @MainActor func testMonthsSearchAndSort() {
        app.launchArguments += ["-swipe.buttons", "YES"]
        openSwipeTab()
        shot("decks")
        app.swipeUp()
        shot("decks-months")
        app.swipeDown(); app.swipeDown()
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        search.tap()
        search.typeText("2025 august")
        let august = app.buttons["deck-month:2025-08"]
        XCTAssertTrue(august.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["deck-all"].exists)
        shot("decks-search")
        august.tap()
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        // The delete tests remove pictures for good, so the month does not always hold the same number.
        let start = left
        XCTAssertGreaterThan(start, 0)
        XCTAssertTrue(app.staticTexts["August 2025"].exists)
        for i in (0..<start).reversed() {
            app.buttons["action-keep"].firstMatch.tap()
            if i > 0 { waitFor(i) }
        }
        XCTAssertTrue(app.buttons["Back to decks"].waitForExistence(timeout: 5))
        app.buttons["Back to decks"].tap()
        XCTAssertTrue(august.waitForExistence(timeout: 5))
        XCTAssertEqual(august.value as? String, "All sorted")
    }

    @MainActor func testHomeOnThisDayAndGoal() {
        app.launch()
        XCTAssertTrue(app.staticTexts["On this day"].waitForExistence(timeout: 15) || app.buttons.matching(NSPredicate(format: "label CONTAINS 'On this day'")).firstMatch.waitForExistence(timeout: 5))
        shot("home")
        app.swipeUp()
        app.buttons["setGoal"].tap()
        XCTAssertTrue(app.buttons["goal-5"].waitForExistence(timeout: 5))
        shot("goal-sheet")
        app.buttons["goal-5"].tap()
        XCTAssertTrue(app.staticTexts["Goal: clear 5 GB"].waitForExistence(timeout: 5))
        shot("home-goal")
    }

    @MainActor func testIntro() {
        app.launchArguments += ["-showIntro"]
        app.launch()
        XCTAssertTrue(app.buttons["welcomeNext"].waitForExistence(timeout: 10))
        shot("intro1")
        app.buttons["welcomeNext"].tap()
        XCTAssertTrue(app.staticTexts["Make the swipes yours"].waitForExistence(timeout: 5))
        Thread.sleep(forTimeInterval: 0.8)
        shot("intro-pad")
        let up = app.descendants(matching: .any)["pad-up"].firstMatch
        XCTAssertEqual(up.value as? String, "Decide later")
        up.tap()
        app.buttons["Delete"].firstMatch.tap()
        let changed = expectation(for: NSPredicate(format: "value == 'Delete'"), evaluatedWith: up)
        wait(for: [changed], timeout: 5)
        Thread.sleep(forTimeInterval: 0.6)
        shot("intro-pad-play")
        app.buttons["welcomeNext"].tap()
        XCTAssertTrue(app.staticTexts["Nothing goes without your say"].waitForExistence(timeout: 5))
        Thread.sleep(forTimeInterval: 0.8)
        shot("intro2")
        app.buttons["welcomeNext"].tap()
        XCTAssertTrue(app.buttons["Continue"].waitForExistence(timeout: 5))
        Thread.sleep(forTimeInterval: 0.8)
        shot("intro3")
        XCTAssertTrue(app.buttons["welcomeAlbums"].exists)
        app.buttons["Back"].tap()
        XCTAssertTrue(app.staticTexts["Nothing goes without your say"].waitForExistence(timeout: 5))
    }
}
