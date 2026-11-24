import Charts
import RepulseCore
import SwiftUI

/// Immersive live workout screen — 1:1 parity with Android's WorkoutScreen.kt + LiveDashboard.kt.
/// Features LiveTimerRing, animated BowflexHero, tick-marked BurnRuler, StatTile grid, 5-min HR chart,
/// full multi-kind SetFields (reps, weight, duration, distance), Up Next queue, and floating TimerPill.
struct LiveWorkoutView: View {
    @EnvironmentObject var store: WorkoutStore
    @State private var rating = false
    @State private var confirmEnd = false
    @State private var pillExpanded = false
    @State private var pickingExercise = false
    @State private var editingWeight = false
    @State private var weightInput = ""

    // Non-rep / external-weight fields
    @State private var extWeightText = ""
    @State private var extWeightUnit = "LB"
    @State private var holdMin = 0
    @State private var holdSec = 30
    @State private var distText = ""
    @State private var distUnit = "KILOMETERS"

    var body: some View {
        if let s = store.live {
            let dashboard = store.dashboard
            let sessionInfo = store.app.bowflex.session()
            let currentItem = sessionInfo?.items.first(where: { $0.current })

            ZStack(alignment: .bottom) {
                ScrollView {
                    LazyVStack(spacing: 16) {
                        // Top bar (glyph back button, title + status, live heart rate)
                        HStack(spacing: 12) {
                            Button { store.screen = nil } label: {
                                GlyphIcon(glyph: activityGlyph(s.cardKind), color: Palette.mint, size: 26)
                                    .frame(width: 52, height: 52)
                                    .background(Palette.mintDeep, in: Circle())
                            }
                            .accessibilityLabel("Back to Workout")
                            VStack(alignment: .leading, spacing: 2) {
                                Text(s.title).font(.headline).foregroundStyle(Palette.text)
                                Text(s.paused ? "Paused" : "In progress")
                                    .font(.subheadline)
                                    .foregroundStyle(s.paused ? Palette.muted : Palette.mint)
                            }
                            Spacer()
                            HStack(spacing: 5) {
                                GlyphIcon(glyph: .heart, color: store.heartRate > 0 ? Palette.coral : Palette.muted, size: 18)
                                Text(store.heartRate > 0 ? "\(store.heartRate)" : "—")
                                    .font(.number(20))
                                    .foregroundStyle(store.heartRate > 0 ? Palette.text : Palette.muted)
                            }
                        }

                        // 1. LiveTimerRing (270° arc: rest lime OR burn-rate mint)
                        TimerRing(state: s, heartRate: store.heartRate, burnRate: dashboard?.rate ?? -1, measured: dashboard?.measured == true)

                        // 2. Strength set label + watch rep counter
                        if !s.setLabel.isEmpty {
                            Text(s.setLabel)
                                .font(.title3.weight(.semibold))
                                .foregroundStyle(Palette.text)
                                .multilineTextAlignment(.center)
                        }
                        if store.liveWatchReps > 0 && !s.isOutdoor {
                            Text("\(store.liveWatchReps) reps · counting on the watch")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(Palette.mint)
                        }

                        // 3. Animated BowflexHero schematic during Bowflex PR3000 workouts
                        if let d = dashboard, !d.bowflexStation.isEmpty {
                            Panel {
                                Pr3000Schematic(
                                    selected: d.bowflexStation,
                                    floorSeated: d.floorSeated,
                                    moving: !s.paused && s.restLeftMs <= 0,
                                    leftRods: store.app.bowflex.rods(side: "LEFT").sorted { $0.nominalLb > $1.nominalLb },
                                    rightRods: store.app.bowflex.rods(side: "RIGHT").sorted { $0.nominalLb > $1.nominalLb },
                                    selectedRods: [],
                                    onToggleRod: nil,
                                    onSelect: { _ in },
                                    onRods: nil,
                                    stations: []
                                )
                                .frame(maxWidth: 280)
                                .frame(maxWidth: .infinity)
                                Text(d.bowflexName).font(.title3.bold()).foregroundStyle(Palette.mint)
                                if !d.bowflexSetLine.isEmpty {
                                    Text(d.bowflexSetLine).font(.subheadline).foregroundStyle(Palette.text)
                                }
                                if !d.bowflexRods.isEmpty {
                                    Hint(d.bowflexRods)
                                }
                            }
                        }

                        if let m = store.message {
                            Text(m).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.mint).multilineTextAlignment(.center)
                                .onAppear { DispatchQueue.main.asyncAfter(deadline: .now() + 3.5) { if store.message == m { store.message = nil } } }
                        }

                        // 4. Tick-marked BurnRuler + 2-column StatTile grid
                        if let dashboard {
                            BurnRuler(rate: dashboard.rate, measured: dashboard.measured)
                            LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                                ForEach(Array(dashboard.tiles.enumerated()), id: \.offset) { _, tile in
                                    StatTile(value: tile.value, unit: tile.unit, label: tile.label)
                                }
                            }
                        }

                        // 5. Outdoor route + controls OR Strength exercise card + RestCard + Up Next
                        if s.isOutdoor {
                            LiveOutdoorRouteView(tracker: store.outdoor, cardKind: s.cardKind)
                        } else {
                            strengthSection(s, dashboard: dashboard, sessionInfo: sessionInfo, currentItem: currentItem)
                        }

                        // 6. 5-minute Heart Rate polyline panel (Android LiveHeartGraph: red line)
                        Panel {
                            HStack {
                                Eyebrow("Heart rate · last 5 min", accent: true)
                                Spacer()
                                if store.heartRate > 0 {
                                    Text("\(store.heartRate) bpm").font(.caption.weight(.bold)).foregroundStyle(Palette.coral)
                                }
                            }
                            if store.pulse.count > 1 {
                                Chart(store.pulse) { point in
                                    LineMark(x: .value("Time", point.date), y: .value("Heart rate", point.bpm))
                                        .foregroundStyle(Palette.coral)
                                        .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                                }
                                .chartYScale(domain: .automatic(includesZero: false))
                                .frame(height: 110)
                            } else {
                                Hint(store.heartRate > 0 ? "Collecting heart rate…" : "Open REPULSE on Apple Watch to see live heart rate here.")
                            }
                        }

                        if !s.freeWeightVolumeText.isEmpty {
                            Hint("Free-weight volume \(s.freeWeightVolumeText)")
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 12)
                    .padding(.bottom, 150)
                }

                // Floating expandable TimerPill (exact Android Motion.kt parity)
                TimerPill(
                    timerStart: Date(timeIntervalSince1970: Double(s.timerStartEpochMs) / 1000),
                    paused: s.paused,
                    pausedText: s.clockText,
                    expanded: $pillExpanded,
                    onPauseResume: { s.paused ? store.resume() : store.pause() }
                ) {
                    SheetAction(label: "End workout", glyph: .close, destructive: true) {
                        pillExpanded = false
                        confirmEnd = true
                    }
                    SheetAction(label: s.paused ? "Resume" : "Pause", glyph: s.paused ? .play : .pause) {
                        pillExpanded = false
                        s.paused ? store.resume() : store.pause()
                    }
                    if !s.isOutdoor {
                        SheetAction(label: "Add exercise", glyph: .plus) {
                            pillExpanded = false
                            pickingExercise = true
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Palette.background.ignoresSafeArea())
            .onAppear { extWeightUnit = store.app.weightUnit() }
            .sheet(isPresented: $rating) { RateSetSheet().presentationDetents([.height(330)]) }
            .sheet(isPresented: $pickingExercise) {
                ExercisePickerSheet(title: "Add exercise") { id in
                    store.report(store.app.addExercise(exerciseId: id))
                }
            }
            .confirmationDialog("End workout?", isPresented: $confirmEnd, titleVisibility: .visible) {
                Button("End workout", role: .destructive) { store.finish() }
            } message: { Text("\(s.title) · \(s.setCount) sets recorded.") }
            .alert("Body weight (\(store.app.weightUnitSymbol()))", isPresented: $editingWeight) {
                TextField("Weight", text: $weightInput).keyboardType(.decimalPad)
                Button("Save") {
                    if let val = Double(weightInput), val > 0 {
                        let kg = store.app.weightUnit() == "KG" ? val : val * 0.45359237
                        store.app.setBodyWeightKg(kg: kg)
                        store.refresh()
                        Task { await store.health.writeWeight(kg) }
                    }
                }
                Button("Cancel", role: .cancel) {}
            }
        } else if let w = store.mirroredWatch {
            MirroredWatchLiveView(watch: w)
        } else {
            VStack(spacing: 16) {
                Text("No workout running").font(.title2.bold()).foregroundStyle(Palette.text)
                Button("Choose a workout") { store.screen = nil }.buttonStyle(FilledButton())
            }
            .padding(24)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Palette.background.ignoresSafeArea())
        }
    }

    @ViewBuilder
    private func strengthSection(_ s: LiveState, dashboard: DashboardInfo?, sessionInfo: SessionInfo?, currentItem: SessionItem?) -> some View {
        if let d = dashboard, !d.bodyWeightText.isEmpty {
            Hint(d.bodyWeightText)
        } else {
            Button("Set your weight to estimate calories") {
                weightInput = ""
                editingWeight = true
            }
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(Palette.mint)
        }

        if s.currentExerciseId.isEmpty {
            Panel {
                Text("Add an exercise to start logging.").font(.headline).foregroundStyle(Palette.text)
                Button("Add exercise") { pickingExercise = true }.buttonStyle(FilledButton())
            }
        } else {
            // Current Exercise Card (30pt radius, matching Android StrengthLive)
            VStack(alignment: .leading, spacing: 14) {
                Text(s.exerciseName).font(.title2.bold()).foregroundStyle(Palette.mint)
                if let currentItem {
                    SetProgressRow(item: currentItem)
                }

                if s.usesRods {
                    Hint("Power Rod sets are logged on the machine screen, where you pick rods.")
                    Button("Open PR3000") { store.screen = .pr3000 }.buttonStyle(FilledButton())
                } else {
                    setEntryFields(s)
                }

                if let currentItem {
                    TargetsEditor(item: currentItem)
                }
                SetList(exerciseId: s.currentExerciseId, kind: s.exerciseKind)
            }
            .padding(20)
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 30))
            .overlay(RoundedRectangle(cornerRadius: 30).stroke(Palette.outlineVariant, lineWidth: 1))

            // Single clean RestCard (no duplicate rest buttons above)
            RestCard()

            // Up Next queue (when > 1 exercise)
            if let items = sessionInfo?.items, items.count > 1 {
                VStack(alignment: .leading, spacing: 8) {
                    Eyebrow("Up next")
                    ForEach(items, id: \.index) { item in
                        HStack(spacing: 12) {
                            Text(String(format: "%02d", item.index + 1))
                                .font(.number(20))
                                .foregroundStyle(item.current ? Palette.mint : Palette.muted)
                                .frame(width: 34, alignment: .leading)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(item.name)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(item.skipped ? Palette.muted : Palette.text)
                                    .strikethrough(item.skipped)
                                Text(item.progressText).font(.caption).foregroundStyle(Palette.muted)
                            }
                            Spacer()
                            Button(item.skipped ? "Unskip" : "Skip") {
                                store.report(store.app.bowflex.setSkipped(index: item.index, skipped: !item.skipped))
                            }
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(Palette.mint)
                        }
                        .padding(14)
                        .background(item.current ? Palette.mintDeep : Palette.card, in: RoundedRectangle(cornerRadius: 22))
                        .overlay(RoundedRectangle(cornerRadius: 22).stroke(item.current ? Palette.mint.opacity(0.5) : Palette.outlineVariant, lineWidth: 1))
                        .contentShape(RoundedRectangle(cornerRadius: 22))
                        .onTapGesture {
                            store.report(store.app.bowflex.selectIndex(index: item.index))
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func setEntryFields(_ s: LiveState) -> some View {
        switch s.exerciseKind {
        case "EXTERNAL_WEIGHT":
            let reps = Int(s.plannedReps)
            RepsStepperRow(reps: reps) { store.setReps($0) }
            HStack(spacing: 8) {
                TextField("Weight", text: $extWeightText)
                    .keyboardType(.decimalPad)
                    .padding(12)
                    .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
                    .foregroundStyle(Palette.text)
                Chip(label: "lb", selected: extWeightUnit == "LB") { extWeightUnit = "LB" }
                Chip(label: "kg", selected: extWeightUnit == "KG") { extWeightUnit = "KG" }
            }
            Button("End set · \(reps) reps") {
                let w = Double(extWeightText) ?? 0
                if store.endSetFull(reps: reps, weight: w, weightUnit: extWeightUnit, durationSec: 0, distance: 0, distanceUnit: "METERS") {
                    rating = true
                }
            }
            .buttonStyle(FilledButton())
            .disabled(s.paused)

        case "TIMED_HOLD":
            NumberStepper(label: "Minutes", value: $holdMin, min: 0)
            NumberStepper(label: "Seconds", value: $holdSec, step: 5, min: 0, max: 59)
            let totalSec = holdMin * 60 + holdSec
            Button("End set · \(formatRest(max(1, totalSec)))") {
                if store.endSetFull(reps: 0, weight: 0, weightUnit: "LB", durationSec: max(1, totalSec), distance: 0, distanceUnit: "METERS") {
                    rating = true
                }
            }
            .buttonStyle(FilledButton())
            .disabled(s.paused)

        case "CARDIO":
            NumberStepper(label: "Minutes", value: $holdMin, min: 0)
            NumberStepper(label: "Seconds", value: $holdSec, step: 15, min: 0, max: 59)
            HStack(spacing: 8) {
                TextField("Distance (optional)", text: $distText)
                    .keyboardType(.decimalPad)
                    .padding(12)
                    .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
                    .foregroundStyle(Palette.text)
                Chip(label: "km", selected: distUnit == "KILOMETERS") { distUnit = "KILOMETERS" }
                Chip(label: "m", selected: distUnit == "METERS") { distUnit = "METERS" }
                Chip(label: "mi", selected: distUnit == "MILES") { distUnit = "MILES" }
            }
            Button("End set") {
                let totalSec = holdMin * 60 + holdSec
                let d = Double(distText) ?? 0
                _ = store.endSetFull(reps: 0, weight: 0, weightUnit: "LB", durationSec: totalSec, distance: d, distanceUnit: distUnit)
            }
            .buttonStyle(FilledButton())
            .disabled(s.paused)

        default:
            let reps = Int(s.plannedReps)
            RepsLogger(state: s) { rating = true }
        }
    }

    private func activityGlyph(_ kind: String) -> Glyph {
        switch kind {
        case "walk": .walk
        case "run": .run
        case "cycle": .cycle
        case "bowflex": .machine
        case "Push-ups": .pushUp
        case "Wall push-ups": .wallPushUp
        default: .custom
        }
    }
}

private struct RepsStepperRow: View {
    let reps: Int
    let onChange: (Int) -> Void
    var body: some View {
        HStack(spacing: 28) {
            Button { onChange(max(1, reps - 1)) } label: {
                Image(systemName: "minus").font(.title2.bold()).foregroundStyle(Palette.mint)
                    .frame(width: 56, height: 56).background(Palette.cardHighest, in: Circle())
            }
            .accessibilityLabel("Fewer reps")
            VStack(spacing: 0) {
                Text("\(reps)").font(.number(56)).foregroundStyle(Palette.text)
                Text("REPS").font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
            }
            Button { onChange(min(999, reps + 1)) } label: {
                Image(systemName: "plus").font(.title2.bold()).foregroundStyle(Palette.mint)
                    .frame(width: 56, height: 56).background(Palette.cardHighest, in: Circle())
            }
            .accessibilityLabel("More reps")
        }
        .frame(maxWidth: .infinity)
        .sensoryFeedback(.selection, trigger: reps)
    }
}

/// 270° ring matching Android's LiveTimerRing: lime rest arc while resting, mint burn-rate arc while active.
struct TimerRing: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let state: LiveState
    var heartRate: Int32 = 0
    var burnRate: Double = -1
    var measured: Bool = false

    var body: some View {
        let resting = state.restLeftMs > 0 && state.restTotalSec > 0
        let fraction: Double = resting
            ? min(1, Double(state.restLeftMs) / (Double(state.restTotalSec) * 1000))
            : (burnRate > 0 ? min(1, burnRate / 20.0) : 0)
        ZStack {
            Circle().trim(from: 0, to: 0.75).rotation(.degrees(135))
                .stroke(Palette.cardHighest, style: StrokeStyle(lineWidth: 16, lineCap: .round))
            Circle().trim(from: 0, to: 0.75 * fraction).rotation(.degrees(135))
                .stroke(resting ? Palette.lime : Palette.mint, style: StrokeStyle(lineWidth: 16, lineCap: .round))
                .animation(reduceMotion ? nil : .linear(duration: 0.25), value: fraction)
            VStack(spacing: 2) {
                HStack(spacing: 4) {
                    GlyphIcon(glyph: .heart, color: heartRate > 0 ? Palette.coral : Palette.muted, size: 16)
                    Text(heartRate > 0 ? "\(heartRate)" : "—").font(.number(20)).foregroundStyle(Palette.muted)
                }
                Text(state.clockText).font(.number(52)).monospacedDigit()
                    .foregroundStyle(state.paused ? Palette.muted : Palette.text)
                if resting {
                    Text("REST \(state.restText)").font(.number(18)).foregroundStyle(Palette.lime)
                        .padding(.horizontal, 12).padding(.vertical, 3).background(Palette.lime.opacity(0.18), in: Capsule())
                } else if state.paused {
                    Text("Paused").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.muted)
                } else if burnRate >= 0 {
                    Text(String(format: "%.1f cal/min%@", burnRate, measured ? "" : " est."))
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(Palette.mint)
                } else {
                    Text("cal/min after a minute")
                        .font(.caption)
                        .foregroundStyle(Palette.muted)
                }
            }
        }
        .frame(width: 250, height: 250)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Time \(state.clockText)" + (resting ? ", rest \(state.restText) left" : "") +
                            (heartRate > 0 ? ", heart rate \(heartRate) beats per minute" : ""))
    }
}

/// The reps for this set with − / +, and End set (log fewer if you stopped early).
private struct RepsLogger: View {
    @EnvironmentObject var store: WorkoutStore
    let state: LiveState
    let onLogged: () -> Void

