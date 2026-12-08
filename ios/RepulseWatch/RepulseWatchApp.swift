import Charts
import HealthKit
import RepulseCore
import MapKit
import SwiftUI
import WatchKit

@main
struct RepulseWatchApp: App {
    @WKApplicationDelegateAdaptor(WorkoutWakeDelegate.self) private var wake
    @StateObject private var store = WatchWorkoutStore.shared

    var body: some Scene {
        WindowGroup {
            WatchRootView()
                .environmentObject(store)
        }
    }
}

final class WorkoutWakeDelegate: NSObject, WKApplicationDelegate {
    func handle(_ workoutConfiguration: HKWorkoutConfiguration) {
        Task { @MainActor in
            WatchWorkoutStore.shared.handlePhoneWake()
        }
    }
}

// MARK: - Root Watch Router

struct WatchRootView: View {
    @EnvironmentObject var store: WatchWorkoutStore

    var body: some View {
        ZStack {
            if let kind = store.pendingStartKind {
                WatchStartCountdown(title: kind) {
                    store.startNow(kind: kind)
                }
            } else if store.live != nil {
                StandaloneLivePager()
            } else if let summary = store.summary {
                WatchSummaryView(summary: summary) { store.summary = nil }
            } else if store.showingPhoneControls, let phone = store.phoneWorkout {
                PhoneMirrorView(phone: phone)
            } else {
                WatchHomeView()
            }
        }
        .background(WatchPalette.black.ignoresSafeArea())
    }
}

// MARK: - Home Screen (Apple Workout style: one full-screen card per workout)

/// What a workout card shows and starts.
struct WatchWorkoutChoice: Identifiable {
    let glyph: WatchGlyph
    let title: String
    let subtitle: String
    let kind: String
    let glow: Color
    var id: String { kind }

    static let all: [WatchWorkoutChoice] = [
        .init(glyph: .machine, title: "Bowflex PR3000", subtitle: "6 exercises · 60s rest", kind: "Bowflex", glow: WatchPalette.lime),
        .init(glyph: .pushUp, title: "Push-ups", subtitle: "3 × 10 · 30s rest", kind: "Push-ups", glow: WatchPalette.lime),
        .init(glyph: .wallPushUp, title: "Wall push-ups", subtitle: "3 × 10 · 30s rest", kind: "Wall push-ups", glow: WatchPalette.lime),
        .init(glyph: .walk, title: "Outdoor walk", subtitle: "GPS · pace · steps", kind: "Outdoor walk", glow: WatchPalette.lime),
        .init(glyph: .run, title: "Outdoor run", subtitle: "GPS · pace · climb", kind: "Outdoor run", glow: WatchPalette.lime),
        .init(glyph: .cycle, title: "Outdoor cycle", subtitle: "GPS · speed · climb", kind: "Outdoor cycle", glow: WatchPalette.lime),
        .init(glyph: .custom, title: "Empty workout", subtitle: "Add any exercise", kind: "Empty workout", glow: WatchPalette.lime),
    ]
}

struct WatchHomeView: View {
    @EnvironmentObject var store: WatchWorkoutStore
    @State private var showingHistory = false

