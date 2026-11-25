import Foundation
import RepulseCore
import WatchConnectivity

@MainActor
final class WatchLink: NSObject, ObservableObject, WCSessionDelegate {
    @Published private(set) var reachable = false
    @Published private(set) var paired = false
    @Published private(set) var watchAppInstalled = false
    @Published private(set) var status = "Checking Apple Watch…"
    @Published private(set) var lastSyncDate: Date?
    private var previous: NSDictionary?
    private var revision = 0.0
    private weak var store: WorkoutStore?
    private struct MachineSet {
        let sessionId: String
        let exercise: String
        let setCount: Int32
        let target: Int
        let rods: [String]

        func matches(_ state: LiveState) -> Bool {
            sessionId == state.sessionId && exercise == state.currentExerciseId && setCount == state.setCount
        }
    }
    private var machineSet: MachineSet?

    func prepareMachineSet(exercise: String, target: Int, rods: [String]) {
        guard let state = store?.live, state.cardKind == "bowflex",
              exercise == state.currentExerciseId, !state.paused, state.restLeftMs <= 0 else { return }
        machineSet = MachineSet(sessionId: state.sessionId, exercise: exercise,
                                setCount: state.setCount, target: target, rods: rods)
        publish(state)
    }

    func clearMachineSet() {
        guard machineSet != nil else { return }
        machineSet = nil
        publish(store?.live)
    }

    func connect(_ store: WorkoutStore) {
        self.store = store
        guard WCSession.isSupported() else {
            status = "Apple Watch connection unavailable"
            return
        }
        WCSession.default.delegate = self
        WCSession.default.activate()
    }

    /// Asks Apple Watch Ultra 2 to start a standalone workout directly on the watch.
    func startOnWatch(kind: String, completion: @escaping (String?) -> Void) {
        let link = WCSession.default
        guard link.activationState == .activated, link.isWatchAppInstalled else {
            completion("Install REPULSE on your Apple Watch first.")
            return
        }
        // Wake the watch app via HealthKit if needed, then send the start request.
        store?.health.wakeWatch(id: "remote-\(UUID().uuidString)", kind: kind)
        let payload: [String: Any] = ["action": "startOnWatch", "kind": kind]
        if link.isReachable {
            link.sendMessage(payload, replyHandler: { reply in
                Task { @MainActor in
                    let ok = (reply["ok"] as? Bool) == true
                    completion(ok ? "Started on Apple Watch." : (reply["reason"] as? String ?? "Watch couldn't start the workout."))
                }
            }, errorHandler: { _ in
                Task { @MainActor in
                    link.transferUserInfo(payload)
                    completion("Sent start request to Apple Watch.")
                }
            })
        } else {
            link.transferUserInfo(payload)
            completion("Open REPULSE on Apple Watch to start.")
        }
    }

    func publish(_ state: LiveState?) {
        let link = WCSession.default
        guard link.activationState == .activated, link.isWatchAppInstalled else { return }
        var snapshot: [String: Any] = [:]
        if let store {
            let kg = store.app.effectiveWeightKgOrZero()
            if kg > 0 { snapshot["weightKg"] = kg }
            snapshot["defaultRestSec"] = Int(store.app.defaultRestSec())
            snapshot["weightUnit"] = store.app.weightUnit()
            snapshot["followRoute"] = store.savedRoutes.following.map { SavedRoutes.shared.toJson(routes: [$0]) } ?? ""
        }
        if let state {
            if !state.paused {
                store?.health.wakeWatch(id: state.sessionId, kind: state.cardKind)
            }
            let prepared = machineSet.flatMap { $0.matches(state) ? $0 : nil }
            let bodyweight = state.cardKind == "Push-ups" || state.cardKind == "Wall push-ups"
            let target = state.paused || state.restLeftMs > 0 ? 0 : prepared?.target ??
                (bodyweight && state.usesReps && (state.setsTarget == 0 || state.setsDone < state.setsTarget)
                 ? Int(state.plannedReps) : 0)
            snapshot["id"] = state.sessionId
            snapshot["title"] = state.title
            snapshot["set"] = state.setLabel
            snapshot["paused"] = state.paused
            snapshot["kind"] = state.cardKind
            snapshot["exercise"] = state.currentExerciseId
            snapshot["setCount"] = Int(state.setCount)
            snapshot["target"] = target
            snapshot["elapsed"] = state.paused ? state.clockText : ""
            snapshot["start"] = Double(state.timerStartEpochMs) / 1000
            snapshot["rest"] = state.restLeftMs > 0 ? Double(state.restEndEpochMs) / 1000 : 0
        }
        if let previous {
            var comparison = snapshot
            comparison["start"] = previous["start"]
            if previous.isEqual(to: comparison) {
                let before = previous["start"] as? Double
                let after = snapshot["start"] as? Double
                if before == nil && after == nil { return }
                if let before, let after, abs(before - after) < 1 { return }
            }
        }
        revision = max(Date.now.timeIntervalSince1970, revision + 0.001)
        var envelope = snapshot
        envelope["revision"] = revision
        do {
            try link.updateApplicationContext(envelope)
            previous = snapshot as NSDictionary
            if link.isReachable { link.sendMessage(envelope, replyHandler: nil) }
        } catch {
            // Retried on next state change or reachability update.
        }
    }