    var body: some View {
        let reps = Int(state.plannedReps)
        VStack(spacing: 12) {
            RepsStepperRow(reps: reps) { store.setReps($0) }
            Button {
                if store.endSet(reps: reps) { onLogged() }
            } label: {
                Text("End set · \(reps) reps").font(.headline).foregroundStyle(Palette.onPrimary)
                    .frame(maxWidth: .infinity).padding(.vertical, 16).background(Palette.mint, in: Capsule())
            }
            .disabled(state.paused)
            .sensoryFeedback(.success, trigger: state.setsDone)
        }
    }
}

/// "How was that set?" Easy / Normal / Hard, then the next set is adjusted.
private struct RateSetSheet: View {
    @EnvironmentObject var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 12) {
            Text("How was that set?").font(.title2.bold()).padding(.top, 20)
            ForEach([("Easy", "EASY"), ("Normal", "NORMAL"), ("Hard", "HARD")], id: \.1) { label, feel in
                Button { store.rate(feel); dismiss() } label: {
                    Text(label).font(.headline).frame(maxWidth: .infinity).padding(.vertical, 14)
                        .background(Palette.cardHighest, in: Capsule()).foregroundStyle(Palette.text)
                }
            }
            Button("Skip") { dismiss() }.foregroundStyle(Palette.muted)
        }
        .padding(.horizontal, 24)
        .presentationBackground(Palette.card)
    }
}

