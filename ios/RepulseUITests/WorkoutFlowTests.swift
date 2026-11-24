import XCTest

/// Walks through a push-up workout: start, end a set, rate it, rest with the 5-4-3-2-1 countdown,
/// the Live Activity, then ends it. Screenshots go to SCREENSHOT_DIR when set (for reviews).
final class WorkoutFlowTests: XCTestCase {
    private var shots: String? { ProcessInfo.processInfo.environment["SCREENSHOT_DIR"] }

    private func snap(_ name: String) {
        let shot = XCUIScreen.main.screenshot()
        add(XCTAttachment(screenshot: shot))
        if let dir = shots { try? shot.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png")) }
    }

    func testPushUpWorkout() throws {
        let app = XCUIApplication()
        addUIInterruptionMonitor(withDescription: "Alerts") { alert in
            for label in ["Allow", "Always Allow"] where alert.buttons[label].exists { alert.buttons[label].tap(); return true }
            return false
        }
        app.launch()
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        if springboard.buttons["Allow"].waitForExistence(timeout: 3) { springboard.buttons["Allow"].tap() }
        snap("1-choices")

        app.buttons["Start Push-ups"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Set 1 of 3 · Push-ups"].waitForExistence(timeout: 5))
        sleep(2)
        snap("2-live")

        app.buttons["Fewer reps"].tap()
        app.buttons["Fewer reps"].tap()
        XCTAssertTrue(app.buttons["End set · 8 reps"].exists)
        app.buttons["End set · 8 reps"].tap()
        XCTAssertTrue(app.staticTexts["How was that set?"].waitForExistence(timeout: 5))
        snap("3-rate")
        app.buttons["Easy"].tap()
        sleep(2)
        snap("4-rest")

        // Live Activity: the Dynamic Island on the home screen, then the lock-screen view in the notification list.
        XCUIDevice.shared.press(.home)
        sleep(2)
        snap("5-island")
        let start = springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.01))
        start.press(forDuration: 0.1, thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.6)))
        sleep(2)
        snap("6-lockscreen-activity")
        XCUIDevice.shared.press(.home)
        app.activate()

        // Wait for the last five seconds of the 30 s rest.
        let countdown = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Next set in' OR label == 'NEXT SET IN'")).firstMatch
        XCTAssertTrue(countdown.waitForExistence(timeout: 40))
        snap("7-countdown")
        XCTAssertTrue(app.staticTexts["Set 2 of 3 · Push-ups"].waitForExistence(timeout: 10))
        sleep(1)
        snap("8-next-set")

        app.buttons["End workout"].firstMatch.tap()
        let confirm = app.sheets.buttons["End workout"].exists ? app.sheets.buttons["End workout"] : app.buttons.matching(identifier: "End workout").element(boundBy: 1)
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        confirm.tap()
        app.tabBars.buttons["Progress"].tap()
        sleep(1)
        snap("9-history")
    }
}
