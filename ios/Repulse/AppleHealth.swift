import CoreLocation
import HealthKit
import RepulseCore
import SwiftUI

@MainActor
final class AppleHealth: ObservableObject {
    let store = HKHealthStore()
    @Published private(set) var weightKg: Double?
    @Published private(set) var status: String?
    @Published private(set) var latestHeartRate: Int?
    @Published private(set) var restingHeartRate: Int?
    @Published private(set) var activeCaloriesToday: Int?
    @Published private(set) var stepsToday: Int?
    @Published private(set) var distanceToday: Double?
    @Published private(set) var cyclingDistanceToday: Double?
    @Published private(set) var recentWorkouts: [HKWorkout] = []
    @Published private(set) var isSendingPast = false
    @Published var autoExport: Bool {
        didSet { UserDefaults.standard.set(autoExport, forKey: "repulse.appleHealthAutoExport") }
    }
    var onWeightChange: ((Double?) -> Void)?
    var onMirroredWatchPayload: (([String: Any]) -> Void)?
    var onMirroredSessionEnded: (() -> Void)?

    private var mirroredSession: HKWorkoutSession?
    private var mirrorDelegate: MirrorSessionDelegate?

    private let weight = HKQuantityType(.bodyMass)
    private let heart = HKQuantityType(.heartRate)
    private let restingHeart = HKQuantityType(.restingHeartRate)
    private let energy = HKQuantityType(.activeEnergyBurned)
    private let steps = HKQuantityType(.stepCount)
    private let walkDistance = HKQuantityType(.distanceWalkingRunning)
    private let cycleDistance = HKQuantityType(.distanceCycling)
    private let workoutType = HKObjectType.workoutType()
    private let routeType = HKSeriesType.workoutRoute()
    private let sessionMetadataKey = "app.repulse.session-id"
    private var lastWake: String?
    @AppStorage("repulse.appleHealthRequested") private var requested = false

    init() {
        if UserDefaults.standard.object(forKey: "repulse.appleHealthAutoExport") == nil {
            autoExport = true
        } else {
            autoExport = UserDefaults.standard.bool(forKey: "repulse.appleHealthAutoExport")
        }
    }

    var isAvailable: Bool { HKHealthStore.isHealthDataAvailable() }

    var isAuthorizedForWorkouts: Bool {
        guard isAvailable else { return false }
        return store.authorizationStatus(for: workoutType) == .sharingAuthorized
    }

    var isConnected: Bool { requested || isAuthorizedForWorkouts }

    func connect() async {
        guard isAvailable else {
            status = "Apple Health is unavailable on this device."
            return
        }
        do {
            try await store.requestAuthorization(
                toShare: [weight, heart, energy, walkDistance, cycleDistance, workoutType, routeType],
                read: [weight, heart, restingHeart, energy, steps, walkDistance, cycleDistance, workoutType, routeType]
            )
            requested = true
            status = "Connected to Apple Health."
            await refresh()
        } catch {
            status = error.localizedDescription
        }
    }

    func refresh() async {
        guard isConnected, isAvailable else { return }
        let today = Calendar.current.startOfDay(for: .now)
        let sinceToday = HKQuery.predicateForSamples(withStart: today, end: .now, options: .strictStartDate)
        do {
            let kg = try await latest(weight)?.quantity.doubleValue(for: .gramUnit(with: .kilo))
            weightKg = kg.flatMap { (25...350).contains($0) ? $0 : nil }
            let bpm = try await latest(heart)?.quantity.doubleValue(for: .count().unitDivided(by: .minute()))
            latestHeartRate = bpm?.mapToHealthInt()
            let rhr = try await latest(restingHeart)?.quantity.doubleValue(for: .count().unitDivided(by: .minute()))
            restingHeartRate = rhr?.mapToHealthInt()
            onWeightChange?(weightKg)
            activeCaloriesToday = try await total(energy, unit: .kilocalorie(), predicate: sinceToday)?.mapToHealthInt()
            stepsToday = try await total(steps, unit: .count(), predicate: sinceToday)?.mapToHealthInt()
            distanceToday = try await total(walkDistance, unit: .meter(), predicate: sinceToday)
            cyclingDistanceToday = try await total(cycleDistance, unit: .meter(), predicate: sinceToday)
            let workouts = HKSampleQueryDescriptor(
                predicates: [.workout()],
                sortDescriptors: [SortDescriptor(\.endDate, order: .reverse)],
                limit: 3
            )
            recentWorkouts = try await workouts.result(for: store)
        } catch {
            status = error.localizedDescription
        }
    }

