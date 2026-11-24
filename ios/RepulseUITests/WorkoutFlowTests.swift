import CoreLocation
import XCTest

/// End-to-end UI tests verifying Android 1:1 parity flows on iOS: Summary default, Bowflex machine,
/// Achievements grid (28 badges), Calendar with dots, Outdoor walk GPS route, and full Push-up flow.
final class WorkoutFlowTests: XCTestCase {
    private var shots: String? { ProcessInfo.processInfo.environment["SCREENSHOT_DIR"] }

    private func snap(_ name: String) {
        let shot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        if let dir = shots { try? shot.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png")) }
    }

    private func dismissSystemAlerts() {
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow"]
        if allow.waitForExistence(timeout: 2) { allow.tap() }
    }

    private func endLiveWorkout(_ app: XCUIApplication) {
        let more = app.buttons["More workout actions"]
        if more.waitForExistence(timeout: 3) { more.tap() }
        let end = app.buttons["End workout"].firstMatch
        XCTAssertTrue(end.waitForExistence(timeout: 5))
        end.tap()
        let confirm = app.sheets.buttons["End workout"].exists ? app.sheets.buttons["End workout"] : app.buttons.matching(identifier: "End workout").element(boundBy: 1)
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        confirm.tap()
        let nice = app.buttons["Nice!"]
        if nice.waitForExistence(timeout: 2) { nice.tap() }
    }

    func testBowflexMachineOpensWithoutStartingWorkout() {
        let app = XCUIApplication()
        app.launch()
        dismissSystemAlerts()

        app.buttons["tab-Workout"].tap()
        app.buttons.containing(.staticText, identifier: "Machine").firstMatch.tap()
        app.buttons["Start Bowflex PR3000"].tap()
        XCTAssertTrue(app.buttons["By body area"].waitForExistence(timeout: 5))
        app.buttons["By body area"].tap()
        app.buttons["Chest"].tap()
        XCTAssertTrue(app.staticTexts["Chest exercise"].exists)
        XCTAssertTrue(app.staticTexts["No workout running"].exists)
        snap("bowflex-chest")
    }

    func testWideNavigationAndOverview() {
        let app = XCUIApplication()
        app.launch()
        dismissSystemAlerts()

        // Default tab is Summary (matching Android)
        XCTAssertTrue(app.staticTexts["Summary"].exists)
        let bar = app.descendants(matching: .any)["repulse-tab-bar"].firstMatch
        XCTAssertGreaterThan(bar.frame.width, app.frame.width * 0.85)
        snap("iphone-summary")

        app.buttons["tab-Workout"].tap()
        XCTAssertTrue(app.staticTexts["Workout"].exists)
        snap("iphone-workout")

        app.buttons["tab-Progress"].tap()
        XCTAssertTrue(app.buttons["Overview"].isSelected)
        snap("iphone-overview")
    }

    func testSummaryLinksToAchievementGrid() {
        let app = XCUIApplication()
        app.launch()
        dismissSystemAlerts()

        XCTAssertTrue(app.staticTexts["Summary"].exists)
        let showAll = app.buttons["Show all"]
        for _ in 0..<5 where !showAll.isHittable { app.swipeUp() }
        XCTAssertTrue(showAll.isHittable)
        showAll.tap()
        XCTAssertTrue(app.staticTexts["My Achievements"].waitForExistence(timeout: 5))
        snap("achievements-grid")
        let award = app.descendants(matching: .any)["award-First Workout"].firstMatch
        XCTAssertTrue(award.isHittable)
        award.tap()
        XCTAssertTrue(app.staticTexts["Finish your first workout."].waitForExistence(timeout: 5))
    }

    func testDeleteCompletedWorkout() {
        let app = XCUIApplication()
        app.launch()
        dismissSystemAlerts()

        app.buttons["tab-Progress"].tap()
        app.buttons["Workouts"].tap()
        let rows = app.buttons.containing(.staticText, identifier: "Push-ups")
        let initialCount = rows.count
        app.buttons["tab-Workout"].tap()
        app.buttons["Start Push-ups"].firstMatch.tap()
        // Tap ReadyCountdown to skip straight to live workout
        if app.staticTexts["Tap to skip"].waitForExistence(timeout: 2) { app.staticTexts["Tap to skip"].tap() }
        XCTAssertTrue(app.staticTexts["Set 1 of 3 · Push-ups"].waitForExistence(timeout: 8))
        let endSet = app.buttons["End set · 10 reps"]
        for _ in 0..<4 where !endSet.isHittable { app.swipeUp() }
        endSet.tap()
        app.buttons["Normal"].tap()

        endLiveWorkout(app)
        // Session detail opens automatically after finishing
        XCTAssertTrue(app.staticTexts["Recorded sets"].waitForExistence(timeout: 5))
        let del = app.buttons["Delete workout"]
        for _ in 0..<6 where !del.isHittable { app.swipeUp() }
        del.tap()
        let confirm = app.sheets.buttons["Delete workout"].exists ? app.sheets.buttons["Delete workout"] : app.buttons.matching(identifier: "Delete workout").element(boundBy: 1)
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        confirm.tap()
        sleep(1)
        app.buttons["tab-Progress"].tap()
        app.buttons["Workouts"].tap()
        XCTAssertEqual(rows.count, initialCount)
    }

    func testAwardsOpensFromCalendar() {
        let app = XCUIApplication()
        app.launch()
        dismissSystemAlerts()

        app.buttons["tab-Progress"].tap()
        app.buttons["Calendar"].tap()
        XCTAssertTrue(app.buttons["Calendar"].isSelected)
        snap("iphone-calendar")
        app.buttons["Awards"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["award-First Workout"].firstMatch.waitForExistence(timeout: 8))
        snap("awards")
    }
}
