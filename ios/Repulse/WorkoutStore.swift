import ActivityKit
import Foundation
import RepulseCore
import SwiftUI
import UIKit
import UserNotifications

/// Live state mirrored in real time from a workout started on Apple Watch Ultra 2.
struct WatchLiveSnapshot: Equatable {
    let id: String
    let title: String
    let cardKind: String
    let exerciseName: String
    let setLabel: String
    let paused: Bool
    let elapsed: String
    let timerStart: Date
    let restEnd: Date?
    let restTotalSec: Int
    let bpm: Int
    let kcal: Double
    let meters: Double
    let steps: Int
    let elevationGainM: Int
    let isOutdoor: Bool
}

/// Owns the shared Kotlin engine (RepulseApp), ticks the live state, drives countdown haptics,
/// keeps Live Activities & Apple Watch synced, and manages Apple Health & NutriJournal exports.
@MainActor
final class WorkoutStore: ObservableObject {
    static let shared = WorkoutStore()

    @Published private(set) var live: LiveState?
    @Published private(set) var mirroredWatch: WatchLiveSnapshot?
    @Published private(set) var mirroredWatchRoute = OutdoorTracking.Route()
    @Published private(set) var mirroredWatchPulse: [PulsePoint] = []
    @Published private(set) var dashboard: DashboardInfo?
    @Published private(set) var history: [HistoryItem] = []
    @Published private(set) var insights: InsightsSnapshot?
    @Published private(set) var journal: JournalSnapshot?
    @Published var message: String?
    @Published var celebrationBadges: [BadgeItem] = []
    @Published var celebrationRecords: [String] = []
    @Published var screen: Screen?
    @Published var pending: PendingStart?
    @Published var heartRate: Int32 = 0
    @Published var liveWatchReps: Int = 0
    @Published private(set) var loadError: String = ""

    enum Screen: Equatable {
        case workout
        case pr3000
        case equipment
        case routines
        case catalog
        case backup
        case health
        case nutrijournal
        case aiCoach
        case history
        case session(String)
        case savedRoutes
        case savedRoute(String)
        case phoneSync
    }

    struct PendingStart: Identifiable {
        let id = UUID()
        let title: String
        let glyph: Glyph
        let run: () -> Void
    }

    func startAfterCountdown(_ title: String, _ glyph: Glyph, run: @escaping () -> Void) {
        message = nil
        pending = PendingStart(title: title, glyph: glyph, run: run)
    }

    let outdoor = OutdoorTracking()
    let walkReminders = WalkReminders()
    let watch = WatchLink()
    let health = AppleHealth()
    let nutriJournal = NutriJournalManager()
    let aiCoach = AICoachManager()
    /// The chat behind the floating AI button.
    let aiChat = AIChatManager()
    let savedRoutes = SavedRouteLibrary()
    let phoneSync = PhoneSync()

    struct PulsePoint: Identifiable {
        let date: Date
        let bpm: Int
        var id: Date { date }
    }
    @Published private(set) var pulse: [PulsePoint] = []
    private var lastLiveId: String?

    let app: RepulseApp
    private var timer: Timer?
    private var lastCount: Int32 = 0
    private var lastDashboardTick: Date = .distantPast
    private var activity: Activity<WorkoutActivityAttributes>?
    private var shownState: WorkoutActivityAttributes.ContentState?
    private var lastMirroredRevision: Double = 0
    private var lastMirroredNotificationId: String?
    private let restNotification = "repulse.rest"
    private let watchStartNotification = "repulse.watchStart"

    private static var fileURL: URL {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("repulse-workouts.json")
    }