    private func updateConnection() {
        let session = WCSession.default
        guard session.activationState == .activated else {
            reachable = false
            paired = false
            watchAppInstalled = false
            status = "Apple Watch connection unavailable"
            return
        }
        paired = session.isPaired
        watchAppInstalled = session.isWatchAppInstalled
        reachable = session.isPaired && session.isWatchAppInstalled && session.isReachable
        if !session.isPaired {
            status = "No Apple Watch paired"
        } else if !session.isWatchAppInstalled {
            status = "Apple Watch paired · Install REPULSE in the Watch app"
        } else if session.isReachable {
            status = "Apple Watch connected"
        } else {
            status = "Apple Watch paired · Ready for background sync"
        }
        publish(store?.live)
    }

    /// Sends a live control command (pause, resume, skipRest, finish) to a workout running on Apple Watch.
    func sendWatchControl(_ command: String) {
        store?.health.sendMirroredControl(command)
        let link = WCSession.default
        guard link.activationState == .activated, link.isWatchAppInstalled else { return }
        let payload: [String: Any] = ["action": "watchControl", "command": command]
        if link.isReachable {
            link.sendMessage(payload, replyHandler: nil, errorHandler: { _ in
                link.transferUserInfo(payload)
            })
        } else {
            link.transferUserInfo(payload)
        }
    }

    nonisolated func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {
        let ctx = session.receivedApplicationContext
        Task { @MainActor in
            previous = nil
            updateConnection()
            if !ctx.isEmpty {
                self.handleIncomingOnMain(ctx)
            }
        }
    }

    nonisolated func sessionDidBecomeInactive(_ session: WCSession) {
        Task { @MainActor in updateConnection() }
    }

    nonisolated func sessionDidDeactivate(_ session: WCSession) {
        session.activate()
    }

    nonisolated func sessionWatchStateDidChange(_ session: WCSession) {
        Task { @MainActor in
            previous = nil
            updateConnection()
        }
    }

    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        Task { @MainActor in updateConnection() }
    }

    @MainActor
    private func handleIncomingOnMain(_ payload: [String: Any]) {
        guard let action = payload["action"] as? String else { return }
        switch action {
        case "watchLive":
            self.lastSyncDate = .now
            self.store?.receiveMirroredWatchPayload(payload)
        case "metrics":
            guard let id = payload["id"] as? String else { return }
            let bpm = payload["bpm"] as? Double
            let kcal = payload["kcal"] as? Double
            let liveReps = payload["liveReps"] as? Int
            self.lastSyncDate = .now
            self.store?.receiveWatchMetrics(id: id, bpm: bpm, kcal: kcal, liveReps: liveReps)
        case "watchSession":
            guard let json = payload["json"] as? String else { return }
            let routeData = payload["routeData"] as? Data
            let sessionId = payload["id"] as? String
            self.lastSyncDate = .now
            self.store?.importWatchSession(json: json, sessionId: sessionId, routeData: routeData)
        default:
            break
        }
    }

    private nonisolated func handleIncoming(_ payload: [String: Any]) {
        Task { @MainActor in
            self.handleIncomingOnMain(payload)
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        handleIncoming(applicationContext)
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        handleIncoming(message)
    }

    nonisolated func session(_ session: WCSession, didReceiveUserInfo userInfo: [String: Any]) {
        handleIncoming(userInfo)
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any], replyHandler: @escaping ([String: Any]) -> Void) {
        let id = message["id"] as? String
        let action = message["action"] as? String
        let exercise = message["exercise"] as? String
        let setCount = message["setCount"] as? Int
        let reps = message["reps"] as? Int
        let kind = message["kind"] as? String
        Task { @MainActor in
            self.lastSyncDate = .now
            if action == "start", let kind {
                replyHandler(["ok": store?.startFromWatch(kind) == true])
                return
            }
            if action == "watchSession" {
                handleIncoming(message)
                replyHandler(["ok": true])
                return
            }
            guard let store, let state = store.live, id == state.sessionId else {
                replyHandler(["ok": false])
                return
            }
            switch action {
            case "pause" where !state.paused: store.pause()
            case "resume" where state.paused: store.resume()
            case "finish":
                store.finish()
                replyHandler(["ok": store.live == nil])
                return
            case "skipRest" where state.restLeftMs > 0: store.skipRest()
            case "completeSet":
                guard !state.paused, state.restLeftMs <= 0, state.currentExerciseId == exercise,
                      Int(state.setCount) == setCount, let reps, reps > 0 else {
                    replyHandler(["ok": false])
                    return
                }
                if let prepared = machineSet, prepared.matches(state), prepared.target == reps {
                    let result = store.app.bowflex.record(exerciseId: prepared.exercise, reps: Int32(reps), rodIds: prepared.rods)
                    if !result.error.isEmpty {
                        store.message = result.error
                        replyHandler(["ok": false])
                        return
                    }
                    machineSet = nil
                    store.message = result.message.isEmpty ? nil : result.message
                    store.refresh()
                } else {
                    let bodyweight = state.cardKind == "Push-ups" || state.cardKind == "Wall push-ups"
                    guard bodyweight, state.setsTarget == 0 || state.setsDone < state.setsTarget,
                          reps == Int(state.plannedReps), store.endSet(reps: reps) else {
                        replyHandler(["ok": false])
                        return
                    }
                }
            default:
                replyHandler(["ok": false])
                return
            }
            replyHandler(["ok": true])
        }
    }
}
