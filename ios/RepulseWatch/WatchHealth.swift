import CoreLocation
import CoreMotion
import HealthKit
import SwiftUI

/// Full Apple Watch Ultra 2 HealthKit + Precision GPS + Barometric Altimeter engine.
/// Records live BPM (with 3-min sparkline buffer), active energy, outdoor GPS trail & HKWorkoutRoute,
/// and barometric elevation climb, and saves cleanly to Apple Health.
@MainActor
final class WatchHealth: NSObject, ObservableObject {
    struct HrSample: Identifiable {
        let id = UUID()
        let date: Date
        let bpm: Int
    }

    struct WatchPoint: Codable {
        let latitude: Double
        let longitude: Double
        var epochMs: Int64?
        var accuracyM: Float?
        var altitudeM: Double?
    }

    struct WatchRoute: Codable {
        var segments: [[WatchPoint]] = []
        var meters: Double = 0
        var steps: Int = 0
        var allPoints: [WatchPoint] { segments.flatMap { $0 } }
    }

    @Published private(set) var bpm: Int?
    @Published private(set) var kcal: Double?
    /// Resting energy burned during the workout; active + resting = total calories.
    @Published private(set) var basalKcal: Double?
    /// Active + resting calories, like Workout's TOTAL CALORIES.
    var totalKcal: Double? { kcal.map { $0 + (basalKcal ?? 0) } }
    /// Every heart-rate reading of this workout, for the summary's average.
    private(set) var bpmReadings: [Int] = []
    var averageBpm: Int? { bpmReadings.isEmpty ? nil : bpmReadings.reduce(0, +) / bpmReadings.count }
    @Published private(set) var hrHistory: [HrSample] = []
    @Published private(set) var route = WatchRoute()
    @Published private(set) var elevationGainM: Int = 0
    @Published private(set) var authorized = false
    @Published private(set) var status: String?

    var onMetrics: ((_ id: String, _ bpm: Double?, _ kcal: Double?) -> Void)?
    var onRemoteControl: ((_ action: String) -> Void)?
    var onRoutePoint: (() -> Void)?

    private let store = HKHealthStore()
    private let heartRateType = HKQuantityType(.heartRate)
    private let activeEnergyType = HKQuantityType(.activeEnergyBurned)
    private let basalEnergyType = HKQuantityType(.basalEnergyBurned)
    private let walkDistanceType = HKQuantityType(.distanceWalkingRunning)
    private let cycleDistanceType = HKQuantityType(.distanceCycling)
    private let workoutType = HKObjectType.workoutType()
    private let routeType = HKSeriesType.workoutRoute()
    private let sessionMetadataKey = "app.repulse.session-id"

    private var session: HKWorkoutSession?
    private var builder: HKLiveWorkoutBuilder?
    private var routeBuilder: HKWorkoutRouteBuilder?
    private var activeId: String?
    private var activeKind: String = ""
    private var paused = false

    private let locationManager = CLLocationManager()
    private let altimeter = CMAltimeter()
    private var lastLocation: CLLocation?
    private var lastAltitudeM: Double?
    private var climbAccumM: Double = 0
    private var outliers = 0
    private var maxSpeed = 9.0

    override init() {
        super.init()
        locationManager.delegate = self
        locationManager.desiredAccuracy = kCLLocationAccuracyBest
        locationManager.distanceFilter = 4
        locationManager.activityType = .fitness
        checkAuthorization()
    }

    func checkAuthorization() {
        guard HKHealthStore.isHealthDataAvailable() else { authorized = false; return }
        authorized = store.authorizationStatus(for: workoutType) == .sharingAuthorized
    }

    func authorize() async {
        guard HKHealthStore.isHealthDataAvailable() else {
            status = "Apple Health unavailable"
            return
        }
        do {
            try await store.requestAuthorization(
                toShare: [workoutType, activeEnergyType, basalEnergyType, walkDistanceType, cycleDistanceType, routeType],
                read: [heartRateType, activeEnergyType, basalEnergyType, walkDistanceType, cycleDistanceType, workoutType, routeType]
            )
            checkAuthorization()
            status = authorized ? nil : "Allow workout sharing in Health"
        } catch {
            status = error.localizedDescription
        }
    }