    private func total(_ type: HKQuantityType, unit: HKUnit, predicate: NSPredicate) async throws -> Double? {
        let query = HKStatisticsQueryDescriptor(
            predicate: .quantitySample(type: type, predicate: predicate), options: .cumulativeSum
        )
        return try await query.result(for: store)?.sumQuantity()?.doubleValue(for: unit)
    }

    private func latest(_ type: HKQuantityType) async throws -> HKQuantitySample? {
        try await HKSampleQueryDescriptor(
            predicates: [.quantitySample(type: type)], sortDescriptors: [SortDescriptor(\.endDate, order: .reverse)], limit: 1
        ).result(for: store).first
    }

    func writeWeight(_ kg: Double) async {
        guard store.authorizationStatus(for: weight) == .sharingAuthorized else { return }
        let now = Date.now
        let sample = HKQuantitySample(type: weight, quantity: HKQuantity(unit: .gramUnit(with: .kilo), doubleValue: kg), start: now, end: now)
        do {
            try await store.save(sample)
            await refresh()
        } catch { status = error.localizedDescription }
    }

    /// Saves a finished workout to Apple Health with true wall-clock duration, active energy,
    /// distance (walk/run or cycle), heart rate samples, and GPS HKWorkoutRoute (idempotent by session ID).
    func saveWorkout(
        _ workout: HistoryItem,
        calories: Int?,
        hrSamples: [HeartRatePoint] = [],
        route: OutdoorTracking.Route? = nil
    ) async throws -> String {
        guard store.authorizationStatus(for: workoutType) == .sharingAuthorized else {
            return "Allow workout sharing in Apple Health first."
        }
        let predicate = HKQuery.predicateForObjects(withMetadataKey: sessionMetadataKey, allowedValues: [workout.id])
        let existing = try await HKSampleQueryDescriptor(predicates: [.workout(predicate)], sortDescriptors: [], limit: 1).result(for: store)
        guard existing.isEmpty else { return "Already in Apple Health." }
        guard workout.activeSeconds > 0 else { return "There’s no active workout time to save." }

        let config = configuration(for: workout.cardKind)
        let start = workout.date
        let wallEnd = Date(timeIntervalSince1970: Double(workout.endedAtEpochMs) / 1000)
        let minEnd = start.addingTimeInterval(Double(workout.activeSeconds))
        let end = max(wallEnd, minEnd)

        let builder = HKWorkoutBuilder(healthStore: store, configuration: config, device: nil)
        try await builder.beginCollection(at: start)
        do {
            let isOutdoor = ["walk", "run", "cycle"].contains(workout.cardKind)
            var metadata: [String: Any] = [
                sessionMetadataKey: workout.id,
                HKMetadataKeySyncIdentifier: "app.repulse.workout." + workout.id,
                HKMetadataKeySyncVersion: 1,
                HKMetadataKeyIndoorWorkout: !isOutdoor
            ]
            if let calories, calories > 0, workout.activeSeconds > 0 {
                let hours = Double(workout.activeSeconds) / 3600.0
                if let kg = weightKg, kg > 0, hours > 0 {
                    let mets = (Double(calories) / (kg * hours)) + 1.0
                    metadata[HKMetadataKeyAverageMETs] = HKQuantity(unit: .kilocalorie().unitDivided(by: .gramUnit(with: .kilo).unitMultiplied(by: .hour())), doubleValue: mets)
                }
            }
            try await builder.addMetadata(metadata)

            var samples: [HKQuantitySample] = []
            if let calories, calories > 0, store.authorizationStatus(for: energy) == .sharingAuthorized {
                samples.append(HKQuantitySample(type: energy, quantity: HKQuantity(unit: .kilocalorie(), doubleValue: Double(calories)), start: start, end: end))
            }
            let distanceType = workout.cardKind == "cycle" ? cycleDistance : walkDistance
            if workout.meters > 0, store.authorizationStatus(for: distanceType) == .sharingAuthorized {
                samples.append(HKQuantitySample(type: distanceType, quantity: HKQuantity(unit: .meter(), doubleValue: workout.meters), start: start, end: end))
            }
            if !hrSamples.isEmpty, store.authorizationStatus(for: heart) == .sharingAuthorized {
                let bpmUnit = HKUnit.count().unitDivided(by: .minute())
                for pt in hrSamples {
                    let t = Date(timeIntervalSince1970: Double(pt.epochMs) / 1000)
                    if t >= start && t <= end {
                        samples.append(HKQuantitySample(type: heart, quantity: HKQuantity(unit: bpmUnit, doubleValue: Double(pt.bpm)), start: t, end: t))
                    }
                }
            }
            if !samples.isEmpty { try await builder.addSamples(samples) }
            try await builder.endCollection(at: end)
            if let hkWorkout = try await builder.finishWorkout(),
               let route, route.allPoints.count >= 2,
               store.authorizationStatus(for: routeType) == .sharingAuthorized {
                let routeBuilder = HKWorkoutRouteBuilder(healthStore: store, device: nil)
                let locations = route.allPoints.map { $0.toCLLocation() }
                try await routeBuilder.insertRouteData(locations)
                try await routeBuilder.finishRoute(with: hkWorkout, metadata: nil)
            }
            await refresh()
            return "Saved to Apple Health."
        } catch {
            builder.discardWorkout()
            throw error
        }
    }