    private init() {
        let stored = try? String(contentsOf: Self.fileURL, encoding: .utf8)
        app = RepulseApp(storedJson: stored) { json in
            try? json.write(to: WorkoutStore.fileURL, atomically: true, encoding: .utf8)
        }
        loadError = app.loadError

        // Migrate any legacy UserDefaults watch calories into the unified KMP DB.
        if let legacy = UserDefaults.standard.dictionary(forKey: "repulse.watchCalories") as? [String: Double] {
            for (sid, kcal) in legacy where kcal > 0 {
                app.setMeasuredCalories(sessionId: sid, totalKcal: kcal)
            }
        }
        if let njKg = nutriJournal.journalWeightKg {
            app.setJournalWeightKg(kg: njKg)
        }

        activity = Activity<WorkoutActivityAttributes>.activities.first
        outdoor.onFix = { [weak self] id, p in
            self?.savedRoutes.onFix(sessionId: id, latitude: p.latitude, longitude: p.longitude, accuracyM: Double(p.accuracyM ?? 10))
        }
        outdoor.onRouteUpdated = { [weak self] in
            self?.updateDashboard()
            self?.syncActivity()
        }
        refresh()
        watch.connect(self)
        health.onWeightChange = { [weak self] weight in
            self?.app.setHealthWeightKg(kg: weight ?? 0)
            self?.refresh()
        }
        health.onMirroredWatchPayload = { [weak self] payload in
            self?.receiveMirroredWatchPayload(payload)
        }
        health.onMirroredSessionEnded = { [weak self] in
            self?.clearMirroredWatch()
        }
        health.startListeningForWatchMirroring()
        // Tick every 0.25s for crisp countdown/rest alerts while throttling heavy dashboard refreshes to 1 Hz.
        timer = Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.tick() }
        }
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in }
    }

    var choices: [ChoiceItem] { app.choices() }

    func calories(for workout: HistoryItem) -> Int? {
        workout.activeCalories >= 0 ? Int(workout.activeCalories) : nil
    }

    func receiveWatchMetrics(id: String, bpm: Double?, kcal: Double?, liveReps: Int? = nil) {
        if live?.sessionId == id {
            if let bpm, bpm.isFinite, (30...250).contains(bpm) {
                let intBpm = Int32(bpm.rounded())
                heartRate = intBpm
                let now = Date.now
                if pulse.last.map({ now.timeIntervalSince($0.date) >= 3 }) ?? true {
                    pulse = pulse.filter { now.timeIntervalSince($0.date) <= 300 } + [PulsePoint(date: now, bpm: Int(intBpm))]
                    app.recordHeartRate(sessionId: id, bpm: intBpm, epochMs: Int64(now.timeIntervalSince1970 * 1000))
                }
                syncActivity()
            }
            if let liveReps {
                liveWatchReps = max(0, liveReps)
            }
        }
        if let kcal, kcal.isFinite, (0...20_000).contains(kcal),
           live?.sessionId == id || history.contains(where: { $0.id == id }) {
            app.setMeasuredCalories(sessionId: id, totalKcal: kcal)
            updateDashboard()
            if live?.sessionId != id {
                history = app.history()
                journal = app.journal()
            }
        }
    }

    /// Receives real-time state from a workout started on Apple Watch Ultra 2.
    /// Automatically shows the live workout on iPhone, updates the Lock Screen Live Activity & Dynamic Island,
    /// and posts a time-sensitive notification when REPULSE is in the background.
    func receiveMirroredWatchPayload(_ payload: [String: Any]) {
        if let rev = payload["revision"] as? Double {
            guard rev >= lastMirroredRevision - 0.001 else { return }
            lastMirroredRevision = rev
        }
        guard (payload["active"] as? Bool) == true,
              let id = payload["id"] as? String, !id.isEmpty,
              let title = payload["title"] as? String else {
            clearMirroredWatch()
            return
        }
        // If iPhone already owns a different active workout, don't clobber it.
        if let local = live, local.sessionId != id { return }

        let prevId = mirroredWatch?.id
        let restEpoch = payload["restEnd"] as? Double ?? 0
        let snap = WatchLiveSnapshot(
            id: id,
            title: title,
            cardKind: payload["cardKind"] as? String ?? "",
            exerciseName: payload["exerciseName"] as? String ?? "",
            setLabel: payload["setLabel"] as? String ?? "",
            paused: payload["paused"] as? Bool ?? false,
            elapsed: payload["elapsed"] as? String ?? "0:00",
            timerStart: Date(timeIntervalSince1970: payload["timerStart"] as? Double ?? Date.now.timeIntervalSince1970),
            restEnd: restEpoch > 0 ? Date(timeIntervalSince1970: restEpoch) : nil,
            restTotalSec: payload["restTotalSec"] as? Int ?? 0,
            bpm: payload["bpm"] as? Int ?? 0,
            kcal: payload["kcal"] as? Double ?? 0,
            meters: payload["meters"] as? Double ?? 0,
            steps: payload["steps"] as? Int ?? 0,
            elevationGainM: payload["elevationGainM"] as? Int ?? 0,
            isOutdoor: payload["isOutdoor"] as? Bool ?? false
        )

        if prevId != snap.id {
            mirroredWatchPulse = []
            mirroredWatchRoute = OutdoorTracking.Route()
        }
        mirroredWatch = snap

        if snap.bpm > 0 {
            let now = Date.now
            if mirroredWatchPulse.last.map({ now.timeIntervalSince($0.date) >= 3 }) ?? true {
                mirroredWatchPulse = mirroredWatchPulse.filter { now.timeIntervalSince($0.date) <= 300 }
                    + [PulsePoint(date: now, bpm: snap.bpm)]
            }
        }
        if let rawPts = payload["routePoints"] as? [[String: Any]], !rawPts.isEmpty {
            let pts: [OutdoorTracking.Point] = rawPts.compactMap { d in
                guard let lat = d["lat"] as? Double, let lon = d["lon"] as? Double else { return nil }
                let ts = (d["ts"] as? Int64) ?? (d["ts"] as? Int).map(Int64.init)
                let acc = (d["acc"] as? Double).map(Float.init)
                let rawAlt = d["alt"] as? Double
                let alt = (rawAlt != nil && rawAlt! > -9000) ? rawAlt : nil
                return OutdoorTracking.Point(latitude: lat, longitude: lon, epochMs: ts, accuracyM: acc, altitudeM: alt)
            }
            var route = OutdoorTracking.Route()
            route.segments = pts.isEmpty ? [] : [pts]
            route.meters = snap.meters
            route.steps = snap.steps
            // Follow the chosen route with the watch's GPS too. The watch thins its trail, so use
            // only its newest fix, once.
            if let p = pts.last, p.epochMs != mirroredWatchRoute.allPoints.last?.epochMs || prevId != snap.id {
                savedRoutes.onFix(sessionId: snap.id, latitude: p.latitude, longitude: p.longitude, accuracyM: Double(p.accuracyM ?? 10))
            }
            mirroredWatchRoute = route
        }

        if prevId != snap.id {
            if screen == nil { screen = .workout }
            if UIApplication.shared.applicationState != .active && lastMirroredNotificationId != snap.id {
                lastMirroredNotificationId = snap.id
                let content = UNMutableNotificationContent()
                content.title = "Started on Apple Watch"
                content.body = "\(snap.title) is live — tap to view map, heart rate and controls."
                content.sound = .default
                content.interruptionLevel = .timeSensitive
                let req = UNNotificationRequest(identifier: watchStartNotification, content: content, trigger: nil)
                UNUserNotificationCenter.current().add(req)
            }
        }
        syncActivity()
        scheduleRestAlert()
    }

    func clearMirroredWatch() {
        guard mirroredWatch != nil else { return }
        mirroredWatch = nil
        mirroredWatchRoute = OutdoorTracking.Route()
        mirroredWatchPulse = []
        syncActivity()
        scheduleRestAlert()
    }

    /// Merges a standalone workout finished on Apple Watch Ultra 2.
    func importWatchSession(json: String, sessionId: String?, routeData: Data?) {
        let wasViewingMirrored = mirroredWatch != nil && (sessionId == nil || mirroredWatch?.id == sessionId)
        if wasViewingMirrored { clearMirroredWatch() }
        let merged = app.mergeRemoteSessionJson(rawJson: json)
        guard merged else { return }
        savedRoutes.workoutEnded()
        if let sessionId, let routeData,
           let route = try? JSONDecoder().decode(OutdoorTracking.Route.self, from: routeData) {
            outdoor.saveRoute(route, for: sessionId)
        }
        refresh()
        if let sessionId {
            if wasViewingMirrored && screen == .workout {
                screen = .session(sessionId)
            }
            celebrateSession(sessionId)
            autoExportIfNeeded(sessionId: sessionId)
        }
        aiCoach.autoSyncAfterWorkout(store: self, sessionId: sessionId)
        phoneSync.syncSoon(store: self, after: 5)
        if nutriJournal.connected {
            Task { await nutriJournal.syncNow(store: self) }
        }
    }

    func startFromWatch(_ kind: String) -> Bool {
        guard live == nil, pending == nil else { return false }
        switch kind {
        case "Bowflex": startRoutine(app.fullBodyRoutineId())
        case "Outdoor walk": startOutdoor("walk")
        case "Outdoor run": startOutdoor("run")
        case "Outdoor cycle": startOutdoor("cycle")
        default:
            guard let choice = choices.first(where: { $0.name == kind }) else { return false }
            start(choice, sets: Int(choice.sets), reps: Int(choice.reps), restSec: Int(choice.restSec))
        }
        return live != nil
    }

    func refresh() {
        live = app.live()
        if live?.sessionId != lastLiveId {
            heartRate = 0
            liveWatchReps = 0
            pulse = []
            lastLiveId = live?.sessionId
        }
        outdoor.update(live)
        updateDashboard()
        history = app.history()
        insights = app.insights()
        journal = app.journal()
        watch.publish(live)
        syncActivity()
        scheduleRestAlert()
    }

    private func updateDashboard() {
        guard let s = live else { dashboard = nil; return }
        let watchKcal = app.measuredCalories(sessionId: s.sessionId)
        let steps: Int32 = s.cardKind == "walk" ? Int32(outdoor.liveSteps) : -1
        dashboard = app.dashboard.current(
            heartRate: heartRate,
            meters: outdoor.liveRoute.meters,
            watchTotalKcal: watchKcal > 0 ? watchKcal : -1,
            steps: steps
        )
        lastDashboardTick = .now
    }

    private func tick() {
        let state = app.live()
        guard state != nil || live != nil else { return }
        live = state
        if Date.now.timeIntervalSince(lastDashboardTick) >= 1.0 {
            updateDashboard()
        }
        if state?.restLeftMs ?? 0 <= 0 && lastCount != 0 { watch.publish(state) }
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
        screen = .workout
    }

    func startRoutine(_ id: String) {
        _ = app.startRoutine(routineId: id)
        refresh()
        screen = .pr3000
    }

    func startOutdoor(_ kind: String) {
        guard app.startOutdoor(kind: kind) else { return }
        refresh()
        screen = .workout
        if outdoor.permission == .notDetermined { outdoor.requestPermission() }
    }

    func startCustom() {
        _ = app.startCustom()
        refresh()
        screen = .workout
    }

    func repeatWorkout(_ sessionId: String) {
        guard app.repeatWorkout(sessionId: sessionId) else {
            message = "Finish the current workout first."
            return
        }
        refresh()
        screen = live?.cardKind == "bowflex" ? .pr3000 : .workout
    }

    func deleteWorkout(_ sessionId: String) {
        let err = app.deleteWorkout(sessionId: sessionId)
        if err == nil {
            outdoor.deleteRoute(for: sessionId)
            var legacy = UserDefaults.standard.dictionary(forKey: "repulse.watchCalories") as? [String: Double] ?? [:]
            legacy.removeValue(forKey: sessionId)
            UserDefaults.standard.set(legacy, forKey: "repulse.watchCalories")
        }
        report(err)
    }

    func setReps(_ reps: Int) {
        app.setPlannedReps(reps: Int32(reps))
        live = app.live()
        watch.publish(live)
    }

    func endSet(reps: Int) -> Bool {
        let r = app.endSetFull(reps: Int32(reps), weightValue: 0, weightUnit: app.weightUnit(), durationSec: 0, distanceValue: 0, distanceUnit: "METERS")
        if !r.error.isEmpty { message = r.error; return false }
        if !r.message.isEmpty { message = r.message }
        refresh()
        return true
    }

    func endSetFull(reps: Int, weight: Double, weightUnit: String, durationSec: Int, distance: Double, distanceUnit: String) -> Bool {
        let r = app.endSetFull(
            reps: Int32(reps),
            weightValue: weight,
            weightUnit: weightUnit,
            durationSec: Int32(durationSec),
            distanceValue: distance,
            distanceUnit: distanceUnit
        )
        if !r.error.isEmpty { message = r.error; return false }
        if !r.message.isEmpty { message = r.message }
        refresh()
        return true
    }

    func rate(_ feel: String) { message = app.rateLastSet(feel: feel); refresh() }
    func pause() { report(app.pause()) }
    func resume() { report(app.resume()) }
    func skipRest() { report(app.skipRest()) }
    func addRest(_ seconds: Int) { report(app.extendRest(seconds: Int32(seconds))) }
    func startRest() { report(app.startRest()) }

    func finish() {
        let sessionId = live?.sessionId
        let isOutdoor = live?.isOutdoor == true
        let error = isOutdoor
            ? app.finishOutdoor(meters: outdoor.liveRoute.meters, steps: Int32(outdoor.liveSteps))
            : app.finish()
        report(error)
        guard error == nil else { return }
        if isOutdoor { savedRoutes.workoutEnded() }
        guard let sessionId else { screen = nil; return }
        screen = .session(sessionId)
        celebrateSession(sessionId)
        autoExportIfNeeded(sessionId: sessionId)
        aiCoach.autoSyncAfterWorkout(store: self, sessionId: sessionId)
        phoneSync.syncSoon(store: self, after: 5)
        if nutriJournal.connected {
            Task { await nutriJournal.syncNow(store: self) }
        }
    }

    private func celebrateSession(_ sessionId: String) {
        let badges = app.earnedBadges(sessionId: sessionId)
        let records = app.workoutRecords(sessionId: sessionId).map { "New best · " + $0 }
        if !badges.isEmpty || !records.isEmpty {
            celebrationBadges = badges
            celebrationRecords = records
        }
    }

    private func autoExportIfNeeded(sessionId: String) {
        guard health.autoExport, health.isAuthorizedForWorkouts,
              let item = history.first(where: { $0.id == sessionId }) else { return }
        let hrs = app.heartRateSamples(sessionId: sessionId)
        let route = outdoor.route(for: sessionId)
        let cal = calories(for: item)
        Task {
            _ = try? await health.saveWorkout(item, calories: cal, hrSamples: hrs, route: route)
        }
    }

    func openLiveScreen() {
        if let s = live {
            screen = s.cardKind == "bowflex" ? .pr3000 : .workout
        } else if mirroredWatch != nil {
            screen = .workout
        }
    }

    func prepareForBackground() {
        syncActivity()
        scheduleRestAlert()
        watch.publish(live)
    }

    func perform(_ action: String) {
        if live != nil {
            switch action {
            case WorkoutAction.pause: pause()
            case WorkoutAction.resume: resume()
            case WorkoutAction.skipRest: skipRest()
            case WorkoutAction.end: finish()
            default: break
            }
        } else if mirroredWatch != nil {
            switch action {
            case WorkoutAction.pause: watch.sendWatchControl("pause")
            case WorkoutAction.resume: watch.sendWatchControl("resume")
            case WorkoutAction.skipRest: watch.sendWatchControl("skipRest")
            case WorkoutAction.end: watch.sendWatchControl("finish")
            default: break
            }
        }
    }

    func report(_ error: String?) {
        if let error { message = error }
        refresh()
    }

    // MARK: Live Activity

    private func syncActivity() {
        let targetTitle: String
        let state: WorkoutActivityAttributes.ContentState

        if let s = live {
            targetTitle = s.title
            let distText: String? = (s.isOutdoor && outdoor.liveRoute.meters >= 10)
                ? String(format: "%.2f km", outdoor.liveRoute.meters / 1000)
                : nil
            state = WorkoutActivityAttributes.ContentState(
                setLabel: s.setLabel,
                paused: s.paused,
                timerStart: Date(timeIntervalSince1970: Double(s.timerStartEpochMs) / 1000),
                pausedElapsed: s.clockText,
                restEnd: s.restLeftMs > 0 ? Date(timeIntervalSince1970: Double(s.restEndEpochMs) / 1000) : nil,
                restTotalSec: Int(s.restTotalSec),
                heartRate: heartRate > 0 ? Int(heartRate) : nil,
                cardKind: s.cardKind,
                distanceText: distText,
                fromWatch: false
            )
        } else if let w = mirroredWatch {
            targetTitle = w.title
            let distText: String? = (w.isOutdoor && w.meters >= 10)
                ? String(format: "%.2f km", w.meters / 1000)
                : nil
            state = WorkoutActivityAttributes.ContentState(
                setLabel: w.setLabel.isEmpty ? w.exerciseName : w.setLabel,
                paused: w.paused,
                timerStart: w.timerStart,
                pausedElapsed: w.elapsed,
                restEnd: w.restEnd.flatMap { $0 > .now ? $0 : nil },
                restTotalSec: w.restTotalSec,
                heartRate: w.bpm > 0 ? w.bpm : nil,
                cardKind: w.cardKind,
                distanceText: distText,
                fromWatch: true
            )
        } else {
            for a in Activity<WorkoutActivityAttributes>.activities {
                Task { await a.end(nil, dismissalPolicy: .immediate) }
            }
            activity = nil
            shownState = nil
            return
        }

        if let a = activity, a.attributes.title != targetTitle {
            Task { await a.end(nil, dismissalPolicy: .immediate) }
            activity = nil
            shownState = nil
        }

        if let shown = shownState,
           shown.setLabel == state.setLabel,
           shown.paused == state.paused,
           shown.heartRate == state.heartRate,
           shown.cardKind == state.cardKind,
           shown.distanceText == state.distanceText,
           shown.fromWatch == state.fromWatch,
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
            for stale in Activity<WorkoutActivityAttributes>.activities {
                Task { await stale.end(nil, dismissalPolicy: .immediate) }
            }
            activity = try? Activity.request(attributes: WorkoutActivityAttributes(title: targetTitle), content: content)
        }
    }

    // MARK: Rest-done alert while the app is in the background

    private func scheduleRestAlert() {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: [restNotification])
        let restSec: Double
        let bodyText: String
        if let s = live, s.restLeftMs > 1000, !s.paused {
            restSec = Double(s.restLeftMs) / 1000
            bodyText = s.setLabel.isEmpty ? "Time for your next set" : s.setLabel
        } else if let w = mirroredWatch, !w.paused, let end = w.restEnd, end.timeIntervalSinceNow > 1.0 {
            restSec = end.timeIntervalSinceNow
            bodyText = w.setLabel.isEmpty ? "Time for your next set on Apple Watch" : w.setLabel
        } else {
            return
        }
        let content = UNMutableNotificationContent()
        content.title = "Rest done"
        content.body = bodyText
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: restSec, repeats: false)
        center.add(UNNotificationRequest(identifier: restNotification, content: content, trigger: trigger))
    }
}

/// Lock-screen and Dynamic Island buttons land here (see WorkoutActionIntent).
enum WorkoutActions {
    static func perform(_ action: String) async {
        await MainActor.run { WorkoutStore.shared.perform(action) }
    }
}
