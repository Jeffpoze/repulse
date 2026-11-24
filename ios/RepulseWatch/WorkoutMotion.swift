import CoreMotion
import Foundation
import WatchKit

/// Counts repetitive pushing/pulling reps from wrist motion (50 Hz CoreMotion reversal heuristic
/// matching Wear OS WristRepCounter.kt) AND tracks pause-safe walk steps via CMPedometer.
@MainActor
final class WorkoutMotion: ObservableObject {
    @Published private(set) var counting = false
    @Published private(set) var reps = 0
    @Published private(set) var steps = 0

    private let motion = CMMotionManager()
    private let pedometer = CMPedometer()
    private var detector = WristRepDetector()
    private var onAutoComplete: ((Int) -> Void)?
    private var targetReps = 0
    private var onLiveCount: ((Int) -> Void)?

    // Pause-safe step accumulation (fixes the previous bug where pausing reset steps to 0).
    private var pedometerSessionId: String?
    private var pedometerActive = false
    private var accumulatedSteps = 0
    private var segmentSteps = 0

    var canCountReps: Bool { motion.isDeviceMotionAvailable }

    func startRepCounting(target: Int = 0, onLiveCount: ((Int) -> Void)? = nil, onAutoComplete: ((Int) -> Void)? = nil) {
        guard !counting, motion.isDeviceMotionAvailable else { return }
        self.targetReps = target
        self.onLiveCount = onLiveCount
        self.onAutoComplete = onAutoComplete
        reps = 0
        detector.reset()
        counting = true
        motion.deviceMotionUpdateInterval = 1.0 / 50.0
        motion.startDeviceMotionUpdates(to: .main) { [weak self] data, _ in
            guard let self, self.counting, let data else { return }
            let a = data.userAcceleration
            let r = data.rotationRate
            if self.detector.sample(
                ax: a.x, ay: a.y, az: a.z,
                rx: r.x, ry: r.y, rz: r.z,
                at: data.timestamp
            ) {
                self.reps += 1
                WKInterfaceDevice.current().play(.click)
                self.onLiveCount?(self.reps)
                if self.targetReps > 0 && self.reps >= self.targetReps {
                    let hit = self.reps
                    self.stopRepCounting()
                    WKInterfaceDevice.current().play(.success)
                    self.onAutoComplete?(hit)
                }
            }
        }
    }

    @discardableResult
    func stopRepCounting() -> Int {
        let count = reps
        if counting {
            motion.stopDeviceMotionUpdates()
            counting = false
        }
        onAutoComplete = nil
        onLiveCount = nil
        return count
    }

    func updateSteps(sessionId: String?, isWalk: Bool, active: Bool) {
        guard let sessionId, isWalk, CMPedometer.isStepCountingAvailable() else {
            stopPedometer(resetSession: sessionId == nil)
            return
        }
        if pedometerSessionId != sessionId {
            stopPedometer(resetSession: true)
            pedometerSessionId = sessionId
        }
        if active && !pedometerActive {
            pedometerActive = true
            segmentSteps = 0
            pedometer.startUpdates(from: .now) { [weak self] data, _ in
                guard let count = data?.numberOfSteps.intValue else { return }
                Task { @MainActor [weak self] in
                    guard let self, self.pedometerActive else { return }
                    self.segmentSteps = count
                    self.steps = self.accumulatedSteps + count
                }
            }
        } else if !active && pedometerActive {
            pedometer.stopUpdates()
            pedometerActive = false
            accumulatedSteps += segmentSteps
            segmentSteps = 0
            steps = accumulatedSteps
        }
    }

    private func stopPedometer(resetSession: Bool) {
        if pedometerActive {
            pedometer.stopUpdates()
            pedometerActive = false
            accumulatedSteps += segmentSteps
            segmentSteps = 0
        }
        if resetSession {
            pedometerSessionId = nil
            accumulatedSteps = 0
            segmentSteps = 0
            steps = 0
        }
    }

    func stopAll() {
        _ = stopRepCounting()
        stopPedometer(resetSession: true)
    }
}

/// Pure reversal heuristic matching Wear OS WristRepCounter.kt (converted from m/s^2 to g).
struct WristRepDetector {
    private var axis = 0
    private var sign = 1.0
    private var start = 0.0
    private var reversed = false
    private var maxAngular = 0.0
    private var lastRep = 0.0

    mutating func reset() {
        axis = 0; sign = 1; start = 0; reversed = false; maxAngular = 0; lastRep = 0
    }

    mutating func sample(ax: Double, ay: Double, az: Double, rx: Double, ry: Double, rz: Double, at now: Double) -> Bool {
        let angular = sqrt(rx * rx + ry * ry + rz * rz)
        let signal = [ax, ay, az]
        if start > 0 && now - start > 3.5 { start = 0 }
        if start == 0 {
            if now - lastRep < 0.55 { return false }
            var best = 0
            if abs(signal[1]) > abs(signal[best]) { best = 1 }
            if abs(signal[2]) > abs(signal[best]) { best = 2 }
            guard abs(signal[best]) >= 0.076 else { return false }
            axis = best
            sign = signal[best] >= 0 ? 1 : -1
            start = now
            reversed = false
            maxAngular = angular
            return false
        }
        maxAngular = max(maxAngular, angular)
        let along = signal[axis] * sign
        let age = now - start
        if !reversed && age >= 0.22 && along <= -0.066 {
            reversed = true
        } else if reversed && age >= 0.65 && abs(along) < 0.036 {
            start = 0
            if maxAngular >= 0.10 {
                lastRep = now
                return true
            }
        }
        return false
    }
}
