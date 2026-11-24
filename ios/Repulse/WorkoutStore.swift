import ActivityKit
import Foundation
import RepulseCore
import SwiftUI
import UIKit
import UserNotifications

/// Owns the shared Kotlin engine (RepulseApp), ticks the live state for the screens, gives the
/// countdown haptics, keeps the Live Activity current and schedules the rest-done alert.
@MainActor
final class WorkoutStore: ObservableObject {
    static let shared = WorkoutStore()

    @Published private(set) var live: LiveState?
    @Published private(set) var history: [HistoryItem] = []
    @Published var message: String?

    let app: RepulseApp
    private var timer: Timer?
    private var lastCount: Int32 = 0
    private var activity: Activity<WorkoutActivityAttributes>?
    private var shownState: WorkoutActivityAttributes.ContentState?
    private let restNotification = "repulse.rest"

    private static var fileURL: URL {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("repulse-workouts.json")
    }

    private init() {
        let stored = try? String(contentsOf: Self.fileURL, encoding: .utf8)
        app = RepulseApp(storedJson: stored) { json in
            try? json.write(to: WorkoutStore.fileURL, atomically: true, encoding: .utf8)
        }
        activity = Activity<WorkoutActivityAttributes>.activities.first
        refresh()
        timer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.tick() }
        }
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    var choices: [ChoiceItem] { app.choices() }

    func refresh() {
        live = app.live()
        history = app.history()
        syncActivity()
        scheduleRestAlert()
    }

    private func tick() {
        let state = app.live()
        live = state
        // 5-4-3-2-1: a firm tap each second, a stronger one on 1.
        let count = state?.countdown ?? 0
        if count != 0 && count != lastCount {
            UIImpactFeedbackGenerator(style: count == 1 ? .heavy : .rigid).impactOccurred()
        }
        lastCount = count
        if app.takeRestAlert() {
            UINotificationFeedbackGenerator().notificationOccurred(.success)
            refresh()
        } else if state?.restLeftMs == -1, shownState?.restEnd != nil {
            syncActivity()
        }
    }

    // MARK: Actions

    func start(_ choice: ChoiceItem, sets: Int, reps: Int, restSec: Int) {
        if !app.startExercise(exerciseId: choice.id, sets: Int32(sets), reps: Int32(reps), restSec: Int32(restSec)) {
            message = "A workout is already open"
        }
        refresh()
    }

    func setReps(_ reps: Int) { app.setPlannedReps(reps: Int32(reps)); live = app.live() }

    func endSet(reps: Int) -> Bool {
        if let error = app.endSet(reps: Int32(reps)) { message = error; return false }
        refresh()
        return true
    }

    func rate(_ feel: String) { message = app.rateLastSet(feel: feel); refresh() }
    func pause() { report(app.pause()) }
    func resume() { report(app.resume()) }
    func skipRest() { report(app.skipRest()) }
    func addRest(_ seconds: Int) { report(app.extendRest(seconds: Int32(seconds))) }
    func finish() { report(app.finish()) }

    func perform(_ action: String) {
        switch action {
        case WorkoutAction.pause: pause()
        case WorkoutAction.resume: resume()
        case WorkoutAction.skipRest: skipRest()
        case WorkoutAction.end: finish()
        default: break
        }
    }

    private func report(_ error: String?) {
        if let error { message = error }
        refresh()
    }

    // MARK: Live Activity

    private func syncActivity() {
        guard let s = live else {
            if let a = activity {
                Task { await a.end(nil, dismissalPolicy: .immediate) }
                activity = nil
                shownState = nil
            }
            return
        }
        let state = WorkoutActivityAttributes.ContentState(
            setLabel: s.setLabel,
            paused: s.paused,
            timerStart: Date(timeIntervalSince1970: Double(s.timerStartEpochMs) / 1000),
            pausedElapsed: s.clockText,
            restEnd: s.restLeftMs > 0 ? Date(timeIntervalSince1970: Double(s.restEndEpochMs) / 1000) : nil,
            restTotalSec: Int(s.restTotalSec),
            heartRate: nil
        )
        // Small drifts of the start time don't need an update; the system timer keeps counting.
        if let shown = shownState, shown.setLabel == state.setLabel, shown.paused == state.paused,
           shown.pausedElapsed == state.pausedElapsed || !state.paused,
           abs(shown.timerStart.timeIntervalSince(state.timerStart)) < 1.5,
           (shown.restEnd == nil) == (state.restEnd == nil),
           abs((shown.restEnd ?? .distantPast).timeIntervalSince(state.restEnd ?? .distantPast)) < 1.5 {
            return
        }
        shownState = state
        let content = ActivityContent(state: state, staleDate: nil)
        if let a = activity {
            Task { await a.update(content) }
        } else if ActivityAuthorizationInfo().areActivitiesEnabled {
            activity = try? Activity.request(attributes: WorkoutActivityAttributes(title: s.title), content: content)
        }
    }

    // MARK: Rest-done alert while the app is in the background

    private func scheduleRestAlert() {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: [restNotification])
        guard let s = live, s.restLeftMs > 1000, !s.paused else { return }
        let content = UNMutableNotificationContent()
        content.title = "Rest done"
        content.body = s.setLabel.isEmpty ? "Time for your next set" : s.setLabel
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: Double(s.restLeftMs) / 1000, repeats: false)
        center.add(UNNotificationRequest(identifier: restNotification, content: content, trigger: trigger))
    }
}

/// Lock-screen and Dynamic Island buttons land here (see WorkoutActionIntent).
enum WorkoutActions {
    static func perform(_ action: String) async {
        await MainActor.run { WorkoutStore.shared.perform(action) }
    }
}