    var body: some View {
        NavigationStack {
            ScrollView(.vertical) {
                LazyVStack(spacing: 0) {
                    if let phone = store.phoneWorkout {
                        WorkoutCardPage(
                            glyph: .custom, title: phone.title,
                            subtitle: phone.paused ? "On iPhone · paused" : "On iPhone",
                            glow: WatchPalette.mint, playSymbol: "iphone",
                            onHistory: { showingHistory = true }
                        ) { store.showingPhoneControls = true }
                        .containerRelativeFrame(.vertical)
                    }
                    ForEach(WatchWorkoutChoice.all) { c in
                        WorkoutCardPage(glyph: c.glyph, title: c.title, subtitle: c.subtitle, glow: c.glow, onHistory: { showingHistory = true }) {
                            store.beginStart(kind: c.kind)
                        }
                        .containerRelativeFrame(.vertical)
                        .scrollTransition { card, phase in
                            card.scaleEffect(phase.isIdentity ? 1 : 0.82).opacity(phase.isIdentity ? 1 : 0.35)
                        }
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging)
            .scrollIndicators(.visible)
            .ignoresSafeArea()
            .background(WatchPalette.black)
            .sheet(isPresented: $showingHistory) { WatchHistoryView() }
        }
    }
}

/// One workout, full screen: a colored glow, the big icon and name, a lime play button and
/// small frosted corner buttons (Apple Workout's start card, with REPULSE's own actions).
private struct WorkoutCardPage: View {
    @EnvironmentObject var store: WatchWorkoutStore
    let glyph: WatchGlyph
    let title: String
    let subtitle: String
    let glow: Color
    var playSymbol = "play.fill"
    let onHistory: () -> Void
    let onPlay: () -> Void

    var body: some View {
        ZStack {
            RadialGradient(colors: [glow.opacity(0.42), glow.opacity(0.10), .clear], center: .init(x: 0.5, y: 0.78), startRadius: 4, endRadius: 170)
                .ignoresSafeArea()
            VStack(spacing: 0) {
                HStack {
                    CornerButton(symbol: "clock.arrow.circlepath", label: "History", action: onHistory)
                    Spacer()
                    CornerButton(
                        symbol: store.health.authorized ? "heart.fill" : "heart.slash",
                        label: store.health.authorized ? "Apple Health connected" : "Connect Apple Health",
                        tint: WatchPalette.coral
                    ) {
                        if !store.health.authorized { Task { await store.health.authorize() } }
                    }
                }
                Spacer(minLength: 2)
                // Lime like the play button; still here, it moves once the workout starts.
                WatchGlyphIcon(glyph: glyph, color: WatchPalette.lime, size: 42)
                Text(title)
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                    .minimumScaleFactor(0.75)
                    .padding(.top, 4)
                Text(subtitle).font(.system(size: 12)).foregroundStyle(WatchPalette.muted).lineLimit(1)
                Spacer(minLength: 2)
                Button(action: onPlay) {
                    Image(systemName: playSymbol)
                        .font(.system(size: 22, weight: .bold))
                        .foregroundStyle(.black)
                        .frame(width: 56, height: 56)
                        .background(WatchPalette.lime, in: Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Start \(title)")
            }
            .padding(.horizontal, 12)
            .padding(.top, 34)
            .padding(.bottom, 16)
        }
    }
}

// MARK: - 4-Page Standalone Live Workout Pager (Wear OS WearLive.kt + Ultra 2 AOD & Crown)

struct StandaloneLivePager: View {
    @EnvironmentObject var store: WatchWorkoutStore
    @Environment(\.isLuminanceReduced) private var aod
    @State private var page = 1
    @State private var showingExercises = false
    @State private var showingRods = false
    @State private var confirmEnd = false
    @State private var feedbackTarget: FeedbackCtx?

    struct FeedbackCtx: Identifiable {
        let id = UUID()
        let exerciseId: String
        let name: String
        let reps: Int
        let rods: [String]
    }

    var body: some View {
        if let s = store.live {
            ZStack {
                if aod {
                    // Apple Watch Ultra 2 Always-On Display dimmed face
                    AlwaysOnWorkoutView(state: s)
                } else {
                    // Like Apple's Workout app: controls on the left, the workout in the middle
                    // (Digital Crown scrolls its views), Now Playing on the right.
                    TabView(selection: $page) {
                        ControlsPage(
                            state: s,
                            onEnd: { store.finishStandalone() },
                            onExercises: { showingExercises = true },
                            onRods: { showingRods = true }
                        )
                        .tag(0)

                        TabView {
                            MainLoggerPage(
                                state: s,
                                onOpenExercises: { showingExercises = true },
                                onOpenRods: { showingRods = true },
                                onLogged: { exId, name, reps, rods in
                                    feedbackTarget = FeedbackCtx(exerciseId: exId, name: name, reps: reps, rods: rods)
                                }
                            )
                            HeartTilePage()
                            if s.isOutdoor {
                                RouteTilePage(state: s)
                            } else {
                                EnergyTilePage(state: s)
                            }
                        }
                        .tabViewStyle(.verticalPage)
                        .tag(1)

                        NowPlayingView()
                            .tag(2)
                    }
                    .tabViewStyle(.page)
                }

                // Full-screen 5-4-3-2-1 rest countdown overlay above all pages
                if s.countdown > 0 && s.restTotalSec > 0 {
                    let frac = Double(s.restLeftMs) / (Double(s.restTotalSec) * 1000)
                    WatchRestOverlay(countdown: Int(s.countdown), fraction: frac)
                }
            }
            .sheet(isPresented: $showingExercises) { WatchExercisesSheet() }
            .sheet(isPresented: $showingRods) { WatchRodsSheet() }
            .sheet(item: $feedbackTarget) { ctx in
                WatchSetFeedbackSheet(ctx: ctx)
            }
            .confirmationDialog("End workout?", isPresented: $confirmEnd, titleVisibility: .visible) {
                Button("End & Save", role: .destructive) { store.finishStandalone() }
                Button("Keep going", role: .cancel) {}
            }
        }
    }
}

/// Dimmed high-legibility Always-On Display face for Apple Watch Ultra 2.
private struct AlwaysOnWorkoutView: View {
    @EnvironmentObject var store: WatchWorkoutStore
    let state: LiveState

    var body: some View {
        VStack(spacing: 6) {
            Text(state.title).font(.caption2).foregroundStyle(WatchPalette.muted).lineLimit(1)
            Text(state.clockText).font(.watchNumber(38)).foregroundStyle(WatchPalette.text.opacity(0.85))
            if state.restLeftMs > 0 {
                Text("REST \(state.restText)").font(.watchNumber(20)).foregroundStyle(WatchPalette.lime.opacity(0.85))
            } else if !state.setLabel.isEmpty {
                Text(state.setLabel).font(.caption2).foregroundStyle(WatchPalette.mint.opacity(0.8)).lineLimit(1)
            }
            if let bpm = store.health.bpm {
                HStack(spacing: 4) {
                    WatchGlyphIcon(glyph: .heart, color: WatchPalette.coral.opacity(0.75), size: 14)
                    Text("\(bpm)").font(.watchNumber(20)).foregroundStyle(WatchPalette.text.opacity(0.8))
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(WatchPalette.black)
    }
}

// MARK: Page 0 — Controls (Workout-style tinted pill grid)

private struct ControlsPage: View {
    @EnvironmentObject var store: WatchWorkoutStore
    let state: LiveState
    let onEnd: () -> Void
    let onExercises: () -> Void
    let onRods: () -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .center, spacing: 4) {
                Text(shortTitle(state.title))
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(WatchPalette.lime)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .trailing)
                LazyVGrid(columns: [GridItem(.fixed(80), spacing: 9), GridItem(.fixed(80), spacing: 9)], spacing: 6) {
                    PillAction(symbol: "xmark", label: "End", tint: WatchPalette.red, action: onEnd)
                    PillAction(symbol: state.paused ? "play.fill" : "pause.fill", label: state.paused ? "Resume" : "Pause", tint: WatchPalette.timer) {
                        state.paused ? store.resume() : store.pause()
                    }
                    if !state.isOutdoor {
                        PillAction(symbol: "forward.end.fill", label: "Next", tint: WatchPalette.lime) { store.nextExercise() }
                        PillAction(symbol: "plus", label: "Exercises", tint: WatchPalette.text, action: onExercises)
                    }
                    if state.restLeftMs > 0 {
                        PillAction(symbol: "forward.fill", label: "Skip rest", tint: WatchPalette.mint) { store.skipRest() }
                    }
                    if state.usesRods {
                        PillAction(symbol: "dumbbell.fill", label: "Rods", tint: WatchPalette.mint, action: onRods)
                    }
                    PillAction(symbol: "drop.fill", label: "Lock", tint: WatchPalette.blue) {
                        WKInterfaceDevice.current().enableWaterLock()
                    }
                }
            }
            .padding(.horizontal, 6)
        }
        .background(WatchPalette.black)
    }
}

// MARK: Page 1 — Main Logger (Strength with Digital Crown + Rods + Wrist Reps OR Outdoor Cardio)

private struct MainLoggerPage: View {
    @EnvironmentObject var store: WatchWorkoutStore
    let state: LiveState
    let onOpenExercises: () -> Void
    let onOpenRods: () -> Void
    let onLogged: (_ exerciseId: String, _ name: String, _ reps: Int, _ rods: [String]) -> Void

    @State private var crownReps: Double = 10
    @FocusState private var crownFocused: Bool
    /// The Digital Crown scrolls the workout views; tapping the rep count hands it to reps.
    @State private var editingReps = false

    private let repCountExercises: Set<String> = [
        "ex.bw.push_up", "ex.bw.wall_push_up",
        "ex.pr3000.chest_press", "ex.pr3000.floor_seated_row",
        "ex.pr3000.seated_row", "ex.pr3000.lat_pulldown"
    ]

    var body: some View {
        let resting = state.restLeftMs > 0 && state.restTotalSec > 0
        ZStack {
            if resting {
                EdgeRing(fraction: Double(state.restLeftMs) / (Double(state.restTotalSec) * 1000), color: WatchPalette.lime, lineWidth: 6)
            }
            if state.isOutdoor {
                outdoorBody
            } else {
                strengthBody(resting: resting)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(WatchPalette.black)
        .onAppear {
            crownReps = Double(store.plannedReps)
        }
        .onChange(of: store.plannedReps) { _, val in
            if Int(crownReps.rounded()) != val { crownReps = Double(val) }
        }
    }

    private var glyph: WatchGlyph {
        switch state.cardKind {
        case "walk": .walk
        case "run": .run
        case "cycle": .cycle
        case "bowflex": .machine
        case "Push-ups": .pushUp
        case "Wall push-ups": .wallPushUp
        default: .custom
        }
    }

    private var timer: some View {
        WorkoutTimer(startEpochMs: state.timerStartEpochMs, paused: state.paused, pausedText: state.clockText, size: 30)
    }

    private var heartRow: some View {
        let bpm = store.health.bpm
        return HStack(spacing: 4) {
            Text(bpm.map(String.init) ?? "--").font(.watchNumber(32)).foregroundStyle(WatchPalette.text)
            BeatingHeart(bpm: bpm, size: 18)
            if let bpm {
                let zone = HeartRateZone.forBpm(bpm)
                Text("ZONE \(zone.number)").font(.system(size: 10, weight: .bold)).foregroundStyle(zone.color)
            }
            Spacer(minLength: 0)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel(bpm.map { "Heart rate \($0)" } ?? "Heart rate measuring")
    }

    @ViewBuilder
    private func strengthBody(resting: Bool) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            WorkoutBadge(glyph: glyph, color: WatchPalette.lime, animated: !state.paused)
            timer

            // Tappable exercise name and set dots
            Button(action: onOpenExercises) {
                HStack(spacing: 3) {
                    Text(state.exerciseName).font(.system(size: 14, weight: .bold)).foregroundStyle(WatchPalette.mint).lineLimit(1)
                    Image(systemName: "chevron.right").font(.system(size: 10, weight: .bold)).foregroundStyle(WatchPalette.mint)
                }
            }
            .buttonStyle(.plain)
            if state.setsTarget > 0 {
                WatchSetDots(done: Int(state.setsDone), target: Int(state.setsTarget))
            } else if state.setCount > 0 {
                Text("\(state.setCount) SETS").font(.system(size: 10, weight: .bold)).foregroundStyle(WatchPalette.muted)
            }

            if resting {
                Button { store.skipRest() } label: {
                    MetricRow(value: state.restText, label: "Rest\ntap to skip", color: WatchPalette.lime, size: 34)
                }
                .buttonStyle(.plain)
            } else if state.usesReps {
                HStack(spacing: 8) {
                    Text("\(store.plannedReps)")
                        .font(.watchNumber(42))
                        .foregroundStyle(editingReps ? .black : .white)
                        .padding(.horizontal, editingReps ? 8 : 0)
                        .background(editingReps ? WatchPalette.lime : .clear, in: RoundedRectangle(cornerRadius: 10))
                        .focusable(editingReps)
                        .focused($crownFocused)
                        .digitalCrownRotation(
                            $crownReps, from: 1, through: 999, by: 1,
                            sensitivity: .medium, isContinuous: false, isHapticFeedbackEnabled: true
                        )
                        .onChange(of: crownReps) { _, v in
                            let rounded = max(1, min(999, Int(v.rounded())))
                            if rounded != store.plannedReps {
                                store.plannedReps = rounded
                                store.app.setPlannedReps(reps: Int32(rounded))
                            }
                        }
                        .onTapGesture {
                            editingReps.toggle()
                            crownFocused = editingReps
                        }
                        .accessibilityLabel("\(store.plannedReps) reps")
                        .accessibilityHint(editingReps ? "Turn the Digital Crown to change" : "Tap, then turn the Digital Crown to change")
                    Text(editingReps ? "REPS\nCROWN" : "REPS\nTAP TO SET")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(editingReps ? WatchPalette.lime : WatchPalette.text)
                    Spacer(minLength: 0)
                    Button {
                        editingReps = false
                        crownFocused = false
                        store.logCurrentSet(onLogged: onLogged)
                    } label: {
                        Image(systemName: "checkmark")
                            .font(.system(size: 20, weight: .bold))
                            .foregroundStyle(.black)
                            .frame(width: 44, height: 44)
                            .background(WatchPalette.lime, in: Circle())
                    }
                    .buttonStyle(.plain)
                    .disabled(state.paused)
                    .accessibilityLabel("Log set")
                }

                HStack(spacing: 6) {
                    // PR3000 Power Rods
                    if state.usesRods {
                        let l = store.app.bowflex.sideTotal(side: "LEFT", rodIds: Array(store.selectedRods))
                        let r = store.app.bowflex.sideTotal(side: "RIGHT", rodIds: Array(store.selectedRods))
                        Button(action: onOpenRods) {
                            Text(l + r > 0 ? "L \(l) · R \(r) lb" : "Set rods")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(WatchPalette.mint)
                                .padding(.horizontal, 10).padding(.vertical, 4)
                                .background(WatchPalette.mint.opacity(0.18), in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                    // Wrist rep auto-counter on supported exercises
                    if repCountExercises.contains(state.currentExerciseId), store.motion.canCountReps, !state.paused {
                        Button {
                            if store.motion.counting {
                                let c = store.motion.stopRepCounting()
                                if c > 0 { store.plannedReps = c }
                            } else {
                                store.motion.startRepCounting()
                            }
                        } label: {
                            Text(store.motion.counting ? "Counting \(store.motion.reps)" : "Count reps")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(store.motion.counting ? .black : WatchPalette.lime)
                                .padding(.horizontal, 10).padding(.vertical, 4)
                                .background(store.motion.counting ? WatchPalette.lime : WatchPalette.lime.opacity(0.18), in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
            } else {
                Text("Tap the exercise to choose").font(.system(size: 12)).foregroundStyle(WatchPalette.muted)
            }

            HStack(spacing: 10) {
                MetricRow(value: store.health.kcal.map { "\(Int($0.rounded()))" } ?? "0", label: "ACTIVE\nCAL", size: 24)
                    .fixedSize()
                heartRow
            }

            if let flash = store.flashMessage {
                Text(flash).font(.system(size: 11, weight: .bold)).foregroundStyle(WatchPalette.lime).lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .padding(.leading, 14)
        .padding(.trailing, 10)
        .padding(.top, 10)
        .ignoresSafeArea(edges: .top)
    }

    @ViewBuilder
    private var outdoorBody: some View {
        let meters = store.health.route.meters
        let elapsedSec = max(1, Int(state.elapsedMs / 1000))
        VStack(alignment: .leading, spacing: 0) {
            WorkoutBadge(glyph: glyph, color: WatchPalette.lime, animated: !state.paused)
            WorkoutTimer(startEpochMs: state.timerStartEpochMs, paused: state.paused, pausedText: state.clockText, size: 34)
            // Workout's order: active calories, heart rate, pace (or speed), distance.
            MetricRow(value: store.health.kcal.map { "\(Int($0.rounded()))" } ?? "0", label: "ACTIVE\nCAL", size: 32)
            heartRow
            if state.cardKind == "cycle" {
                MetricRow(value: meters > 0 ? String(format: "%.1f", meters * 3.6 / Double(elapsedSec)) : "--", label: "AVERAGE\nKM/H", size: 32)
            } else {
                let paceSec = meters > 20 ? Int(Double(elapsedSec) * 1000.0 / meters) : 0
                MetricRow(value: paceSec > 0 ? String(format: "%d'%02d\"", paceSec / 60, paceSec % 60) : "--'--\"", label: "AVERAGE\nPACE", size: 32)
            }
            MetricRow(value: meters >= 1000 ? String(format: "%.2fKM", meters / 1000) : "\(Int(meters))M", size: 32)
            HStack(spacing: 10) {
                if state.cardKind == "walk" && store.motion.steps > 0 {
                    Text("\(store.motion.steps) STEPS").font(.system(size: 10, weight: .bold)).foregroundStyle(WatchPalette.muted)
                }
                if store.health.elevationGainM > 0 {
                    Text("↑ \(store.health.elevationGainM) M").font(.system(size: 10, weight: .bold)).foregroundStyle(WatchPalette.mint)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .padding(.leading, 14)
        .padding(.trailing, 10)
        .padding(.top, 10)
        .ignoresSafeArea(edges: .top)
    }
}

// MARK: Page 2A — Energy Tile (Strength burn-rate gauge, WearDashboard.kt parity)

private struct EnergyTilePage: View {
    @EnvironmentObject var store: WatchWorkoutStore
    let state: LiveState

    var body: some View {
        let d = store.dashboard
        let rate = d?.rate ?? -1
        let activeCal = Int(d?.activeKcal ?? 0)
        let measured = d?.measured == true
        let frac = rate > 0 ? min(1.0, rate / 20.0) : 0

        VStack(alignment: .leading, spacing: 4) {
            WorkoutTimer(startEpochMs: state.timerStartEpochMs, paused: state.paused, pausedText: state.clockText, size: 26)
            MetricRow(value: (measured ? "" : "~") + "\(activeCal)", label: "ACTIVE\nCAL", color: WatchPalette.pink, size: 34)
            if let total = store.health.totalKcal {
                MetricRow(value: "\(Int(total.rounded()))", label: "TOTAL\nCAL", color: WatchPalette.pink, size: 24)
            }
            MetricRow(value: rate >= 0 ? String(format: "%.1f", rate) : "--", label: "CAL\nPER MIN", color: WatchPalette.lime, size: 26)
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    Capsule().fill(WatchPalette.lime.opacity(0.18))
                    Capsule().fill(WatchPalette.lime).frame(width: max(6, g.size.width * frac))
                }
            }
            .frame(height: 6)
            Text(rate >= 0 ? "BURN RATE · 0–20 CAL/MIN" : "BURN RATE AFTER A MINUTE")
                .font(.system(size: 10, weight: .bold))
                .foregroundStyle(WatchPalette.muted)
        }
        .padding(.horizontal, 8)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .background(WatchPalette.black)
    }
}

// MARK: Page 2B — Route Tile (Live Ultra 2 GPS trail Canvas, WearDashboard.kt parity)

private struct RouteTilePage: View {
    @EnvironmentObject var store: WatchWorkoutStore
    let state: LiveState
    @State private var camera: MapCameraPosition = .userLocation(fallback: .automatic)

    var body: some View {
        let route = store.health.route
        let planned = store.followRoute?.points.map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) } ?? []
        VStack(spacing: 3) {
            ZStack(alignment: .top) {
                Map(position: $camera) {
                    if planned.count > 1 {
                        MapPolyline(coordinates: planned)
                            .stroke(.black.opacity(0.55), style: StrokeStyle(lineWidth: 7, lineCap: .round, lineJoin: .round))
                        MapPolyline(coordinates: planned)
                            .stroke(.white, style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round))
                    }
                    ForEach(Array(route.segments.enumerated()), id: \.offset) { _, seg in
                        if seg.count > 1 {
                            MapPolyline(coordinates: seg.map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) })
                                .stroke(WatchPalette.mint, style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round))
                        }
                    }
                    if let last = route.allPoints.last {
                        Annotation("", coordinate: CLLocationCoordinate2D(latitude: last.latitude, longitude: last.longitude)) {
                            Circle().fill(.white).frame(width: 12, height: 12)
                                .overlay(Circle().fill(WatchPalette.mint).frame(width: 8, height: 8))
                        }
                    }
                }
                .mapStyle(.standard(emphasis: .muted))
                .mapControlVisibility(.hidden)
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .onChange(of: route.allPoints.count) { _, _ in
                    if let last = route.allPoints.last {
                        camera = .region(MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: last.latitude, longitude: last.longitude), latitudinalMeters: 350, longitudinalMeters: 350))
                    }
                }
                if let banner = followText {
                    Text(banner.text)
                        .font(.caption2.bold())
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .foregroundStyle(banner.off ? .black : .white)
                        .padding(.horizontal, 8).padding(.vertical, 3)
                        .background(banner.off ? WatchPalette.lime : .black.opacity(0.7), in: Capsule())
                        .padding(.top, 4)
                }
            }
            .frame(maxHeight: .infinity)
            HStack(spacing: 8) {
                Text(String(format: "%.2f km", route.meters / 1000)).font(.watchNumber(18)).foregroundStyle(.white)
                if store.health.elevationGainM > 0 {
                    Text("↑\(store.health.elevationGainM)m").font(.caption2.bold()).foregroundStyle(WatchPalette.mint)
                }
                if let kcal = store.health.kcal {
                    Text("\(Int(kcal.rounded())) cal").font(.caption2).foregroundStyle(WatchPalette.lime)
                }
            }
        }
        .padding(4)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(WatchPalette.black)
    }

    private var followText: (text: String, off: Bool)? {
        guard let r = store.followRoute else { return nil }
        guard let st = store.follow else { return ("\(r.name) · go to start", false) }
        if st.finished { return ("Route complete! 🎉", false) }
        if st.offRoute { return (String(format: "Off route · %.0f m", st.distanceFromRouteM), true) }
        return (String(format: "%.2f km to go · %d%%", st.remainingM / 1000, st.percent), false)
    }
}

// MARK: Page 3 — Heart Rate Tile (Live BPM + Zone + 3-Min Sparkline)

private struct HeartTilePage: View {
    @EnvironmentObject var store: WatchWorkoutStore

    var body: some View {
        let history = store.health.hrHistory
        let lo = history.map(\.bpm).min()
        let hi = history.map(\.bpm).max()

        VStack(alignment: .leading, spacing: 2) {
            if let live = store.live {
                WorkoutTimer(startEpochMs: live.timerStartEpochMs, paused: live.paused, pausedText: live.clockText, size: 26)
            }
            HStack(spacing: 4) {
                Text(store.health.bpm.map(String.init) ?? "--").font(.watchNumber(40)).foregroundStyle(WatchPalette.red)
                BeatingHeart(bpm: store.health.bpm, size: 22)
                Text("BPM").font(.system(size: 10, weight: .bold)).foregroundStyle(WatchPalette.red)
                Spacer(minLength: 0)
            }
            if let bpm = store.health.bpm {
                let zone = HeartRateZone.forBpm(bpm)
                Text(zone.label.uppercased())
                    .font(.system(size: 10, weight: .bold))
                    .foregroundStyle(.black)
                    .padding(.horizontal, 8).padding(.vertical, 2)
                    .background(zone.color, in: Capsule())
            }
            if history.count >= 2 {
                Chart(history) { pt in
                    LineMark(x: .value("Time", pt.date), y: .value("BPM", pt.bpm))
                        .foregroundStyle(WatchPalette.red)
                        .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round))
                }
                .chartXAxis(.hidden)
                .chartYAxis(.hidden)
                .chartYScale(domain: .automatic(includesZero: false))
                .frame(height: 54)
            }
            Text(lo != nil && hi != nil ? "LAST 3 MIN · \(lo!)–\(hi!)" : "MEASURING HEART RATE…")
                .font(.system(size: 10, weight: .bold))
                .foregroundStyle(WatchPalette.muted)
        }
        .padding(.horizontal, 8)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .background(WatchPalette.black)
    }
}

// MARK: - On-Watch Power Rod Picker (Wear OS RodScreen parity)

private struct WatchRodsSheet: View {
    @EnvironmentObject var store: WatchWorkoutStore
    @Environment(\.dismiss) private var dismiss
    @State private var side = "LEFT"

    var body: some View {
        let api = store.app.bowflex
        let leftTotal = api.sideTotal(side: "LEFT", rodIds: Array(store.selectedRods))
        let rightTotal = api.sideTotal(side: "RIGHT", rodIds: Array(store.selectedRods))

        ScrollView {
            VStack(spacing: 8) {
                HStack(spacing: 6) {
                    sideButton("L \(leftTotal)", active: side == "LEFT") { side = "LEFT" }
                    sideButton("R \(rightTotal)", active: side == "RIGHT") { side = "RIGHT" }
                }

                ForEach(api.rods(side: side), id: \.id) { rod in
                    let on = store.selectedRods.contains(rod.id)
                    Button {
                        if on { store.selectedRods.remove(rod.id) } else { store.selectedRods.insert(rod.id) }
                    } label: {
                        HStack {
                            Text(rod.label).font(.system(size: 14, weight: .semibold))
                            Spacer()
                            Image(systemName: on ? "checkmark.circle.fill" : "circle")
                                .foregroundStyle(on ? WatchPalette.lime : WatchPalette.muted)
                        }
                        .padding(.horizontal, 12).frame(minHeight: 40)
                        .background(on ? WatchPalette.mintDeep : WatchPalette.card, in: RoundedRectangle(cornerRadius: 18))
                    }
                    .buttonStyle(.plain)
                }

                Button("Mirror \(side == "LEFT" ? "L → R" : "R → L")") {
                    let r = api.mirror(from: side, rodIds: Array(store.selectedRods))
                    store.selectedRods = Set(r.rodIds)
                }
                .tint(WatchPalette.mint)

                if let exId = store.live?.currentExerciseId, let last = api.lastUsed(exerciseId: exId), last.available {
                    Button("Use last (\(last.summary))") {
                        store.selectedRods = Set(last.rodIds)
                    }
                    .font(.caption2)
                }

                ForEach(api.presets(), id: \.key) { p in
                    Button(p.title) {
                        let r = api.applyPreset(id: p.key)
                        if r.message.isEmpty { store.selectedRods = Set(r.rodIds) }
                    }
                    .font(.caption2)
                }

                Button("Clear both", role: .destructive) { store.selectedRods = [] }
                Button("Done") { dismiss() }.tint(WatchPalette.lime)
            }
            .padding(.horizontal, 4)
        }
    }

    private func sideButton(_ title: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(active ? .black : WatchPalette.text)
                .frame(maxWidth: .infinity, minHeight: 34)
                .background(active ? WatchPalette.mint : WatchPalette.cardHigh, in: Capsule())
        }
        .buttonStyle(.plain)
    }
}

// MARK: - On-Watch Exercise Switcher & Catalog (Wear OS ExercisesScreen + CatalogScreen parity)

private struct WatchExercisesSheet: View {
    @EnvironmentObject var store: WatchWorkoutStore
    @Environment(\.dismiss) private var dismiss
    @State private var adding = false

    var body: some View {
        let items = store.app.bowflex.session()?.items ?? []
        ScrollView {
            VStack(spacing: 6) {
                Text("Exercises").font(.headline).foregroundStyle(WatchPalette.mint)
                ForEach(items, id: \.index) { item in
                    Button {
                        _ = store.app.bowflex.selectIndex(index: item.index)
                        store.refresh()
                        dismiss()
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 1) {
                                Text(item.name).font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(item.current ? WatchPalette.mint : WatchPalette.text)
                                    .lineLimit(1)
                                Text(item.progressText).font(.system(size: 10)).foregroundStyle(WatchPalette.muted)
                            }
                            Spacer()
                            if item.current { WatchGlyphIcon(glyph: .check, color: WatchPalette.lime, size: 14) }
                        }
                        .padding(.horizontal, 12).frame(minHeight: 44)
                        .background(item.current ? WatchPalette.mintDeep : WatchPalette.card, in: RoundedRectangle(cornerRadius: 20))
                    }
                    .buttonStyle(.plain)
                }
                Button("Add exercise") { adding = true }.tint(WatchPalette.lime)
            }
            .padding(.horizontal, 4)
        }
        .sheet(isPresented: $adding) {
            ScrollView {
                VStack(spacing: 6) {
                    Text("Add exercise").font(.headline).foregroundStyle(WatchPalette.mint)
                    ForEach(store.app.bowflex.catalog().filter(\.usesReps), id: \.id) { ex in
                        Button {
                            _ = store.app.addExercise(exerciseId: ex.id)
                            store.refresh()
                            adding = false
                            dismiss()
                        } label: {
                            Text(ex.name).font(.system(size: 13, weight: .semibold)).foregroundStyle(WatchPalette.text)
                                .frame(maxWidth: .infinity, minHeight: 40, alignment: .leading)
                                .padding(.horizontal, 12)
                                .background(WatchPalette.card, in: RoundedRectangle(cornerRadius: 18))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 4)
            }
        }
    }
}

// MARK: - On-Watch Set Feel Coach Sheet (Wear OS WatchSetFeedback parity)

private struct WatchSetFeedbackSheet: View {
    @EnvironmentObject var store: WatchWorkoutStore
    @Environment(\.dismiss) private var dismiss
    let ctx: StandaloneLivePager.FeedbackCtx

    var body: some View {
        VStack(spacing: 8) {
            Text("How was it?").font(.headline).foregroundStyle(WatchPalette.text)
            ForEach([("Easy", "EASY", WatchPalette.cardHigh, WatchPalette.mint),
                     ("Normal", "NORMAL", WatchPalette.lime, Color.black),
                     ("Hard", "HARD", WatchPalette.cardHigh, WatchPalette.coral)], id: \.1) { label, feel, bg, fg in
                Button {
                    let s = store.app.bowflex.suggest(exerciseId: ctx.exerciseId, reps: Int32(ctx.reps), rodIds: ctx.rods, feel: feel)
                    store.applySuggestion(s)
                    dismiss()
                } label: {
                    Text(label).font(.system(size: 15, weight: .bold)).foregroundStyle(fg)
                        .frame(maxWidth: .infinity, minHeight: 40)
                        .background(bg, in: Capsule())
                }
                .buttonStyle(.plain)
            }
            Button("Skip") { dismiss() }.font(.caption).foregroundStyle(WatchPalette.muted)
        }
        .padding(.horizontal, 8)
    }
}

// MARK: - Watch History Sheet

private struct WatchHistoryView: View {
    @EnvironmentObject var store: WatchWorkoutStore
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 6) {
                Text("History").font(.headline).foregroundStyle(WatchPalette.mint).padding(.horizontal, 4)
                if store.history.isEmpty {
                    Text("Finished watch workouts appear here.").font(.caption).foregroundStyle(WatchPalette.muted)
                } else {
                    ForEach(store.history.prefix(20), id: \.id) { w in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(w.title).font(.system(size: 14, weight: .semibold)).foregroundStyle(WatchPalette.text)
                            let hrPart = w.avgHr > 0 ? " · ♥ \(w.avgHr)" : ""
                            Text("\(w.durationText) · \(w.sets) sets\(hrPart)").font(.caption2).foregroundStyle(WatchPalette.muted)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(10)
                        .background(WatchPalette.card, in: RoundedRectangle(cornerRadius: 18))
                    }
                }
            }
            .padding(.horizontal, 4)
        }
    }
}

