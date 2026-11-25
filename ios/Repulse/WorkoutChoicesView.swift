import RepulseCore
import SwiftUI

/// The Workout tab, 1:1 with Android's WorkoutChoices.kt: Bowflex PR3000, Push-ups, Wall push-ups,
/// Outdoor walk (phone or watch), Outdoor run, Outdoor cycle, Custom workout, and Walk reminders.
struct WorkoutChoicesView: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var watch: WatchLink
    @AppStorage("bowflexMode") private var bowflexMode = 0 // 0 Full Body, 1 Machine, 2 80 lb, 3 watch
    @AppStorage("walkOnWatch") private var walkOnWatch = false
    @State private var confirmEnd = false
    @State private var picker: Picker?
    @State private var watchMessage: String?

    enum Picker: Identifiable { case routines, exercises; var id: Self { self } }

    var body: some View {
        let idle = store.live == nil
        let watchSub = watch.reachable ? "Apple Watch" : (watch.watchAppInstalled ? "Apple Watch (paired)" : "not connected")
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("Workout").font(.system(size: 36, weight: .black)).foregroundStyle(Palette.text)
                    .padding(.top, 12).padding(.bottom, 4)

                if let w = store.mirroredWatch, store.live == nil {
                    Button { store.screen = .workout } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "applewatch")
                                .font(.title2.weight(.bold))
                                .foregroundStyle(Palette.mint)
                                .frame(width: 48, height: 48)
                                .background(Palette.mintDeep, in: Circle())
                            VStack(alignment: .leading, spacing: 2) {
                                HStack(spacing: 6) {
                                    LiveDot()
                                    Text("LIVE ON APPLE WATCH").font(.caption.weight(.bold)).foregroundStyle(Palette.mint)
                                }
                                Text(w.title).font(.headline).foregroundStyle(Palette.text)
                                Text(w.paused ? "Paused · tap to view & control" : "Tap to view map, heart rate & controls")
                                    .font(.caption).foregroundStyle(Palette.muted)
                            }
                            Spacer()
                            Image(systemName: "chevron.right").foregroundStyle(Palette.mint)
                        }
                        .padding(16)
                        .background(Palette.card, in: RoundedRectangle(cornerRadius: 24))
                        .overlay(RoundedRectangle(cornerRadius: 24).stroke(Palette.mint.opacity(0.6), lineWidth: 1.5))
                    }
                    .buttonStyle(PressableButtonStyle())
                }

                // 1. Bowflex PR3000
                ActivityCard(
                    glyph: .machine, title: "Bowflex PR3000",
                    subtitle: [
                        "Full Body · 5 exercises · 30 s rest",
                        "Choose a station and exercise",
                        "80 lb nominal per side routine",
                        "Full Body on \(watchSub)"
                    ][min(3, max(0, bowflexMode))],
                    playEnabled: bowflexMode == 1 || (idle && (bowflexMode != 3 || watch.watchAppInstalled)),
                    live: live("bowflex")
                ) {
                    switch bowflexMode {
                    case 1: store.screen = .pr3000
                    case 2: store.startAfterCountdown("Bowflex 80 lb", .machine) { store.startRoutine(store.app.eightyRoutineId()) }
                    case 3:
                        watch.startOnWatch(kind: "Bowflex") { msg in watchMessage = msg }
                    default: store.startAfterCountdown("Bowflex PR3000", .machine) { store.startRoutine(store.app.fullBodyRoutineId()) }
                    }
                } content: {
                    HStack(spacing: 8) {
                        OptionTile(label: "Full Body", detail: "routine", selected: bowflexMode == 0) { bowflexMode = 0 }
                        OptionTile(label: "Machine", detail: "pick exercise", selected: bowflexMode == 1) { bowflexMode = 1 }
                    }
                    HStack(spacing: 8) {
                        OptionTile(label: "80 lb", detail: "per side", selected: bowflexMode == 2) { bowflexMode = 2 }
                        OptionTile(label: "On watch", detail: watch.reachable ? "connected" : (watch.watchAppInstalled ? "paired" : "not connected"), selected: bowflexMode == 3) { bowflexMode = 3 }
                    }
                }

                // 2 & 3. Push-ups & Wall push-ups
                ForEach(store.choices, id: \.id) { choice in
                    StrengthCard(choice: choice, glyph: choice.name == "Push-ups" ? .pushUp : .wallPushUp, idle: idle, live: live(choice.name))
                }

                // 4. Outdoor walk (This phone vs On watch)
                ActivityCard(
                    glyph: .walk,
                    title: "Outdoor walk",
                    subtitle: "Distance, pace, steps and calories",
                    playEnabled: idle && (!walkOnWatch || watch.watchAppInstalled),
                    live: live("walk")
                ) {
                    if walkOnWatch {
                        watch.startOnWatch(kind: "Outdoor walk") { msg in watchMessage = msg }
                    } else {
                        store.startAfterCountdown("Outdoor walk", .walk) { store.startOutdoor("walk") }
                    }
                } content: {
                    HStack(spacing: 8) {
                        OptionTile(label: "This phone", detail: "GPS", selected: !walkOnWatch) { walkOnWatch = false }
                        OptionTile(label: "On watch", detail: watch.reachable ? "connected" : (watch.watchAppInstalled ? "paired" : "not connected"), selected: walkOnWatch) { walkOnWatch = true }
                    }
                    FollowRoutePicker(lib: store.savedRoutes, activity: "WALK")
                }

                // 5. Outdoor run
                ActivityCard(glyph: .run, title: "Outdoor run", subtitle: "GPS distance and pace", playEnabled: idle, live: live("run")) {
                    store.startAfterCountdown("Outdoor run", .run) { store.startOutdoor("run") }
                } content: {
                    FollowRoutePicker(lib: store.savedRoutes, activity: "RUN")
                }

                // 6. Outdoor cycle
                ActivityCard(glyph: .cycle, title: "Outdoor cycle", subtitle: "GPS distance and speed", playEnabled: idle, live: live("cycle")) {
                    store.startAfterCountdown("Outdoor cycle", .cycle) { store.startOutdoor("cycle") }
                } content: {
                    FollowRoutePicker(lib: store.savedRoutes, activity: "CYCLE")
                }

                // 7. Custom workout
                ActivityCard(glyph: .custom, title: "Custom workout", subtitle: "Any exercises, your routines", playEnabled: idle, live: live("custom")) {
                    store.startCustom()
                } content: {
                    HStack(spacing: 8) {
                        OptionTile(label: "Routines", detail: "start or edit", selected: false) { store.screen = .routines }
                        OptionTile(label: "Exercises", detail: "catalog", selected: false) { picker = .exercises }
                    }
                }

                if let msg = watchMessage ?? store.message {
                    Text(msg).font(.subheadline).foregroundStyle(Palette.mint)
                }

                // 8. Walk detection reminders (Android CardioDashboard.kt parity)
                VStack(alignment: .leading, spacing: 4) {
                    Button(store.walkReminders.enabled ? "Turn off walk reminders" : "Enable automatic walk reminders") {
                        store.walkReminders.toggle()
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Palette.mint)
                    if !store.walkReminders.status.isEmpty {
                        Hint(store.walkReminders.status)
                    } else if store.walkReminders.enabled {
                        Hint("REPULSE will gently notify you when it detects a walk.")
                    }
                }
                .padding(.top, 4)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 130)
        }
        .background(Palette.background)
        .confirmationDialog("End workout?", isPresented: $confirmEnd, titleVisibility: .visible) {
            Button("End workout", role: .destructive) { store.finish() }
        } message: { Text("\(store.live?.title ?? "") · \(store.live?.setCount ?? 0) sets") }
        .sheet(item: $picker) { p in
            switch p {
            case .routines: RoutinesSheet()
            case .exercises: ExercisePickerSheet(title: "Exercises") { id in
                if store.live == nil { store.startCustom() }
                store.report(store.app.addExercise(exerciseId: id))
                store.screen = .workout
            }
            }
        }
    }

    private func live(_ kind: String) -> LiveCard? {
        guard let s = store.live, s.cardKind == kind else { return nil }
        let detail = "\(s.setCount) sets" + (s.exerciseName.isEmpty ? "" : " · \(s.exerciseName)")
        return LiveCard(
            elapsed: s.clockText, paused: s.paused, detail: detail,
            onPauseResume: { s.paused ? store.resume() : store.pause() },
            onEnd: { confirmEnd = true },
            onOpen: { store.screen = s.cardKind == "bowflex" ? .pr3000 : .workout }
        )
    }
}

