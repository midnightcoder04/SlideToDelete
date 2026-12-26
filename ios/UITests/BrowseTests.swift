import XCTest

extension SwipeFlowTests {
    @MainActor var gridCells: XCUIElementQuery { app.collectionViews["browseGrid"].cells.matching(NSPredicate(format: "label BEGINSWITH 'Photo' OR label BEGINSWITH 'Video'")) }
    @MainActor var freeCells: XCUIElementQuery { gridCells.matching(NSPredicate(format: "NOT label CONTAINS 'Protected'")) }

    @MainActor func openBrowse() {
        app.launch()
        app.buttons["Browse"].firstMatch.tap()
        XCTAssertTrue(gridCells.firstMatch.waitForExistence(timeout: 15))
    }

    @MainActor func testBrowseSelectDeleteUndo() {
        openBrowse()
        shot("browse")
        app.buttons["browseSelect"].tap()
        for i in 0..<3 { freeCells.element(boundBy: i).tap() }
        shot("browse-select")
        XCTAssertTrue(app.staticTexts["3 selected"].waitForExistence(timeout: 3))
        app.buttons["browseDelete"].tap()
        XCTAssertTrue(app.buttons["browseUndo"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["reviewPill"].waitForExistence(timeout: 5))
        shot("browse-toast")
        app.buttons["browseUndo"].tap()
        XCTAssertTrue(app.buttons["reviewPill"].waitForNonExistence(timeout: 5))
    }

    @MainActor func testViewerPagesAndLists() {
        openBrowse()
        freeCells.element(boundBy: 1).tap()
        let delete = app.buttons["viewerDelete"]
        XCTAssertTrue(delete.waitForExistence(timeout: 5))
        Thread.sleep(forTimeInterval: 1)
        shot("viewer")
        delete.tap()
        XCTAssertTrue(app.buttons["Take off the list"].waitForExistence(timeout: 5))
        // A favourite says "Protected" instead.
        for _ in 0..<5 {
            app.swipeLeft()
            if app.buttons["Delete"].waitForExistence(timeout: 2) { break }
        }
        XCTAssertTrue(app.buttons["Delete"].exists)
        app.buttons["More"].firstMatch.tap()
        app.buttons["Details"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Dimensions"].waitForExistence(timeout: 5))
        shot("viewer-info")
        app.swipeDown(velocity: .fast)
        app.buttons["Close"].firstMatch.tap()
        XCTAssertTrue(app.buttons["reviewPill"].waitForExistence(timeout: 5))
        shot("browse-after")
    }

    @MainActor func testFilterSaveAndSwipe() {
        openBrowse()
        let all = gridCells.count
        app.buttons["browseFilters"].tap()
        let video = app.buttons["kind-video"]
        XCTAssertTrue(video.waitForExistence(timeout: 5))
        video.tap()
        let show = app.buttons["filtersDone"]
        let counted = expectation(for: NSPredicate { _, _ in MainActor.assumeIsolated { (Int(show.label.filter(\.isNumber)) ?? 99) < 20 } }, evaluatedWith: nil)
        wait(for: [counted], timeout: 5)
        shot("filters")
        app.buttons["filtersDone"].tap()
        XCTAssertLessThan(gridCells.count, all)
        app.buttons["browseMore"].tap()
        shot("browse-menu")
        app.buttons["Save this filter"].tap()
        let field = app.alerts.textFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.typeText("My clips")
        app.alerts.buttons["Save"].tap()
        app.buttons["Swipe"].firstMatch.tap()
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label CONTAINS 'My clips'")).firstMatch.waitForExistence(timeout: 10) || scrollTo("My clips"))
        shot("saved-deck")
    }

    @MainActor func scrollTo(_ text: String) -> Bool {
        let target = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
        for _ in 0..<5 where !target.exists { app.swipeUp() }
        return target.exists
    }

    @MainActor func testProtectedAlbumIsRefused() {
        app.launch()
        app.buttons["Tools"].firstMatch.tap()
        app.buttons["Protected favourites and albums"].tap()
        let toggle = app.switches["protect-Test album"].firstMatch
        XCTAssertTrue(toggle.waitForExistence(timeout: 15))
        toggle.switches.firstMatch.tap()
        XCTAssertEqual(toggle.value as? String, "1")
        shot("protected")
        app.buttons["Browse"].firstMatch.tap()
        XCTAssertTrue(gridCells.firstMatch.waitForExistence(timeout: 10))
        let locked = gridCells.matching(NSPredicate(format: "label CONTAINS 'Protected'")).firstMatch
        XCTAssertTrue(locked.waitForExistence(timeout: 5))
        app.buttons["browseSelect"].tap()
        locked.tap()
        app.buttons["browseDelete"].tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'protected, left alone'")).firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["reviewPill"].exists)
    }
}
