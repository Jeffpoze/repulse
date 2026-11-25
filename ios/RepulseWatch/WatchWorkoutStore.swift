import Foundation
import RepulseCore
import SwiftUI
import WatchConnectivity
import WatchKit
import WidgetKit

/// What the summary after a watch workout shows.
struct WatchWorkoutSummary {
    let title: String
    let cardKind: String
    let isOutdoor: Bool
    let start: Date
    let end: Date
    let activeSec: Int
    let meters: Double
    let activeKcal: Double?
    let totalKcal: Double?
    let averageBpm: Int?
    let sets: Int
    let reps: Int
    let climbM: Int
    let steps: Int
}

/// Snapshot of an active workout running on iPhone (companion mirror mode).
struct PhoneWorkoutSnapshot: Equatable {
    let id: String
    let title: String
    let set: String
    let paused: Bool
    let kind: String
    let exercise: String
    let setCount: Int
    let target: Int
    let elapsed: String
    let start: Date
    let restEnd: Date?
}

/// Unified Apple Watch Ultra 2 store:
/// 1. Runs RepulseCore.RepulseApp standalone/offline right on the watch (Bowflex, Push-ups, Outdoor GPS, Custom).
/// 2. Syncs completed standalone workouts + HR + calories + GPS routes reliably back to iPhone via WatchConnectivity.
/// 3. Mirrors and controls iPhone workouts when the user starts on iPhone, streaming live HR + calories + wrist reps.
@MainActor
final class WatchWorkoutStore: NSObject, ObservableObject, WCSessionDelegate {
    static let shared = WatchWorkoutStore()

    @Published private(set) var live: LiveState?
    @Published private(set) var dashboard: DashboardInfo?
    @Published private(set) var history: [HistoryItem] = []
    @Published private(set) var phoneWorkout: PhoneWorkoutSnapshot?
    @Published private(set) var phoneReachable = false
    @Published var pendingStartKind: String?
    @Published var selectedRods: Set<String> = []
    @Published var plannedReps: Int = 10
    @Published var flashMessage: String?
    @Published var showingPhoneControls = false
    /// Shown after ending a workout on the watch, like Workout's summary.
    @Published var summary: WatchWorkoutSummary?
    /// The saved route picked on iPhone to follow, and progress on it from the watch's own GPS.
    @Published private(set) var followRoute: SavedRoute?
    @Published private(set) var follow: FollowState?
    private var follower: RouteFollower?
    private var followTrackStart: Int64?

    let app: RepulseApp
    let health = WatchHealth()
    let motion = WorkoutMotion()

    private var timer: Timer?
    private var lastCountdown: Int32 = 0
    private var lastPhoneCountdown: Int = 0
    private var lastRevision = 0.0
    private var lastExerciseId: String = ""
    private var lastPhoneKey: String = ""
    private var lastSyncedMetricsAt: Date = .distantPast
    private var lastLiveMirrorAt: Date = .distantPast
    private var pendingPhoneWake = false

    private static var fileURL: URL {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("repulse-watch-workouts.json")
    }

