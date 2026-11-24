import ActivityKit
import AppIntents
import Foundation

/// The workout on the lock screen and in the Dynamic Island.
struct WorkoutActivityAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var setLabel: String
        var paused: Bool
        /// When the running time was 0:00 (the lock screen counts up from here).
        var timerStart: Date
        /// Shown while paused, when the clock stands still.
        var pausedElapsed: String
        /// When the current rest ends; nil when not resting.
        var restEnd: Date?
        var restTotalSec: Int
        var heartRate: Int?
        var cardKind: String = ""
        var distanceText: String? = nil
        var fromWatch: Bool = false
    }

    var title: String
}

/// Pause, Resume, Skip rest and End from the lock screen and the Dynamic Island. These run in the
/// app (a Live Activity intent always does), which owns or mirrors the workout.
struct WorkoutActionIntent: LiveActivityIntent {
    static var title: LocalizedStringResource = "Workout action"
    static var isDiscoverable = false

    @Parameter(title: "Action") var action: String

    init() {}
    init(_ action: String) { self.action = action }

    func perform() async throws -> some IntentResult {
        await WorkoutActions.perform(action)
        return .result()
    }
}

enum WorkoutAction {
    static let pause = "pause"
    static let resume = "resume"
    static let skipRest = "skipRest"
    static let end = "end"
}