    /// Batch export all finished workouts not yet in Apple Health (Android HealthConnectScreen parity).
    func sendPastWorkouts(from workoutStore: WorkoutStore) async {
        guard !isSendingPast else { return }
        guard isAuthorizedForWorkouts else {
            status = "Connect Apple Health and allow workout sharing first."
            return
        }
        isSendingPast = true
        defer { isSendingPast = false }
        var saved = 0
        var skipped = 0
        var failed = 0
        for item in workoutStore.history {
            do {
                let hrs = workoutStore.app.heartRateSamples(sessionId: item.id)
                let route = workoutStore.outdoor.route(for: item.id)
                let cal = workoutStore.calories(for: item)
                let result = try await saveWorkout(item, calories: cal, hrSamples: hrs, route: route)
                if result == "Saved to Apple Health." { saved += 1 } else { skipped += 1 }
            } catch {
                failed += 1
            }
        }
        if failed > 0 {
            status = "Saved \(saved), already present \(skipped), \(failed) failed."
        } else if saved > 0 {
            status = "Sent \(saved) workout\(saved == 1 ? "" : "s") to Apple Health (\(skipped) already synced)."
        } else {
            status = "All \(skipped) past workouts are already in Apple Health."
        }
    }

    func wakeWatch(id: String, kind: String) {
        guard lastWake != id, isAvailable else { return }
        lastWake = id
        store.startWatchApp(with: configuration(for: kind)) { _, _ in }
    }

    /// Registers iOS 17+ HealthKit companion mirroring so starting a workout on Apple Watch
    /// wakes REPULSE on iPhone (even in the background) and streams live telemetry + controls.
    func startListeningForWatchMirroring() {
        guard isAvailable else { return }
        store.workoutSessionMirroringStartHandler = { [weak self] session in
            Task { @MainActor [weak self] in
                guard let self else { return }
                let del = MirrorSessionDelegate(
                    onPayload: { [weak self] dict in
                        Task { @MainActor in self?.onMirroredWatchPayload?(dict) }
                    },
                    onEnded: { [weak self] in
                        Task { @MainActor in
                            self?.mirroredSession = nil
                            self?.mirrorDelegate = nil
                            self?.onMirroredSessionEnded?()
                        }
                    }
                )
                self.mirrorDelegate = del
                self.mirroredSession = session
                session.delegate = del
            }
        }
    }