    private override init() {
        let stored = try? String(contentsOf: Self.fileURL, encoding: .utf8)
        app = RepulseApp(storedJson: stored) { json in
            try? json.write(to: WatchWorkoutStore.fileURL, atomically: true, encoding: .utf8)
        }
        super.init()

        health.onMetrics = { [weak self] id, bpm, kcal in
            Task { @MainActor [weak self] in
                self?.handleHealthMetrics(id: id, bpm: bpm, kcal: kcal)
            }
        }
        health.onRemoteControl = { [weak self] action in
            Task { @MainActor [weak self] in
                self?.handleRemoteControl(action)
            }
        }
        health.onRoutePoint = { [weak self] in
            Task { @MainActor [weak self] in
                self?.followTick()
                self?.publishLiveToPhone(force: false)
            }
        }

        if WCSession.isSupported() {
            WCSession.default.delegate = self
            WCSession.default.activate()
        }

        refresh()
        timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.tick() }
        }
    }

    // MARK: - Following a saved route

    /// The phone sends the chosen route as JSON ("" = none).
    private func setFollowRoute(_ json: String) {
        let r = json.isEmpty ? nil : SavedRoutes.shared.fromJson(text: json).first
        guard r?.id != followRoute?.id else { return }
        followRoute = r
        follower = nil
        follow = nil
    }

    private func followTick() {
        guard let route = followRoute, let p = health.route.allPoints.last else { return }
        let start = health.route.allPoints.first?.epochMs
        if follower == nil || start != followTrackStart {
            follower = RouteFollower(route: route)
            followTrackStart = start
        }
        guard let st = follower?.update(p: LatLon(latitude: p.latitude, longitude: p.longitude, altitudeM: nil), accuracyM: Double(p.accuracyM ?? 10)) else { return }
        let wasFinished = follow?.finished == true
        follow = st
        let device = WKInterfaceDevice.current()
        if st.justWentOff {
            device.play(.failure)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.8) { device.play(.failure) }
        } else if st.justCameBack {
            device.play(.success)
        } else if st.finished && !wasFinished {
            device.play(.notification)
        }
    }

    // MARK: - Action Button & Remote Start

    func triggerActionButton(kind: String) {
        if let s = live {
            if s.restLeftMs > 0 {
                skipRest()
                WKInterfaceDevice.current().play(.click)
            } else if s.paused {
                resume()
                WKInterfaceDevice.current().play(.start)
            } else {
                pause()
                WKInterfaceDevice.current().play(.stop)
            }
        } else {
            beginStart(kind: kind)
        }
    }

    func beginStart(kind: String) {
        guard live == nil else { return }
        if kind == "Empty workout" {
            startNow(kind: kind)
        } else {
            pendingStartKind = kind
        }
    }

    func startNow(kind: String) {
        pendingStartKind = nil
        guard live == nil else { return }
        var started = false
        switch kind {
        case "Bowflex":
            started = app.startRoutine(routineId: app.fullBodyRoutineId())
        case "Push-ups":
            if let c = app.choices().first(where: { $0.name == "Push-ups" }) {
                started = app.startExercise(exerciseId: c.id, sets: c.sets, reps: c.reps, restSec: c.restSec)
            }
        case "Wall push-ups":
            if let c = app.choices().first(where: { $0.name == "Wall push-ups" }) {
                started = app.startExercise(exerciseId: c.id, sets: c.sets, reps: c.reps, restSec: c.restSec)
            }
        case "Outdoor walk":
            started = app.startOutdoor(kind: "walk")
        case "Outdoor run":
            started = app.startOutdoor(kind: "run")
        case "Outdoor cycle":
            started = app.startOutdoor(kind: "cycle")
        default:
            started = app.startCustom()
        }
        guard started else { return }
        refresh()
        if let s = live {
            Task {
                await health.start(id: s.sessionId, kind: s.cardKind, mirrorToPhone: true)
                publishLiveToPhone(force: true)
            }
            publishLiveToPhone(force: true)
        }
    }

    func handlePhoneWake() {
        pendingPhoneWake = true
        if WCSession.isSupported() {
            let ctx = WCSession.default.receivedApplicationContext
            if !ctx.isEmpty { applyPhoneContext(ctx) }
        }
        if live == nil, let p = phoneWorkout {
            showingPhoneControls = true
            pendingPhoneWake = false
            Task { await health.start(id: p.id, kind: p.kind, mirrorToPhone: false) }
        }
    }

    func handleRemoteControl(_ action: String) {
        guard live != nil else { return }
        switch action {
        case "pause": pause()
        case "resume": resume()
        case "skipRest": skipRest()
        case "finish", "end": finishStandalone()
        default: break
        }
    }

    // MARK: - Standalone Workout Controls

    func logCurrentSet(onLogged: @escaping (_ exerciseId: String, _ name: String, _ reps: Int, _ rods: [String]) -> Void) {
        guard let s = live else { return }
        if motion.counting {
            let counted = motion.stopRepCounting()
            if counted > 0 { plannedReps = counted }
        }
        let exId = s.currentExerciseId
        guard !exId.isEmpty else {
            flash("Pick an exercise")
            return
        }
        let reps = max(1, plannedReps)
        if s.usesRods {
            let r = app.bowflex.record(exerciseId: exId, reps: Int32(reps), rodIds: Array(selectedRods))
            if !r.error.isEmpty {
                flash(r.error)
                WKInterfaceDevice.current().play(.failure)
                return
            }
            WKInterfaceDevice.current().play(.success)
            flash(r.message.isEmpty ? "LOGGED" : r.message)
            refresh()
            onLogged(exId, s.exerciseName, reps, Array(selectedRods))
        } else {
            let r = app.endSetFull(reps: Int32(reps), weightValue: 0, weightUnit: app.weightUnit(), durationSec: 0, distanceValue: 0, distanceUnit: "METERS")
            if !r.error.isEmpty {
                flash(r.error)
                WKInterfaceDevice.current().play(.failure)
                return
            }
            WKInterfaceDevice.current().play(.success)
            flash(r.message.isEmpty ? "LOGGED" : r.message)
            refresh()
            onLogged(exId, s.exerciseName, reps, [])
        }
    }

    func applySuggestion(_ s: Suggestion) {
        if s.reps > 0 {
            plannedReps = Int(s.reps)
            app.setPlannedReps(reps: s.reps)
        }
        if s.hasRods {
            selectedRods = Set(s.rodIds)
        }
        if !s.message.isEmpty { flash(s.message) }
        refresh()
    }

    func pause() {
        _ = app.pause()
        _ = motion.stopRepCounting()
        health.setPaused(true)
        refresh()
    }

    func resume() {
        _ = app.resume()
        health.setPaused(false)
        refresh()
    }

    func skipRest() {
        _ = app.skipRest()
        refresh()
    }

    func nextExercise() {
        guard let info = app.bowflex.session(), info.items.count > 1 else { return }
        let items = info.items
        let currentIdx = items.firstIndex(where: { $0.current }) ?? 0
        for offset in 1..<items.count {
            let next = items[(currentIdx + offset) % items.count]
            if !next.skipped {
                _ = app.bowflex.selectIndex(index: next.index)
                refresh()
                return
            }
        }
    }

    func finishStandalone() {
        guard let s = live else { return }
        let sessionId = s.sessionId
        let isOutdoor = s.isOutdoor
        let steps = motion.steps
        let end = Date.now
        summary = WatchWorkoutSummary(
            title: s.title, cardKind: s.cardKind, isOutdoor: isOutdoor,
            start: end.addingTimeInterval(-Double(s.elapsedMs) / 1000), end: end,
            activeSec: Int(s.elapsedMs / 1000),
            meters: health.route.meters,
            activeKcal: health.kcal, totalKcal: health.totalKcal, averageBpm: health.averageBpm,
            sets: Int(s.setCount), reps: Int(s.totalReps),
            climbM: health.elevationGainM, steps: steps
        )
        motion.stopAll()
        Task {
            let totalKcal = self.summary?.totalKcal
            let (finalKcal, finalRoute) = await health.finish(save: true, steps: steps)
            // The phone stores TOTAL calories (active + resting). Before resting energy was read,
            // active calories were sent here, which made the phone under-count active calories.
            if let total = totalKcal ?? finalKcal, total > 0 {
                app.setMeasuredCalories(sessionId: sessionId, totalKcal: total)
            }
            let err = isOutdoor
                ? app.finishOutdoor(meters: finalRoute.meters, steps: Int32(steps))
                : app.finish()
            if let err { flash(err) }
            refresh()
            publishLiveToPhone(force: true)
            pushFinishedSessionToPhone(sessionId: sessionId, route: finalRoute)
            updateComplicationSummary()
        }
    }

    /// Streams the active standalone Apple Watch workout live to the iPhone (both via HealthKit
    /// mirrored session and WatchConnectivity) so the iPhone shows it live & runs its Lock Screen Live Activity.
    func publishLiveToPhone(force: Bool) {
        let now = Date.now
        if !force && now.timeIntervalSince(lastLiveMirrorAt) < 2.0 { return }
        lastLiveMirrorAt = now

        var payload: [String: Any] = [
            "action": "watchLive",
            "revision": now.timeIntervalSince1970
        ]
        if let s = live {
            let pts = health.route.allPoints
            let strideStep = max(1, pts.count / 220)
            var compactPts: [[String: Any]] = []
            if !pts.isEmpty {
                for idx in Swift.stride(from: 0, to: pts.count, by: strideStep) {
                    let p = pts[idx]
                    compactPts.append([
                        "lat": p.latitude,
                        "lon": p.longitude,
                        "ts": p.epochMs ?? 0,
                        "acc": p.accuracyM ?? 5,
                        "alt": p.altitudeM ?? -9999
                    ])
                }
                if let lastPt = pts.last, (pts.count - 1) % strideStep != 0 {
                    compactPts.append([
                        "lat": lastPt.latitude,
                        "lon": lastPt.longitude,
                        "ts": lastPt.epochMs ?? 0,
                        "acc": lastPt.accuracyM ?? 5,
                        "alt": lastPt.altitudeM ?? -9999
                    ])
                }
            }
            payload["active"] = true
            payload["id"] = s.sessionId
            payload["title"] = s.title
            payload["cardKind"] = s.cardKind
            payload["exerciseName"] = s.exerciseName
            payload["setLabel"] = s.setLabel
            payload["paused"] = s.paused
            payload["elapsed"] = s.clockText
            payload["timerStart"] = Double(s.timerStartEpochMs) / 1000
            payload["restEnd"] = s.restLeftMs > 0 ? Double(s.restEndEpochMs) / 1000 : 0
            payload["restTotalSec"] = Int(s.restTotalSec)
            payload["bpm"] = health.bpm ?? 0
            payload["kcal"] = health.kcal ?? 0
            payload["meters"] = health.route.meters
            payload["steps"] = motion.steps
            payload["elevationGainM"] = health.elevationGainM
            payload["isOutdoor"] = s.isOutdoor
            if !compactPts.isEmpty { payload["routePoints"] = compactPts }
        } else {
            payload["active"] = false
        }

        if let data = try? JSONSerialization.data(withJSONObject: payload) {
            health.sendMirroredData(data)
        }
        guard WCSession.isSupported(), WCSession.default.activationState == .activated else { return }
        try? WCSession.default.updateApplicationContext(payload)
        if WCSession.default.isReachable {
            WCSession.default.sendMessage(payload, replyHandler: nil, errorHandler: nil)
        }
    }

    private func pushFinishedSessionToPhone(sessionId: String, route: WatchHealth.WatchRoute) {
        let json = app.exportFinishedSessionJson(sessionId: sessionId)
        guard !json.isEmpty, WCSession.isSupported(), WCSession.default.activationState == .activated else { return }
        var payload: [String: Any] = [
            "action": "watchSession",
            "id": sessionId,
            "json": json
        ]
        if route.allPoints.count >= 2, let data = try? JSONEncoder().encode(route) {
            payload["routeData"] = data
        }
        WCSession.default.transferUserInfo(payload)
        if WCSession.default.isReachable {
            WCSession.default.sendMessage(payload, replyHandler: nil, errorHandler: nil)
        }
    }

    // MARK: - Refresh & Tick

    func refresh() {
        live = app.live()
        history = app.history()
        if let s = live {
            if s.currentExerciseId != lastExerciseId {
                lastExerciseId = s.currentExerciseId
                _ = motion.stopRepCounting()
                plannedReps = Int(s.plannedReps)
                if s.usesRods, let last = app.bowflex.lastUsed(exerciseId: s.currentExerciseId), last.available {
                    selectedRods = Set(last.rodIds)
                }
            }
            motion.updateSteps(sessionId: s.sessionId, isWalk: s.cardKind == "walk", active: !s.paused)
            dashboard = app.dashboard.current(
                heartRate: Int32(health.bpm ?? 0),
                meters: health.route.meters,
                watchTotalKcal: health.kcal ?? -1,
                steps: s.cardKind == "walk" ? Int32(motion.steps) : -1
            )
            publishLiveToPhone(force: true)
        } else {
            lastExerciseId = ""
            dashboard = nil
            if let p = phoneWorkout {
                motion.updateSteps(sessionId: p.id, isWalk: p.kind == "walk", active: !p.paused)
            } else {
                motion.updateSteps(sessionId: nil, isWalk: false, active: false)
            }
        }
        updateComplicationSummary()
    }

    private func tick() {
        if let s = app.live() {
            live = s
            let count = s.countdown
            if count > 0 && count != lastCountdown {
                WKInterfaceDevice.current().play(count == 1 ? .directionUp : .click)
            }
            lastCountdown = count
            if app.takeRestAlert() {
                WKInterfaceDevice.current().play(.notification)
                refresh()
            }
            dashboard = app.dashboard.current(
                heartRate: Int32(health.bpm ?? 0),
                meters: health.route.meters,
                watchTotalKcal: health.kcal ?? -1,
                steps: s.cardKind == "walk" ? Int32(motion.steps) : -1
            )
        } else if let p = phoneWorkout, !p.paused, let end = p.restEnd {
            let left = Int(ceil(end.timeIntervalSinceNow))
            if (1...5).contains(left), left != lastPhoneCountdown {
                WKInterfaceDevice.current().play(left == 1 ? .directionUp : .click)
            } else if left <= 0 && lastPhoneCountdown > 0 {
                WKInterfaceDevice.current().play(.notification)
            }
            lastPhoneCountdown = max(0, left)
        }
    }

    private func handleHealthMetrics(id: String, bpm: Double?, kcal: Double?) {
        if let s = live, s.sessionId == id {
            if let bpm {
                app.recordHeartRate(sessionId: id, bpm: Int32(bpm.rounded()), epochMs: Int64(Date.now.timeIntervalSince1970 * 1000))
            }
            if let kcal {
                app.setMeasuredCalories(sessionId: id, totalKcal: kcal)
            }
            publishLiveToPhone(force: false)
        } else if let p = phoneWorkout, p.id == id {
            sendMetricsToPhone(id: id, bpm: bpm, kcal: kcal, liveReps: motion.counting ? motion.reps : nil)
        }
    }

    func sendMetricsToPhone(id: String, bpm: Double?, kcal: Double?, liveReps: Int?, reliable: Bool = false) {
        let session = WCSession.default
        guard session.activationState == .activated else { return }
        if !reliable && Date.now.timeIntervalSince(lastSyncedMetricsAt) < 1.5 && liveReps == nil { return }
        lastSyncedMetricsAt = .now
        var payload: [String: Any] = ["action": "metrics", "id": id]
        if let bpm { payload["bpm"] = bpm }
        if let kcal { payload["kcal"] = kcal }
        if let liveReps { payload["liveReps"] = liveReps }
        if reliable {
            session.transferUserInfo(payload)
        }
        if session.isReachable {
            session.sendMessage(payload, replyHandler: nil, errorHandler: nil)
        }
    }

    func sendPhoneAction(_ action: String, extra: [String: Any] = [:], completion: ((Bool) -> Void)? = nil) {
        guard let p = phoneWorkout else { completion?(false); return }
        let session = WCSession.default
        guard session.activationState == .activated, session.isReachable else {
            flash("iPhone unavailable")
            completion?(false)
            return
        }
        var payload: [String: Any] = ["action": action, "id": p.id]
        for (k, v) in extra { payload[k] = v }
        session.sendMessage(payload, replyHandler: { reply in
            Task { @MainActor in completion?((reply["ok"] as? Bool) == true) }
        }, errorHandler: { _ in
            Task { @MainActor in
                self.flash("iPhone unavailable")
                completion?(false)
            }
        })
    }

    func flash(_ text: String) {
        flashMessage = text
        Task {
            try? await Task.sleep(for: .seconds(3))
            if flashMessage == text { flashMessage = nil }
        }
    }

    private func updateComplicationSummary() {
        let ins = app.insights()
        let ud = UserDefaults.standard
        ud.set(Int(ins.weekWorkouts), forKey: "repulse.complication.weekWorkouts")
        ud.set(Int(ins.weekActiveMinutes), forKey: "repulse.complication.weekMinutes")
        ud.set(Int(ins.weekStreak), forKey: "repulse.complication.streak")
        WidgetCenter.shared.reloadAllTimelines()
    }

    // MARK: - WCSessionDelegate

    private func applyPhoneContext(_ dict: [String: Any]) {
        if let rev = dict["revision"] as? Double {
            guard rev >= lastRevision else { return }
            lastRevision = rev
        }
        if let kg = dict["weightKg"] as? Double, kg > 0 {
            app.setHealthWeightKg(kg: kg)
        }
        if let rest = dict["defaultRestSec"] as? Int, rest >= 15 {
            _ = app.setDefaultRestSec(seconds: Int32(rest))
        }
        if let unit = dict["weightUnit"] as? String {
            app.setWeightUnit(unit: unit)
        }
        if let json = dict["followRoute"] as? String {
            setFollowRoute(json)
        }

        guard let id = dict["id"] as? String, !id.isEmpty, let title = dict["title"] as? String else {
            if let ending = phoneWorkout {
                Task {
                    let (kcal, _) = await health.finish(save: true, steps: motion.steps)
                    if let kcal { sendMetricsToPhone(id: ending.id, bpm: nil, kcal: kcal, liveReps: nil, reliable: true) }
                }
            }
            phoneWorkout = nil
            showingPhoneControls = false
            return
        }
        let restEpoch = dict["rest"] as? Double ?? 0
        let snap = PhoneWorkoutSnapshot(
            id: id,
            title: title,
            set: dict["set"] as? String ?? "",
            paused: dict["paused"] as? Bool ?? false,
            kind: dict["kind"] as? String ?? "",
            exercise: dict["exercise"] as? String ?? "",
            setCount: dict["setCount"] as? Int ?? 0,
            target: dict["target"] as? Int ?? 0,
            elapsed: dict["elapsed"] as? String ?? "",
            start: Date(timeIntervalSince1970: dict["start"] as? Double ?? Date.now.timeIntervalSince1970),
            restEnd: restEpoch > 0 ? Date(timeIntervalSince1970: restEpoch) : nil
        )
        let prev = phoneWorkout
        phoneWorkout = snap
        if live == nil {
            if prev?.id != snap.id || pendingPhoneWake {
                pendingPhoneWake = false
                Task { await health.start(id: snap.id, kind: snap.kind, mirrorToPhone: false) }
                showingPhoneControls = true
            }
            health.setPaused(snap.paused)
            motion.updateSteps(sessionId: snap.id, isWalk: snap.kind == "walk", active: !snap.paused)
        }
    }

    nonisolated func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {
        let ctx = session.receivedApplicationContext
        let reachable = session.isReachable
        Task { @MainActor in
            self.phoneReachable = reachable
            self.applyPhoneContext(ctx)
        }
    }

    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        let reachable = session.isReachable
        Task { @MainActor in
            self.phoneReachable = reachable
            if reachable && self.live != nil {
                self.publishLiveToPhone(force: true)
            }
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        Task { @MainActor in self.applyPhoneContext(applicationContext) }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        Task { @MainActor in
            if message["action"] as? String == "startOnWatch", let kind = message["kind"] as? String {
                self.startNow(kind: kind)
            } else if message["action"] as? String == "watchControl", let cmd = message["command"] as? String {
                self.handleRemoteControl(cmd)
            } else {
                self.applyPhoneContext(message)
            }
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any], replyHandler: @escaping ([String: Any]) -> Void) {
        Task { @MainActor in
            if message["action"] as? String == "startOnWatch", let kind = message["kind"] as? String {
                guard self.live == nil else {
                    replyHandler(["ok": false, "reason": "A workout is already running on the watch."])
                    return
                }
                self.startNow(kind: kind)
                replyHandler(["ok": self.live != nil])
                return
            }
            if message["action"] as? String == "watchControl", let cmd = message["command"] as? String {
                self.handleRemoteControl(cmd)
                replyHandler(["ok": true])
                return
            }
            self.applyPhoneContext(message)
            replyHandler(["ok": true])
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveUserInfo userInfo: [String: Any]) {
        Task { @MainActor in
            if userInfo["action"] as? String == "startOnWatch", let kind = userInfo["kind"] as? String, self.live == nil {
                self.startNow(kind: kind)
            } else if userInfo["action"] as? String == "watchControl", let cmd = userInfo["command"] as? String {
                self.handleRemoteControl(cmd)
            }
        }
    }
}