/// 5, 4, 3, 2, 1 over everything at the end of a rest (the store taps each second).
struct RestCountdownOverlay: View {
    @EnvironmentObject var store: WorkoutStore

    var body: some View {
        if let s = store.live, s.countdown > 0 {
            ZStack {
                Color.black.opacity(0.94).ignoresSafeArea()
                VStack(spacing: 4) {
                    Text("NEXT SET IN").font(.headline).foregroundStyle(Palette.lime)
                    Text("\(s.countdown)").font(.number(200)).foregroundStyle(Palette.text)
                        .id(s.countdown)
                        .transition(.scale(scale: 1.5).combined(with: .opacity))
                }
            }
            .animation(.easeOut(duration: 0.2), value: s.countdown)
            .allowsHitTesting(false)
            .accessibilityLabel("Next set in \(s.countdown)")
        }
    }
}

/// Real-time mirrored workout screen shown on iPhone when a workout is started on Apple Watch Ultra 2.
/// Streams live timer, rest countdown, HR + 5-min HR graph, active calories, Strava-style GPS trail,
/// and two-way Pause / Resume / Skip Rest / End controls.
struct MirroredWatchLiveView: View {
    @EnvironmentObject var store: WorkoutStore
    let watch: WatchLiveSnapshot
    @State private var confirmEnd = false
    @State private var pillExpanded = false

