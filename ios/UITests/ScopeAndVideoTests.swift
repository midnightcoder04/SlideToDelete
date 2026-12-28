import XCTest

extension SwipeFlowTests {
    /// Needs an album; "testAlbumSwipeAsksOnceThenAdds" leaves one behind.
    @MainActor func testChoosingAlbumsLimitsTheApp() {
        app.launchArguments += ["-swipe.tutorialSeen", "YES"]
        openBrowse()
        let title = app.buttons["albumScope"]
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        XCTAssertTrue(title.label.contains("All photos"), title.label)
        shot("scope-title")
        title.tap()
        let album = app.buttons["scope-Test album"].firstMatch
        XCTAssertTrue(album.waitForExistence(timeout: 10))
        shot("scope-sheet")
        album.tap()
        XCTAssertTrue(album.isSelected)
        XCTAssertFalse(app.buttons["scope-all"].isSelected)
        app.buttons["scopeDone"].tap()
        let limited = NSPredicate(format: "label CONTAINS '1 album' AND label CONTAINS '1 item'")
        XCTAssertEqual(XCTWaiter().wait(for: [expectation(for: limited, evaluatedWith: title)], timeout: 10), .completed, title.label)
        shot("scope-limited")

        // The deck follows.
        app.buttons["Swipe"].firstMatch.tap()
        app.buttons["deck-all"].tap()
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        waitFor(1)
        app.buttons["Back"].firstMatch.tap()

        app.buttons["Browse"].firstMatch.tap()
        title.tap()
        XCTAssertTrue(album.waitForExistence(timeout: 10))
        album.tap()
        XCTAssertTrue(app.buttons["scope-all"].isSelected)
        app.buttons["scopeDone"].tap()
        XCTAssertEqual(XCTWaiter().wait(for: [expectation(for: NSPredicate(format: "label CONTAINS 'All photos' AND NOT label CONTAINS ' 1 item'"), evaluatedWith: title)], timeout: 10), .completed, title.label)
        XCTAssertGreaterThan(gridCells.count, 1)
    }

    @MainActor func testVideoLineAndHold() {
        openDeck("videos")
        let start = left
        let line = app.descendants(matching: .any)["videoLine"].firstMatch
        XCTAssertTrue(line.waitForExistence(timeout: 10))
        shot("line")
        let from = line.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.5))
        from.press(forDuration: 0.1, thenDragTo: line.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5)), withVelocity: .default, thenHoldForDuration: 0.5)
        shot("line-after")
        waitFor(start)
        card.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.5)).press(forDuration: 1.5)
        card.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5)).press(forDuration: 1.5)
        // Letting go is not a tap.
        XCTAssertFalse(app.buttons["leaveFullScreen"].waitForExistence(timeout: 1))
        waitFor(start)
        XCTAssertTrue(line.waitForExistence(timeout: 3))
        card.tap()
        XCTAssertTrue(app.buttons["leaveFullScreen"].waitForExistence(timeout: 3))
        XCTAssertTrue(line.exists)
        shot("line-full")
    }

    @MainActor func testEdgeSwipeGoesBackOneStep() {
        openDeck("all")
        let start = left
        card.tap()
        XCTAssertTrue(app.buttons["leaveFullScreen"].waitForExistence(timeout: 3))
        swipeFromEdge()
        XCTAssertTrue(app.staticTexts["remaining"].waitForExistence(timeout: 3))
        waitFor(start)
        swipeFromEdge()
        XCTAssertTrue(app.buttons["deck-all"].waitForExistence(timeout: 5))
        XCTAssertTrue(card.waitForNonExistence(timeout: 3))
    }

    @MainActor private func swipeFromEdge() {
        let edge = app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0.5)).withOffset(CGVector(dx: 1, dy: 0))
        edge.press(forDuration: 0.05, thenDragTo: edge.withOffset(CGVector(dx: 260, dy: 0)))
    }
}