    func start(id: String, kind: String, mirrorToPhone: Bool = false) async {
        if activeId == id { return }
        // Resting energy (for total calories) was added later: ask once if it was never asked.
        if HKHealthStore.isHealthDataAvailable(), store.authorizationStatus(for: basalEnergyType) == .notDetermined {
            await authorize()
        }
        await finish(save: false)
        checkAuthorization()
        if !authorized { await authorize() }
        guard HKHealthStore.isHealthDataAvailable() else { return }

        activeId = id
        activeKind = kind
        paused = false
        bpm = nil
        kcal = nil
        basalKcal = nil
        bpmReadings = []
        hrHistory = []
        route = WatchRoute()
        elevationGainM = 0
        climbAccumM = 0
        lastAltitudeM = nil
        lastLocation = nil
        outliers = 0
        maxSpeed = kind == "walk" ? 3.5 : (kind == "run" ? 9.0 : 25.0)

        let config = configuration(for: kind)
        do {
            let ws = try HKWorkoutSession(healthStore: store, configuration: config)
            let b = ws.associatedWorkoutBuilder()
            b.dataSource = HKLiveWorkoutDataSource(healthStore: store, workoutConfiguration: config)
            ws.delegate = self
            b.delegate = self
            session = ws
            builder = b
            let now = Date.now
            ws.startActivity(with: now)
            try await b.beginCollection(at: now)
            if mirrorToPhone {
                Task { try? await ws.startMirroringToCompanionDevice() }
            }
            if isOutdoor(kind) {
                routeBuilder = HKWorkoutRouteBuilder(healthStore: store, device: nil)
                startOutdoorSensors()
            }
            status = nil
        } catch {
            status = error.localizedDescription
        }
    }

    /// Streams live workout state JSON to the companion iPhone over the mirrored HKWorkoutSession.
    func sendMirroredData(_ data: Data) {
        guard let ws = session else { return }
        Task { try? await ws.sendToRemoteWorkoutSession(data: data) }
    }

    func setPaused(_ shouldPause: Bool) {
        guard paused != shouldPause else { return }
        paused = shouldPause
        if shouldPause {
            session?.pause()
            stopOutdoorSensors()
        } else {
            session?.resume()
            if isOutdoor(activeKind) { startOutdoorSensors() }
        }
    }

    /// Ends the active HealthKit session, saves workout + GPS HKWorkoutRoute, and returns final route & kcal.
    func finish(save: Bool = true, steps: Int = 0) async -> (Double?, WatchRoute) {
        let finalKcal = kcal
        var finalRoute = route
        finalRoute.steps = steps
        stopOutdoorSensors()
        guard let ws = session, let b = builder, let id = activeId else {
            resetState()
            return (finalKcal, finalRoute)
        }
        let rb = routeBuilder
        let end = Date.now
        ws.end()
        if save {
            do {
                try await b.addMetadata([
                    sessionMetadataKey: id,
                    HKMetadataKeySyncIdentifier: "app.repulse.workout." + id,
                    HKMetadataKeySyncVersion: 1
                ])
                try await b.endCollection(at: end)
                if let workout = try await b.finishWorkout(), let rb, finalRoute.allPoints.count >= 2 {
                    try await rb.finishRoute(with: workout, metadata: nil)
                }
                status = nil
            } catch {
                status = "Health save failed: \(error.localizedDescription)"
                b.discardWorkout()
            }
        } else {
            b.discardWorkout()
        }
        resetState()
        return (finalKcal, finalRoute)
    }

    private func resetState() {
        session = nil
        builder = nil
        routeBuilder = nil
        activeId = nil
        activeKind = ""
        paused = false
    }

    private func isOutdoor(_ kind: String) -> Bool {
        ["walk", "run", "cycle", "Outdoor walk", "Outdoor run", "Outdoor cycle"].contains(kind)
    }

    private func configuration(for kind: String) -> HKWorkoutConfiguration {
        let config = HKWorkoutConfiguration()
        switch kind {
        case "walk", "Outdoor walk":
            config.activityType = .walking
            config.locationType = .outdoor
        case "run", "Outdoor run":
            config.activityType = .running
            config.locationType = .outdoor
        case "cycle", "Outdoor cycle":
            config.activityType = .cycling
            config.locationType = .outdoor
        default:
            config.activityType = .traditionalStrengthTraining
            config.locationType = .indoor
        }
        return config
    }

    // MARK: Outdoor GPS + Barometric Altimeter (Apple Watch Ultra 2)

    private func startOutdoorSensors() {
        let auth = locationManager.authorizationStatus
        if auth == .notDetermined {
            locationManager.requestWhenInUseAuthorization()
        } else if auth == .authorizedWhenInUse || auth == .authorizedAlways {
            locationManager.startUpdatingLocation()
        }
        if CMAltimeter.isRelativeAltitudeAvailable() {
            lastAltitudeM = nil
            altimeter.startRelativeAltitudeUpdates(to: .main) { [weak self] data, _ in
                guard let self, !self.paused, let rel = data?.relativeAltitude.doubleValue else { return }
                if let prev = self.lastAltitudeM {
                    let delta = rel - prev
                    if delta >= 1.5 {
                        self.climbAccumM += delta
                        self.lastAltitudeM = rel
                        self.elevationGainM = Int(self.climbAccumM.rounded())
                    } else if prev - rel >= 1.5 {
                        self.lastAltitudeM = rel
                    }
                } else {
                    self.lastAltitudeM = rel
                }
            }
        }
    }

    private func stopOutdoorSensors() {
        locationManager.stopUpdatingLocation()
        altimeter.stopRelativeAltitudeUpdates()
        lastLocation = nil
        outliers = 0
    }
}