    var body: some View {
        ZStack(alignment: .bottom) {
            ScrollView {
                LazyVStack(spacing: 16) {
                    // Header bar
                    HStack(spacing: 12) {
                        Button { store.screen = nil } label: {
                            Image(systemName: "applewatch")
                                .font(.title2.weight(.bold))
                                .foregroundStyle(Palette.mint)
                                .frame(width: 52, height: 52)
                                .background(Palette.mintDeep, in: Circle())
                        }
                        .accessibilityLabel("Back to Workout")
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 6) {
                                LiveDot(color: watch.paused ? Palette.gold : Palette.mint)
                                Text(watch.paused ? "PAUSED ON APPLE WATCH" : "LIVE ON APPLE WATCH")
                                    .font(.caption.weight(.bold))
                                    .foregroundStyle(watch.paused ? Palette.gold : Palette.mint)
                            }
                            Text(watch.title).font(.headline).foregroundStyle(Palette.text)
                        }
                        Spacer()
                        HStack(spacing: 5) {
                            GlyphIcon(glyph: .heart, color: watch.bpm > 0 ? Palette.coral : Palette.muted, size: 18)
                            Text(watch.bpm > 0 ? "\(watch.bpm)" : "—")
                                .font(.number(20))
                                .foregroundStyle(watch.bpm > 0 ? Palette.text : Palette.muted)
                        }
                    }

                    // Live 270° ring ticking smoothly in real time
                    TimelineView(.periodic(from: .now, by: 0.5)) { ctx in
                        let now = ctx.date
                        let restLeft = (!watch.paused && watch.restEnd != nil) ? max(0, watch.restEnd!.timeIntervalSince(now)) : 0
                        let resting = restLeft > 0 && watch.restTotalSec > 0
                        let fraction: Double = resting
                            ? min(1, restLeft / Double(watch.restTotalSec))
                            : (watch.paused ? 0.35 : 0.78)
                        let elapsedSec = max(0, Int(now.timeIntervalSince(watch.timerStart)))
                        let clockText = watch.paused ? watch.elapsed : formatClock(elapsedSec)

                        ZStack {
                            Circle().trim(from: 0, to: 0.75).rotation(.degrees(135))
                                .stroke(Palette.cardHighest, style: StrokeStyle(lineWidth: 16, lineCap: .round))
                            Circle().trim(from: 0, to: 0.75 * fraction).rotation(.degrees(135))
                                .stroke(resting ? Palette.lime : (watch.paused ? Palette.gold : Palette.mint),
                                        style: StrokeStyle(lineWidth: 16, lineCap: .round))
                            VStack(spacing: 4) {
                                HStack(spacing: 4) {
                                    GlyphIcon(glyph: .heart, color: watch.bpm > 0 ? Palette.coral : Palette.muted, size: 16)
                                    Text(watch.bpm > 0 ? "\(watch.bpm)" : "—").font(.number(20)).foregroundStyle(Palette.muted)
                                }
                                Text(clockText)
                                    .font(.number(52))
                                    .foregroundStyle(watch.paused ? Palette.muted : Palette.text)
                                if resting {
                                    Text("REST \(formatClock(Int(ceil(restLeft))))")
                                        .font(.number(18))
                                        .foregroundStyle(Palette.lime)
                                        .padding(.horizontal, 12).padding(.vertical, 3)
                                        .background(Palette.lime.opacity(0.18), in: Capsule())
                                } else if watch.paused {
                                    Text("Paused").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.gold)
                                } else if !watch.exerciseName.isEmpty {
                                    Text(watch.exerciseName)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(Palette.mint)
                                        .lineLimit(1)
                                }
                            }
                        }
                        .frame(width: 250, height: 250)
                    }

                    if !watch.setLabel.isEmpty {
                        Text(watch.setLabel)
                            .font(.title3.weight(.semibold))
                            .foregroundStyle(Palette.text)
                            .multilineTextAlignment(.center)
                    }

                    // Live stat tiles
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                        StatTile(
                            value: watch.kcal > 0 ? "\(Int(watch.kcal.rounded()))" : "—",
                            unit: "kcal",
                            label: "Active energy"
                        )
                        StatTile(
                            value: watch.bpm > 0 ? "\(watch.bpm)" : "—",
                            unit: "bpm",
                            label: "Heart rate"
                        )
                        if watch.isOutdoor {
                            StatTile(
                                value: String(format: "%.2f", watch.meters / 1000),
                                unit: "km",
                                label: "Distance"
                            )
                            StatTile(
                                value: watch.cardKind == "walk" && watch.steps > 0 ? "\(watch.steps)" : "\(watch.elevationGainM)",
                                unit: watch.cardKind == "walk" && watch.steps > 0 ? "steps" : "m",
                                label: watch.cardKind == "walk" && watch.steps > 0 ? "Steps" : "Climb"
                            )
                        }
                    }

