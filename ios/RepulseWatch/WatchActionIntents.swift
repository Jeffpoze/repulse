import AppIntents
import Foundation

/// Apple Watch Ultra 2 Action Button support:
/// Lets the user assign the orange Action Button to launch directly into a REPULSE workout
/// (Bowflex PR3000, Push-ups, Outdoor Walk, Outdoor Run, or Outdoor Cycle).
enum UltraWorkoutKind: String, AppEnum {
    case bowflex = "Bowflex"
    case pushUps = "Push-ups"
    case wallPushUps = "Wall push-ups"
    case outdoorWalk = "Outdoor walk"
    case outdoorRun = "Outdoor run"
    case outdoorCycle = "Outdoor cycle"

    static var typeDisplayRepresentation = TypeDisplayRepresentation(name: "REPULSE Workout")
    static var caseDisplayRepresentations: [UltraWorkoutKind: DisplayRepresentation] = [
        .bowflex: "Bowflex PR3000",
        .pushUps: "Push-ups",
        .wallPushUps: "Wall push-ups",
        .outdoorWalk: "Outdoor Walk",
        .outdoorRun: "Outdoor Run",
        .outdoorCycle: "Outdoor Cycle"
    ]
}

struct StartRepulseWorkoutIntent: AppIntent {
    static var title: LocalizedStringResource = "Start REPULSE Workout"
    static var description = IntentDescription("Start a standalone REPULSE workout directly from the Apple Watch Ultra Action Button.")
    static var openAppWhenRun: Bool = true

    @Parameter(title: "Workout", default: .bowflex)
    var kind: UltraWorkoutKind

    func perform() async throws -> some IntentResult {
        await MainActor.run {
            WatchWorkoutStore.shared.triggerActionButton(kind: kind.rawValue)
        }
        return .result()
    }
}

struct RepulseWatchShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: StartRepulseWorkoutIntent(),
            phrases: [
                "Start a \(.applicationName) workout",
                "Start \(\.$kind) in \(.applicationName)"
            ],
            shortTitle: "Start Workout",
            systemImageName: "figure.strengthtraining.traditional"
        )
    }
}