extension WatchHealth: HKWorkoutSessionDelegate, HKLiveWorkoutBuilderDelegate {
    nonisolated func workoutSession(_ workoutSession: HKWorkoutSession, didChangeTo toState: HKWorkoutSessionState, from fromState: HKWorkoutSessionState, date: Date) {}
    nonisolated func workoutSession(_ workoutSession: HKWorkoutSession, didFailWithError error: Error) {
        Task { @MainActor in self.status = error.localizedDescription }
    }
    nonisolated func workoutSession(_ workoutSession: HKWorkoutSession, didReceiveDataFromRemoteWorkoutSession data: [Data]) {
        for chunk in data {
            if let dict = try? JSONSerialization.jsonObject(with: chunk) as? [String: Any],
               let action = dict["action"] as? String {
                Task { @MainActor in self.onRemoteControl?(action) }
            }
        }
    }
    nonisolated func workoutBuilderDidCollectEvent(_ workoutBuilder: HKLiveWorkoutBuilder) {}

    nonisolated func workoutBuilder(_ workoutBuilder: HKLiveWorkoutBuilder, didCollectDataOf collectedTypes: Set<HKSampleType>) {
        Task { @MainActor in
            guard let id = self.activeId else { return }
            var changed = false
            if collectedTypes.contains(self.heartRateType),
               let stats = workoutBuilder.statistics(for: self.heartRateType),
               let val = stats.mostRecentQuantity()?.doubleValue(for: .count().unitDivided(by: .minute())),
               val.isFinite, (30...250).contains(val) {
                let intBpm = Int(val.rounded())
                self.bpm = intBpm
                let now = Date.now
                self.hrHistory = self.hrHistory.filter { now.timeIntervalSince($0.date) <= 180 } + [HrSample(date: now, bpm: intBpm)]
                self.bpmReadings.append(intBpm)
                changed = true
            }
            if collectedTypes.contains(self.basalEnergyType),
               let stats = workoutBuilder.statistics(for: self.basalEnergyType),
               let sum = stats.sumQuantity()?.doubleValue(for: .kilocalorie()),
               sum.isFinite, sum >= 0 {
                self.basalKcal = max(self.basalKcal ?? 0, sum)
                changed = true
            }
            if collectedTypes.contains(self.activeEnergyType),
               let stats = workoutBuilder.statistics(for: self.activeEnergyType),
               let sum = stats.sumQuantity()?.doubleValue(for: .kilocalorie()),
               sum.isFinite, sum >= 0 {
                self.kcal = max(self.kcal ?? 0, sum)
                changed = true
            }
            if changed {
                // Receivers store TOTAL calories (active + resting), so send the total.
                self.onMetrics?(id, self.bpm.map(Double.init), self.totalKcal)
            }
        }
    }
}

extension WatchHealth: CLLocationManagerDelegate {
    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        Task { @MainActor in
            if !self.paused, self.isOutdoor(self.activeKind),
               manager.authorizationStatus == .authorizedWhenInUse || manager.authorizationStatus == .authorizedAlways {
                manager.startUpdatingLocation()
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        Task { @MainActor in
            guard !self.paused, self.activeId != nil else { return }
            var goodLocations: [CLLocation] = []
            for fix in locations {
                guard (0...25).contains(fix.horizontalAccuracy), abs(fix.timestamp.timeIntervalSinceNow) <= 15,
                      CLLocationCoordinate2DIsValid(fix.coordinate) else { continue }
                goodLocations.append(fix)
                let alt: Double? = fix.verticalAccuracy >= 0 && fix.verticalAccuracy <= 30 ? fix.altitude : nil
                let pt = WatchPoint(
                    latitude: fix.coordinate.latitude,
                    longitude: fix.coordinate.longitude,
                    epochMs: Int64(fix.timestamp.timeIntervalSince1970 * 1000),
                    accuracyM: Float(fix.horizontalAccuracy),
                    altitudeM: alt
                )
                if let prev = self.lastLocation, fix.timestamp.timeIntervalSince(prev.timestamp) <= 30 {
                    let sec = fix.timestamp.timeIntervalSince(prev.timestamp)
                    guard sec > 0 else { continue }
                    let dist = fix.distance(from: prev)
                    if dist / sec > self.maxSpeed {
                        self.outliers += 1
                        guard self.outliers >= 3 else { continue }
                        self.route.segments.append([pt])
                    } else {
                        self.outliers = 0
                        guard dist >= max(4, min(prev.horizontalAccuracy, fix.horizontalAccuracy) / 2) else { continue }
                        self.route.meters += dist
                        self.route.segments[self.route.segments.count - 1].append(pt)
                    }
                } else {
                    self.route.segments.append([pt])
                }
                self.outliers = 0
                self.lastLocation = fix
            }
            if !goodLocations.isEmpty, let rb = self.routeBuilder {
                try? await rb.insertRouteData(goodLocations)
            }
            if !goodLocations.isEmpty {
                self.onRoutePoint?()
            }
        }
    }
}