                    // Skip rest pill when resting on Watch
                    if !watch.paused, let end = watch.restEnd, end > .now {
                        Button("Skip rest on Apple Watch") {
                            store.watch.sendWatchControl("skipRest")
                        }
                        .buttonStyle(OutlineButton())
                    }

                    // Strava-style live map when Watch is recording an outdoor workout
                    if watch.isOutdoor {
                        LiveOutdoorRouteView(
                            tracker: store.outdoor,
                            cardKind: watch.cardKind,
                            overrideRoute: store.mirroredWatchRoute,
                            overrideStatus: watch.paused ? "Watch GPS · Paused" : "Apple Watch GPS",
                            overrideElevationM: watch.elevationGainM
                        )
                    }

                    // 5-minute Heart Rate chart
                    Panel {
                        HStack {
                            Eyebrow("Heart rate · last 5 min", accent: true)
                            Spacer()
                            if watch.bpm > 0 {
                                Text("\(watch.bpm) bpm").font(.caption.weight(.bold)).foregroundStyle(Palette.coral)
                            }
                        }
                        if store.mirroredWatchPulse.count > 1 {
                            Chart(store.mirroredWatchPulse) { point in
                                LineMark(x: .value("Time", point.date), y: .value("Heart rate", point.bpm))
                                    .foregroundStyle(Palette.coral)
                                    .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                            }
                            .chartYScale(domain: .automatic(includesZero: false))
                            .frame(height: 110)
                        } else {
                            Hint(watch.bpm > 0 ? "Streaming heart rate from Apple Watch…" : "Waiting for Apple Watch heart rate…")
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 150)
            }

