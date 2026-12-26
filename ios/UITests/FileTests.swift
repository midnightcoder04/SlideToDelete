import XCTest

extension SwipeFlowTests {
    @MainActor func testCopyToDriveThenDeleteList() {
        app.launchArguments += ["-testFolder"]
        app.launch()
        app.buttons["Tools"].firstMatch.tap()
        app.buttons["copyToDrive"].firstMatch.tap()
        let pick = app.buttons["pickDrive"]
        let ready = expectation(for: NSPredicate { _, _ in MainActor.assumeIsolated { pick.exists && pick.isEnabled } }, evaluatedWith: nil)
        wait(for: [ready], timeout: 20)
        shot("copy")
        pick.tap()
        let stage = app.buttons["stageCopied"]
        XCTAssertTrue(stage.waitForExistence(timeout: 90))
        shot("copy-done")
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'could not be copied'")).firstMatch.exists)
        stage.tap()
        XCTAssertTrue(app.buttons["reviewItem"].firstMatch.waitForExistence(timeout: 10))
    }

    @MainActor func testFolderKeepsOneCopy() {
        app.launchArguments += ["-testFolder"]
        app.launch()
        app.buttons["Tools"].firstMatch.tap()
        app.buttons["cleanFolder"].firstMatch.tap()
        app.buttons["pickFolder"].tap()
        XCTAssertTrue(app.buttons["tickCopies"].waitForExistence(timeout: 30))
        app.buttons["tickCopies"].tap()
        shot("files")
        let copies = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'file-Report'"))
        XCTAssertEqual(copies.count, 2)
        for i in 0..<2 { copies.element(boundBy: i).tap() }
        XCTAssertEqual((0..<2).filter { copies.element(boundBy: $0).value as? String == "Ticked" }.count, 1)
        app.buttons["deleteFiles"].tap()
        app.buttons["Delete"].firstMatch.tap()
        XCTAssertTrue(app.buttons["file-Backup.zip"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["tickCopies"].waitForNonExistence(timeout: 5))
    }
}
