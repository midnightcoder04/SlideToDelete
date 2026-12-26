import XCTest

/// The library holds an exact copy, a burst, a blurry, a dark and a screenshot picture.
extension SwipeFlowTests {
    @MainActor func openCleanup() {
        app.launch()
        app.buttons["Tools"].firstMatch.tap()
        app.buttons["cleanup"].firstMatch.tap()
        XCTAssertTrue(app.buttons["cleanup-duplicates"].waitForExistence(timeout: 15))
        let found = expectation(for: NSPredicate { _, _ in MainActor.assumeIsolated { !self.app.buttons["cleanup-duplicates"].label.contains("Nothing") && !self.app.progressIndicators.firstMatch.exists } }, evaluatedWith: nil)
        wait(for: [found], timeout: 60)
    }

    @MainActor func testCleanupFindsAndLists() {
        openCleanup()
        shot("cleanup")
        for (key, name) in [("blurry", "cleanup-blurry"), ("dark", "cleanup-dark")] {
            app.buttons["cleanup-\(key)"].tap()
            XCTAssertTrue(app.buttons["pick"].firstMatch.waitForExistence(timeout: 5), key)
            shot(name)
            app.navigationBars.buttons.firstMatch.tap()
        }
        app.buttons["cleanup-duplicates"].tap()
        XCTAssertTrue(app.buttons["pick"].firstMatch.waitForExistence(timeout: 5))
        shot("cleanup-duplicates")
        let count = app.buttons["stagePicked"].label.split(separator: " ").first { Int($0) != nil } ?? "?"
        app.buttons["stagePicked"].tap()
        XCTAssertTrue(app.staticTexts["Nothing to clean up here"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["reviewPill"].label.contains(count), app.buttons["reviewPill"].label)
    }

    @MainActor func testCompareSimilar() {
        openCleanup()
        app.buttons["cleanup-similar"].tap()
        XCTAssertTrue(app.buttons["compare"].firstMatch.waitForExistence(timeout: 5))
        shot("similar")
        app.buttons["compare"].firstMatch.tap()
        XCTAssertTrue(app.buttons["keepThis"].firstMatch.waitForExistence(timeout: 5))
        Thread.sleep(forTimeInterval: 1.5)
        shot("compare")
        app.buttons["keepThis"].firstMatch.tap()
        Thread.sleep(forTimeInterval: 0.8)
        app.buttons["keepThis"].firstMatch.tap()
        XCTAssertTrue(app.buttons["stagePicked"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["stagePicked"].label.contains("Add 2"), app.buttons["stagePicked"].label)
    }

    @MainActor func testCopyTextFromScreenshotDeck() {
        app.launchArguments += ["-swipe.tutorialSeen", "YES"]
        app.launch()
        app.buttons["Swipe"].firstMatch.tap()
        let deck = app.buttons["deck-screenshots"]
        XCTAssertTrue(deck.waitForExistence(timeout: 15))
        deck.tap()
        let copy = app.buttons["copyText"].firstMatch
        XCTAssertTrue(copy.waitForExistence(timeout: 10))
        shot("screenshot-card")
        copy.tap()
        let read = app.buttons["copyAll"].waitForExistence(timeout: 20)
        shot("text")
        XCTAssertTrue(read)
        XCTAssertTrue(app.staticTexts["482913"].exists || app.buttons["482913"].exists)
    }

    @MainActor func testBiggestDeckMarksWhereOriginalsAre() {
        openDeck("biggest_here")
        XCTAssertTrue(app.descendants(matching: .any)["topCard"].firstMatch.exists)
        Thread.sleep(forTimeInterval: 1)
        shot("biggest")
    }

    @MainActor func testQuickWinLeadsToReview() {
        app.launchArguments += ["-offerQuickWin"]
        app.launch()
        let offer = app.buttons["quickWin"].firstMatch
        XCTAssertTrue(offer.waitForExistence(timeout: 60))
        shot("quickwin-card")
        offer.tap()
        let confirm = app.buttons["quickWinReview"]
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        shot("quickwin")
        // Copies are ticked already; without any, tick a video.
        if !confirm.isEnabled { app.buttons["pick"].firstMatch.tap() }
        confirm.tap()
        XCTAssertTrue(app.buttons.matching(identifier: "reviewItem").firstMatch.waitForExistence(timeout: 10))
        shot("quickwin-review")
    }
}
