import XCTest

/// Needs a wasteful video and JPEGs over 1 MB in the library. Copies stay in the simulator; no original is deleted.
extension SwipeFlowTests {
    @MainActor private func openSaveSpace() {
        app.launch()
        app.buttons["Tools"].firstMatch.tap()
        app.buttons["saveSpace"].firstMatch.tap()
        XCTAssertTrue(app.buttons["shrink-photo"].waitForExistence(timeout: 10))
    }

    @MainActor private func waitForResult(_ seconds: TimeInterval) {
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Copy checked'")).firstMatch.waitForExistence(timeout: seconds))
    }

    @MainActor private func shrinkFirst(_ kind: String, wait: TimeInterval) {
        openSaveSpace()
        let row = app.buttons["shrink-\(kind)"]
        let ready = expectation(for: NSPredicate { _, _ in MainActor.assumeIsolated { row.isEnabled } }, evaluatedWith: nil)
        self.wait(for: [ready], timeout: 30)
        shot("space")
        row.tap()
        XCTAssertTrue(app.buttons["pick"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["pick"].firstMatch.tap()
        shot("space-\(kind)")
        app.buttons["startShrink"].tap()
        Thread.sleep(forTimeInterval: 1.2)
        shot("space-working")
        waitForResult(wait)
        shot("space-done-\(kind)")
        app.buttons["shrinkWaiting"].tap()
        XCTAssertTrue(app.buttons["reviewItem"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(app.buttons.matching(identifier: "reviewItem").count, 1)
    }

    @MainActor func testShrinkPhotoListsItsOriginal() { shrinkFirst("photo", wait: 40) }

    @MainActor func testShrinkVideoListsItsOriginal() { shrinkFirst("video", wait: 90) }

    @MainActor func testShortenKeepsTheOriginal() {
        openSaveSpace()
        app.buttons["shrink-trim"].tap()
        XCTAssertTrue(app.buttons["pick"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["pick"].firstMatch.tap()
        let end = app.otherElements["trimEnd"].firstMatch
        XCTAssertTrue(end.waitForExistence(timeout: 10))
        end.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1, thenDragTo: end.coordinate(withNormalizedOffset: CGVector(dx: -6, dy: 0.5)))
        Thread.sleep(forTimeInterval: 0.6)
        shot("trim")
        app.buttons["saveTrim"].tap()
        XCTAssertTrue(app.buttons["pick"].firstMatch.waitForExistence(timeout: 5))
        app.navigationBars.buttons.firstMatch.tap()
        waitForResult(40)
        shot("trim-done")
        XCTAssertFalse(app.buttons["reviewPill"].exists)
    }

    @MainActor func testSwipeToShrinkWaitsForTheDeckToClose() {
        app.launchArguments += ["-swipe.tutorialSeen", "YES", "-swipe.actions", "left=delete,up=later,down=shrink,right=keep"]
        openDeck("largest", skipTutorial: true)
        card.swipeDown(velocity: .fast)
        XCTAssertTrue(app.buttons["Undo"].firstMatch.waitForExistence(timeout: 3))
        Thread.sleep(forTimeInterval: 1)
        XCTAssertFalse(app.buttons["reviewButton"].exists)
        app.buttons["Close"].firstMatch.tap()
        let pill = app.buttons["reviewPill"]
        XCTAssertTrue(pill.waitForExistence(timeout: 90))
        XCTAssertTrue(pill.label.contains("1"), pill.label)
    }
}