    func sendMirroredControl(_ action: String) {
        guard let session = mirroredSession,
              let data = try? JSONSerialization.data(withJSONObject: ["action": action]) else { return }
        Task { try? await session.sendToRemoteWorkoutSession(data: data) }
    }

    private func configuration(for kind: String) -> HKWorkoutConfiguration {
        let config = HKWorkoutConfiguration()
        config.activityType = switch kind {
        case "walk", "Outdoor walk": .walking
        case "run", "Outdoor run": .running
        case "cycle", "Outdoor cycle": .cycling
        default: .traditionalStrengthTraining
        }
        config.locationType = ["walk", "run", "cycle", "Outdoor walk", "Outdoor run", "Outdoor cycle"].contains(kind) ? .outdoor : .indoor
        return config
    }
}

private final class MirrorSessionDelegate: NSObject, HKWorkoutSessionDelegate {
    let onPayload: ([String: Any]) -> Void
    let onEnded: () -> Void

    init(onPayload: @escaping ([String: Any]) -> Void, onEnded: @escaping () -> Void) {
        self.onPayload = onPayload
        self.onEnded = onEnded
    }

    func workoutSession(_ workoutSession: HKWorkoutSession, didChangeTo toState: HKWorkoutSessionState, from fromState: HKWorkoutSessionState, date: Date) {
        if toState == .ended || toState == .stopped {
            onEnded()
        }
    }

    func workoutSession(_ workoutSession: HKWorkoutSession, didFailWithError error: Error) {
        onEnded()
    }

    func workoutSession(_ workoutSession: HKWorkoutSession, didReceiveDataFromRemoteWorkoutSession data: [Data]) {
        for chunk in data {
            if let dict = try? JSONSerialization.jsonObject(with: chunk) as? [String: Any] {
                onPayload(dict)
            }
        }
    }
}

/// Dedicated Apple Health screen (1:1 parity with Android's HealthConnectScreen.kt).
struct AppleHealthView: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var health: AppleHealth

    var body: some View {
        ScreenScaffold(title: "Apple Health") {
            Hint("REPULSE writes finished workouts, active calories, heart rate, distance and GPS routes to Apple Health, and reads your body weight and daily activity.")

            if !health.isAvailable {
                Panel {
                    Text("Apple Health is unavailable on this device.").font(.headline).foregroundStyle(Palette.text)
                }
            } else if !health.isConnected {
                Panel {
                    Text("Not connected").font(.headline).foregroundStyle(Palette.text)
                    Hint("Connect once to automatically sync finished workouts, routes and body weight.")
                    Button("Connect Apple Health") {
                        Task { await health.connect() }
                    }
                    .buttonStyle(FilledButton())
                }
            } else {
                Panel(highlight: true) {
                    Eyebrow("Connected", accent: true)
                    Toggle(isOn: $health.autoExport) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Save workouts automatically").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                            Text("Exports finished workouts, HR & GPS routes").font(.caption).foregroundStyle(Palette.muted)
                        }
                    }
                    .tint(Palette.mint)

                    Button(health.isSendingPast ? "Sending…" : "Send past workouts") {
                        Task { await health.sendPastWorkouts(from: store) }
                    }
                    .buttonStyle(FilledButton())
                    .disabled(health.isSendingPast)

                    Button("Refresh permissions & data") {
                        Task { await health.connect() }
                    }
                    .buttonStyle(OutlineButton())

                    if let status = health.status { Hint(status) }
                }

                AppleHealthPanel(health: health, weightUnit: store.app.weightUnitSymbol(), showConnectButton: false)
            }
        }
    }
}

struct AppleHealthPanel: View {
    @ObservedObject var health: AppleHealth
    var weightUnit: String = "lb"
    var showConnectButton: Bool = true
    var onOpenScreen: (() -> Void)? = nil