/// Push-up style card: − / + for reps, sets and rest, then play.
private struct StrengthCard: View {
    @EnvironmentObject var store: WorkoutStore
    let choice: ChoiceItem
    let glyph: Glyph
    let idle: Bool
    let live: LiveCard?
    @State private var reps: Int
    @State private var sets: Int
    @State private var rest: Int

    init(choice: ChoiceItem, glyph: Glyph, idle: Bool, live: LiveCard?) {
        self.choice = choice; self.glyph = glyph; self.idle = idle; self.live = live
        _reps = State(initialValue: Int(choice.reps)); _sets = State(initialValue: Int(choice.sets)); _rest = State(initialValue: Int(choice.restSec))
    }

    var body: some View {
        ActivityCard(glyph: glyph, title: choice.name, subtitle: "\(sets) × \(reps) reps · \(formatRest(rest)) rest", playEnabled: idle, live: live) {
            store.startAfterCountdown(choice.name, glyph) { store.start(choice, sets: sets, reps: reps, restSec: rest) }
        } content: {
            CardStepper(label: "reps per set", value: $reps, range: 1...100, big: true)
            HStack(spacing: 8) {
                CardStepper(label: "sets", value: $sets, range: 1...20)
                CardStepper(label: "rest", value: $rest, range: 15...300, step: 15, format: formatRest)
            }
        }
    }
}