// MARK: - iPhone Mirror Companion View (Wear OS PhoneWorkoutScreen parity)

private struct PhoneMirrorView: View {
    @EnvironmentObject var store: WatchWorkoutStore
    let phone: PhoneWorkoutSnapshot
    @State private var confirmEnd = false

    private var glyph: WatchGlyph {
        switch phone.kind {
        case "walk": .walk
        case "run": .run
        case "cycle": .cycle
        case "bowflex": .machine
        case "Push-ups": .pushUp
        case "Wall push-ups": .wallPushUp
        default: .custom
        }
    }

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { ctx in
            let restLeft = (!phone.paused ? phone.restEnd.map { Int(ceil($0.timeIntervalSince(ctx.date))) } : nil) ?? 0
            ZStack {
                ScrollView {
                    VStack(spacing: 8) {
                        HStack(spacing: 8) {
                            WorkoutBadge(glyph: glyph, color: WatchPalette.lime, animated: !phone.paused)
                            VStack(alignment: .leading, spacing: 1) {
                                Text("ON IPHONE").font(.system(size: 10, weight: .bold)).foregroundStyle(WatchPalette.mint)
                                Text(shortTitle(phone.title)).font(.system(size: 14, weight: .bold)).foregroundStyle(WatchPalette.text).lineLimit(1)
                            }
                            Spacer()
                            Button { store.showingPhoneControls = false } label: {
                                Image(systemName: "chevron.left").font(.caption).foregroundStyle(WatchPalette.muted)
                            }
                            .buttonStyle(.plain)
                        }

                        if phone.paused {
                            Text(phone.elapsed.isEmpty ? "Paused" : phone.elapsed).font(.watchNumber(32)).foregroundStyle(WatchPalette.muted)
                        } else {
                            Text(phone.start, style: .timer).font(.watchNumber(32)).foregroundStyle(WatchPalette.lime)
                        }

                        if restLeft > 0, let end = phone.restEnd {
                            Text(end, style: .timer)
                                .font(.watchNumber(22)).foregroundStyle(.black)
                                .padding(.horizontal, 12).padding(.vertical, 3)
                                .background(WatchPalette.lime, in: Capsule())
                        }

                        if !phone.set.isEmpty {
                            Text(phone.set).font(.caption).foregroundStyle(WatchPalette.muted).multilineTextAlignment(.center)
                        }

                        HStack(spacing: 12) {
                            if let bpm = store.health.bpm {
                                HStack(spacing: 3) {
                                    WatchGlyphIcon(glyph: .heart, color: WatchPalette.coral, size: 14)
                                    Text("\(bpm)").font(.watchNumber(22)).foregroundStyle(.white)
                                }
                            }
                            if let kcal = store.health.kcal {
                                Text("\(Int(kcal.rounded())) cal").font(.caption.bold()).foregroundStyle(WatchPalette.lime)
                            }
                        }

                        if phone.target > 0, !phone.paused, restLeft <= 0, store.motion.canCountReps {
                            Button {
                                if store.motion.counting {
                                    _ = store.motion.stopRepCounting()
                                } else {
                                    store.motion.startRepCounting(
                                        target: phone.target,
                                        onLiveCount: { reps in
                                            store.sendMetricsToPhone(id: phone.id, bpm: store.health.bpm.map(Double.init), kcal: store.health.kcal, liveReps: reps)
                                        },
                                        onAutoComplete: { reps in
                                            store.sendPhoneAction("completeSet", extra: [
                                                "exercise": phone.exercise,
                                                "setCount": phone.setCount,
                                                "reps": reps
                                            ])
                                        }
                                    )
                                }
                            } label: {
                                Text(store.motion.counting ? "Counting \(store.motion.reps)/\(phone.target)" : "Count \(phone.target) reps")
                                    .font(.caption.bold())
                                    .foregroundStyle(.black)
                                    .frame(maxWidth: .infinity, minHeight: 36)
                                    .background(WatchPalette.mint, in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }

                        HStack(spacing: 12) {
                            WatchRoundAction(
                                glyph: phone.paused ? .play : .pause,
                                label: phone.paused ? "Resume" : "Pause",
                                tint: .black,
                                fill: WatchPalette.lime
                            ) {
                                store.sendPhoneAction(phone.paused ? "resume" : "pause")
                            }
                            if restLeft > 0 {
                                WatchRoundAction(glyph: .next, label: "Skip rest", tint: WatchPalette.mint) {
                                    store.sendPhoneAction("skipRest")
                                }
                            } else {
                                WatchRoundAction(glyph: .close, label: "End", tint: WatchPalette.coral, fill: WatchPalette.coral.opacity(0.22)) {
                                    confirmEnd = true
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 6)
                }

                if (1...5).contains(restLeft) {
                    WatchRestOverlay(countdown: restLeft, fraction: Double(restLeft) / 5.0)
                }
            }
        }
        .confirmationDialog("End iPhone workout?", isPresented: $confirmEnd, titleVisibility: .visible) {
            Button("End workout", role: .destructive) { store.sendPhoneAction("finish") }
            Button("Cancel", role: .cancel) {}
        }
    }
}

// MARK: - Summary after a workout (Apple Workout's summary layout)

struct WatchSummaryView: View {
    let summary: WatchWorkoutSummary
    let onDone: () -> Void

    private var glyph: WatchGlyph {
        switch summary.cardKind {
        case "walk": .walk
        case "run": .run
        case "cycle": .cycle
        case "bowflex": .machine
        case "Push-ups": .pushUp
        case "Wall push-ups": .wallPushUp
        default: .custom
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack {
                    CornerButton(symbol: "xmark", label: "Done", action: onDone)
                    Spacer()
                    Text("Summary").font(.system(size: 16, weight: .semibold)).foregroundStyle(WatchPalette.lime)
                }
                .padding(.bottom, 4)
                HStack(spacing: 6) {
                    WatchGlyphIcon(glyph: glyph, color: WatchPalette.lime, size: 16)
                    Text(shortTitle(summary.title)).font(.system(size: 15, weight: .semibold)).foregroundStyle(WatchPalette.text).lineLimit(1)
                }
                .padding(.bottom, 6)

                row("Total time", WorkoutTimer.text(Int64(summary.activeSec) * 1000, hundredths: false), WatchPalette.timer)
                if summary.isOutdoor {
                    row("Total distance", summary.meters >= 1000 ? String(format: "%.2fKM", summary.meters / 1000) : "\(Int(summary.meters))M", WatchPalette.distance)
                    if summary.cardKind == "cycle" {
                        let kmh = summary.activeSec > 0 ? summary.meters * 3.6 / Double(summary.activeSec) : 0
                        row("Average speed", kmh > 0 ? String(format: "%.1fKM/H", kmh) : "--KM/H", WatchPalette.pace)
                    } else {
                        let pace = summary.meters > 20 ? Int(Double(summary.activeSec) * 1000 / summary.meters) : 0
                        row("Average pace", pace > 0 ? String(format: "%d'%02d\"/KM", pace / 60, pace % 60) : "--'--\"/KM", WatchPalette.pace)
                    }
                    if summary.climbM > 0 { row("Elevation gain", "\(summary.climbM)M", WatchPalette.mint) }
                    if summary.steps > 0 { row("Steps", "\(summary.steps)", WatchPalette.mint) }
                } else {
                    row("Sets", "\(summary.sets)", WatchPalette.lime)
                    if summary.reps > 0 { row("Total reps", "\(summary.reps)", WatchPalette.lime) }
                }
                row("Active calories", summary.activeKcal.map { "\(Int($0.rounded()))CAL" } ?? "--CAL", WatchPalette.pink)
                row("Total calories", summary.totalKcal.map { "\(Int($0.rounded()))CAL" } ?? "--CAL", WatchPalette.pink)
                row("Average HR", summary.averageBpm.map { "\($0)BPM" } ?? "--BPM", WatchPalette.red, last: true)

                VStack(alignment: .leading, spacing: 2) {
                    Text(summary.start.formatted(date: .long, time: .omitted))
                    Text(summary.start.formatted(date: .omitted, time: .shortened) + "–" + summary.end.formatted(date: .omitted, time: .shortened))
                        .foregroundStyle(WatchPalette.muted)
                }
                .font(.system(size: 14))
                .foregroundStyle(WatchPalette.text)
                .padding(.vertical, 10)

                Text("See every set, your heart rate and route in REPULSE on your iPhone.")
                    .font(.system(size: 14))
                    .foregroundStyle(WatchPalette.muted)
                    .padding(.bottom, 12)
            }
            .padding(.horizontal, 8)
        }
        .background(WatchPalette.black)
    }

    private func row(_ label: String, _ value: String, _ color: Color, last: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Divider().overlay(WatchPalette.muted.opacity(0.35))
            Text(label.uppercased()).font(.system(size: 13, weight: .medium)).foregroundStyle(WatchPalette.text).padding(.top, 6)
            Text(value).font(.watchNumber(28)).foregroundStyle(color).lineLimit(1).minimumScaleFactor(0.6).padding(.bottom, 6)
            if last { Divider().overlay(WatchPalette.muted.opacity(0.35)) }
        }
    }
}

/// "Bowflex PR3000 — Full Body" → "Bowflex PR3000", so titles fit like Workout's.
func shortTitle(_ title: String) -> String {
    title.components(separatedBy: " — ").first ?? title
}