            TimerPill(
                timerStart: watch.timerStart,
                paused: watch.paused,
                pausedText: watch.elapsed,
                expanded: $pillExpanded,
                onPauseResume: { store.watch.sendWatchControl(watch.paused ? "resume" : "pause") }
            ) {
                SheetAction(label: "End workout on Watch", glyph: .close, destructive: true) {
                    pillExpanded = false
                    confirmEnd = true
                }
                SheetAction(label: watch.paused ? "Resume on Watch" : "Pause on Watch", glyph: watch.paused ? .play : .pause) {
                    pillExpanded = false
                    store.watch.sendWatchControl(watch.paused ? "resume" : "pause")
                }
                if !watch.paused, let end = watch.restEnd, end > .now {
                    SheetAction(label: "Skip rest", glyph: .play) {
                        pillExpanded = false
                        store.watch.sendWatchControl("skipRest")
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.background.ignoresSafeArea())
        .confirmationDialog("End workout on Apple Watch?", isPresented: $confirmEnd, titleVisibility: .visible) {
            Button("End & save workout", role: .destructive) {
                store.watch.sendWatchControl("finish")
            }
        } message: {
            Text("\(watch.title) will finish on your Apple Watch and sync to your iPhone.")
        }
    }

    private func formatClock(_ totalSeconds: Int) -> String {
        let h = totalSeconds / 3600
        let m = (totalSeconds % 3600) / 60
        let s = totalSeconds % 60
        return h > 0 ? String(format: "%d:%02d:%02d", h, m, s) : String(format: "%d:%02d", m, s)
    }
}