    var body: some View {
        Panel {
            HStack {
                Eyebrow("Apple Health", accent: true)
                Spacer()
                if let onOpenScreen {
                    Button("Manage", action: onOpenScreen).font(.caption.weight(.semibold)).foregroundStyle(Palette.mint)
                }
            }
            if let kg = health.weightKg {
                let display = weightUnit == "kg" ? kg : kg / 0.45359237
                Text("Body weight \(display.formatted(.number.precision(.fractionLength(1)))) \(weightUnit)")
                    .font(.headline).foregroundStyle(Palette.text)
            }
            if let bpm = health.latestHeartRate {
                Label("Most recent heart rate · \(bpm) bpm", systemImage: "heart.fill")
                    .font(.subheadline).foregroundStyle(Palette.text)
            }
            if let rhr = health.restingHeartRate {
                Label("Resting heart rate · \(rhr) bpm", systemImage: "waveform.path.ecg")
                    .font(.subheadline).foregroundStyle(Palette.muted)
            }
            if let calories = health.activeCaloriesToday {
                Label("Active energy today · \(calories) cal", systemImage: "flame.fill")
                    .font(.subheadline).foregroundStyle(Palette.text)
            }
            if let steps = health.stepsToday {
                Label("\(steps) steps today", systemImage: "figure.walk")
                    .font(.subheadline).foregroundStyle(Palette.text)
            }
            if let meters = health.distanceToday, meters > 0 {
                Label("\((meters / 1000).formatted(.number.precision(.fractionLength(2)))) km walked or run today", systemImage: "point.topleft.down.to.point.bottomright.curvepath")
                    .font(.subheadline).foregroundStyle(Palette.text)
            }
            if let cycleM = health.cyclingDistanceToday, cycleM > 0 {
                Label("\((cycleM / 1000).formatted(.number.precision(.fractionLength(2)))) km cycled today", systemImage: "bicycle")
                    .font(.subheadline).foregroundStyle(Palette.text)
            }
            ForEach(health.recentWorkouts, id: \.uuid) { workout in
                HStack {
                    Text(workout.startDate, format: .dateTime.month(.abbreviated).day())
                    Spacer()
                    Text("\(Int(workout.duration / 60)) min workout")
                }
                .font(.caption).foregroundStyle(Palette.muted)
            }
            if showConnectButton && !health.isConnected {
                Button("Connect Apple Health", systemImage: "heart.text.square") {
                    Task { await health.connect() }
                }
                .foregroundStyle(Palette.mint)
            }
            if let status = health.status { Hint(status) }
        }
    }
}

private extension Double {
    func mapToHealthInt() -> Int? {
        guard isFinite, self >= 0, self < Double(Int.max) else { return nil }
        return Int(rounded())
    }
}

struct BodyEnergyPanel: View {
    @ObservedObject var health: AppleHealth
    let manualKg: Double
    let journalKg: Double
    let weightUnit: String
    let calories: Int?
    let edit: () -> Void

    var body: some View {
        let kilograms: Double? = manualKg > 0 ? manualKg : (journalKg > 0 ? journalKg : health.weightKg)
        let divisor = weightUnit == "kg" ? 1.0 : 0.45359237
        Panel {
            HStack(spacing: 8) {
                StatTile(
                    value: kilograms.map { ($0 / divisor).formatted(.number.precision(.fractionLength(1))) } ?? "—",
                    unit: weightUnit,
                    label: "Body weight"
                )
                StatTile(value: calories.map { String($0) } ?? "—", unit: "cal", label: "Active this week")
            }
            if manualKg > 0 {
                Hint("Weight set by hand. Active calories prefer measurements from Apple Watch.")
            } else if journalKg > 0 {
                Hint("Weight from NutriJournal. Active calories prefer measurements from Apple Watch.")
            } else if health.weightKg != nil {
                Hint("Weight from Apple Health. Active calories prefer measurements from Apple Watch.")
            } else {
                Hint("Set your body weight or connect Apple Health to estimate active calories.")
            }
            Button(manualKg > 0 ? "Edit body weight" : "Set body weight", action: edit)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(Palette.mint)
        }
    }
}