/// 30 -> "30s", 90 -> "1:30".
func formatRest(_ sec: Int) -> String { sec < 60 ? "\(sec)s" : String(format: "%d:%02d", sec / 60, sec % 60) }

/// Routines sheet to start a routine quickly.
struct RoutinesSheet: View {
    @EnvironmentObject var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            List(store.app.bowflex.routines(), id: \.id) { r in
                Button {
                    dismiss()
                    store.startAfterCountdown(r.name, .machine) { store.startRoutine(r.id) }
                } label: {
                    VStack(alignment: .leading) {
                        Text(r.name).foregroundStyle(Palette.text)
                        Text(r.detail).font(.caption).foregroundStyle(Palette.muted)
                    }
                }
                .disabled(store.live != nil)
                .listRowBackground(Palette.card)
            }
            .scrollContentBackground(.hidden)
            .background(Palette.background)
            .navigationTitle("Routines")
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
        .presentationBackground(Palette.background)
    }
}

/// Search every exercise and pick one (Android's ExercisePickerDialog).
struct ExercisePickerSheet: View {
    @EnvironmentObject var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    var title = "Add exercise"
    let onPick: (String) -> Void
    @State private var query = ""
    var body: some View {
        NavigationStack {
            List(store.app.bowflex.catalog().filter { query.isEmpty || $0.name.localizedCaseInsensitiveContains(query) }, id: \.id) { e in
                Button { onPick(e.id); dismiss() } label: {
                    VStack(alignment: .leading) {
                        Text(e.name).foregroundStyle(Palette.text)
                        Text(e.kindLabel).font(.caption).foregroundStyle(Palette.muted)
                    }
                }
                .listRowBackground(Palette.card)
            }
            .searchable(text: $query, prompt: "Search")
            .scrollContentBackground(.hidden)
            .background(Palette.background)
            .navigationTitle(title)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
        .presentationBackground(Palette.background)
    }
}
