import RepulseCore
import SwiftUI

/// "Set 2 of 3" with one dot per target set (mint when done).
struct SetProgressRow: View {
    let item: SessionItem
    var body: some View {
        HStack(spacing: 6) {
            ForEach(0..<Int(item.target), id: \.self) { i in
                Circle().fill(i < Int(item.done) ? Palette.mint : Palette.cardHighest).frame(width: 12, height: 12)
            }
            Text(item.progressText).font(.subheadline.weight(.semibold))
                .foregroundStyle(item.target > 0 && item.done >= item.target ? Palette.mint : Palette.muted)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Targets for one exercise in this workout; changes apply right away.
struct TargetsEditor: View {
    @EnvironmentObject var store: WorkoutStore
    let item: SessionItem
    @State private var open = false
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("Targets: \(item.targetsText)").font(.subheadline).foregroundStyle(Palette.text)
                Spacer()
                Button(open ? "Done" : "Edit") { open.toggle() }.foregroundStyle(Palette.mint)
            }
            if open {
                NumberStepper(label: "Sets", value: binding(\.target) { v in (v, Int(item.targetReps), Int(item.restSec)) })
                NumberStepper(label: "Reps", value: binding(\.targetReps) { v in (Int(item.target), v, Int(item.restSec)) })
                NumberStepper(label: "Rest (seconds)", value: binding(\.restSec) { v in (Int(item.target), Int(item.targetReps), v) }, step: 15, min: 15)
                Hint("Applies to this workout.")
            }
        }
    }

    private func binding(_ key: KeyPath<SessionItem, Int32>, _ make: @escaping (Int) -> (Int, Int, Int)) -> Binding<Int> {
        Binding(get: { Int(item[keyPath: key]) }, set: { v in
            let (sets, reps, rest) = make(v)
            store.report(store.app.bowflex.setTargets(index: item.index, sets: Int32(sets), reps: Int32(reps), restSec: Int32(rest)))
        })
    }
}

/// The sets of one exercise (for active workout or history detail), each with Edit and Delete.
struct SetList: View {
    @EnvironmentObject var store: WorkoutStore
    let exerciseId: String
    var sessionId: String? = nil
    var kind: String = "BODYWEIGHT"
    var providedSets: [SetInfo]? = nil
    var currentRodIds: [String]? = nil
    var currentRodSummary: String? = nil

    @State private var editing: SetInfo?
    @State private var deleting: SetInfo?

    var body: some View {
        let sets = providedSets ?? store.app.bowflex.sets(exerciseId: exerciseId)
        VStack(alignment: .leading, spacing: 0) {
            if sets.isEmpty { Hint("No sets recorded yet.") }
            ForEach(Array(sets.enumerated()), id: \.element.id) { i, set in
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Set \(set.number): \(set.text)").foregroundStyle(Palette.text)
                        if set.revision > 1 { Hint("Corrected (revision \(set.revision))") }
                    }
                    Spacer()
                    Button("Edit") { editing = set }.foregroundStyle(Palette.mint)
                    Button("Delete") { deleting = set }.foregroundStyle(Palette.mint).padding(.leading, 8)
                }
                .frame(minHeight: 48)
                if i < sets.count - 1 { Divider().overlay(Palette.cardHighest) }
            }
        }
        .sheet(item: $editing) { set in
            EditSetSheet(
                set: set,
                sessionId: sessionId,
                kind: kind,
                currentRodIds: currentRodIds,
                currentRodSummary: currentRodSummary
            )
        }
        .confirmationDialog("Delete set?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible, presenting: deleting) { set in
            Button("Delete", role: .destructive) {
                if let sid = sessionId {
                    store.report(store.app.deleteSessionSet(sessionId: sid, setId: set.id))
                } else {
                    store.report(store.app.bowflex.delete(setId: set.id))
                }
            }
        } message: { set in Text(set.text) }
    }
}

extension SetInfo: @retroactive Identifiable {}

/// Corrects a set (reps, weight, duration, distance, and optionally replacing rods) as a new revision.
struct EditSetSheet: View {
    @EnvironmentObject var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    let set: SetInfo
    var sessionId: String? = nil
    var kind: String = "BODYWEIGHT"
    var currentRodIds: [String]? = nil
    var currentRodSummary: String? = nil

    @State private var reps = 0
    @State private var weightText = ""
    @State private var weightUnit = "LB"
    @State private var durationMin = 0
    @State private var durationSec = 0
    @State private var distanceText = ""
    @State private var distanceUnit = "KILOMETERS"
    @State private var replaceRods = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if kind == "ROD_MACHINE" || kind == "EXTERNAL_WEIGHT" || kind == "BODYWEIGHT" || set.reps > 0 {
                        NumberStepper(label: "Reps", value: $reps, min: 1)
                    }
                    if kind == "EXTERNAL_WEIGHT" || set.weightValue > 0 {
                        HStack(spacing: 8) {
                            TextField("Weight", text: $weightText)
                                .keyboardType(.decimalPad)
                                .padding(12)
                                .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
                                .foregroundStyle(Palette.text)
                            Chip(label: "lb", selected: weightUnit == "LB") { weightUnit = "LB" }
                            Chip(label: "kg", selected: weightUnit == "KG") { weightUnit = "KG" }
                        }
                    }
                    if kind == "TIMED_HOLD" || kind == "CARDIO" || set.durationSec > 0 {
                        NumberStepper(label: "Minutes", value: $durationMin, min: 0)
                        NumberStepper(label: "Seconds", value: $durationSec, min: 0, max: 59)
                    }
                    if kind == "CARDIO" || set.distanceValue > 0 {
                        HStack(spacing: 8) {
                            TextField("Distance", text: $distanceText)
                                .keyboardType(.decimalPad)
                                .padding(12)
                                .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
                                .foregroundStyle(Palette.text)
                            Chip(label: "km", selected: distanceUnit == "KILOMETERS") { distanceUnit = "KILOMETERS" }
                            Chip(label: "m", selected: distanceUnit == "METERS") { distanceUnit = "METERS" }
                            Chip(label: "mi", selected: distanceUnit == "MILES") { distanceUnit = "MILES" }
                        }
                    }
                    if !set.rodIds.isEmpty, let currentRodIds, !currentRodIds.isEmpty {
                        Toggle(isOn: $replaceRods) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Replace with the rods selected now").font(.subheadline).foregroundStyle(Palette.text)
                                if let summary = currentRodSummary {
                                    Text(summary).font(.caption).foregroundStyle(Palette.muted)
                                }
                            }
                        }
                        .tint(Palette.mint)
                    }
                    Button("Save") {
                        let wVal = Double(weightText) ?? 0
                        let dSec = durationMin * 60 + durationSec
                        let distVal = Double(distanceText) ?? 0
                        let newRods: [String]? = replaceRods ? currentRodIds : nil
                        if let sid = sessionId {
                            store.report(store.app.amendSessionSet(
                                sessionId: sid,
                                setId: set.id,
                                reps: Int32(reps),
                                weightValue: wVal,
                                weightUnit: weightUnit,
                                durationSec: Int32(dSec),
                                distanceValue: distVal,
                                distanceUnit: distanceUnit,
                                rodIds: newRods
                            ))
                        } else if let sid = store.live?.sessionId {
                            store.report(store.app.amendSessionSet(
                                sessionId: sid,
                                setId: set.id,
                                reps: Int32(reps),
                                weightValue: wVal,
                                weightUnit: weightUnit,
                                durationSec: Int32(dSec),
                                distanceValue: distVal,
                                distanceUnit: distanceUnit,
                                rodIds: newRods
                            ))
                        }
                        dismiss()
                    }
                    .buttonStyle(FilledButton())
                }
                .padding(20)
            }
            .background(Palette.card)
            .navigationTitle("Correct set \(set.number)")
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
        .presentationDetents([.medium])
        .presentationBackground(Palette.card)
        .onAppear {
            reps = Int(set.reps)
            weightText = set.weightValue > 0 ? String(format: "%g", set.weightValue) : ""
            weightUnit = set.weightUnit
            durationMin = Int(set.durationSec) / 60
            durationSec = Int(set.durationSec) % 60
            distanceText = set.distanceValue > 0 ? String(format: "%g", set.distanceValue) : ""
            distanceUnit = set.distanceUnit
        }
    }
}

/// Rest for the current exercise: the ring counts down, then "GO".
struct RestCard: View {
    @EnvironmentObject var store: WorkoutStore
    var body: some View {
        let s = store.live
        Panel {
            if let s, s.restTotalSec > 0 {
                restBody(s)
            } else if let s {
                Text("Rest timer").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                Button("Start \(formatRest(Int(store.app.defaultRestSec()))) rest") { store.startRest() }
                    .disabled(s.paused).foregroundStyle(Palette.mint)
            }
        }
    }

    @ViewBuilder private func restBody(_ s: LiveState) -> some View {
        let left = max(0, s.restLeftMs)
        let done = left == 0
        HStack(spacing: 16) {
            ZStack {
                Circle().stroke(Palette.cardHighest, lineWidth: 10)
                Circle().trim(from: 0, to: done ? 0 : Double(left) / (Double(s.restTotalSec) * 1000)).rotation(.degrees(-90))
                    .stroke(Palette.lime, style: StrokeStyle(lineWidth: 10, lineCap: .round))
                Text(done ? "GO" : s.restText).font(.number(26)).foregroundStyle(done ? Palette.mint : Palette.text)
            }
            .frame(width: 112, height: 112)
            VStack(alignment: .leading, spacing: 4) {
                Eyebrow(done ? "Rest done" : "Resting", accent: done)
                Text(done ? "Next set when ready" : "of \(formatRest(Int(s.restTotalSec)))").foregroundStyle(Palette.text)
            }
        }
        HStack {
            if !done { Button("+30 s") { store.addRest(30) }.buttonStyle(OutlineButton()) }
            Button(done ? "Dismiss" : "Skip rest") { store.skipRest() }.buttonStyle(OutlineButton())
        }
    }
}

struct OutlineButton: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.subheadline.weight(.semibold)).foregroundStyle(Palette.mint)
            .padding(.horizontal, 16).frame(minHeight: 40)
            .overlay(Capsule().stroke(Palette.line, lineWidth: 1))
            .opacity(configuration.isPressed ? 0.6 : 1)
    }
}

struct FilledButton: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.headline).foregroundStyle(Palette.onPrimary)
            .frame(maxWidth: .infinity, minHeight: 56)
            .background(Palette.mint, in: Capsule())
            .opacity(configuration.isPressed ? 0.75 : 1)
    }
}

/// "How was that set?" Easy / Normal / Hard, then the suggestion you can use or ignore.
struct SetFeedbackSheet: View {
    @EnvironmentObject var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    let exerciseName: String
    let described: String
    let suggest: (String) -> Suggestion
    let apply: (Suggestion) -> Void
    @State private var suggestion: Suggestion?

    var body: some View {
        VStack(spacing: 12) {
            Text(suggestion == nil ? "How was that set?" : "Next set").font(.title2.bold()).padding(.top, 24)
            if let s = suggestion {
                Text(s.message).font(.title3).multilineTextAlignment(.center).foregroundStyle(Palette.text)
                if s.changes {
                    Button("Use it") { apply(s); dismiss() }.buttonStyle(FilledButton())
                    Button("Keep as is") { dismiss() }.foregroundStyle(Palette.muted)
                } else {
                    Button("OK") { dismiss() }.buttonStyle(FilledButton())
                }
            } else {
                Text("\(exerciseName) · \(described)").foregroundStyle(Palette.muted).multilineTextAlignment(.center)
                ForEach([("Easy", "EASY"), ("Normal", "NORMAL"), ("Hard", "HARD")], id: \.1) { label, feel in
                    Button { withAnimation { suggestion = suggest(feel) } } label: {
                        Text(label).font(.headline).frame(maxWidth: .infinity, minHeight: 52)
                            .foregroundStyle(feel == "NORMAL" ? Palette.text : Palette.mint)
                            .background(feel == "NORMAL" ? Palette.cardHighest : .clear, in: Capsule())
                            .overlay(Capsule().stroke(Palette.line, lineWidth: feel == "NORMAL" ? 0 : 1))
                    }
                }
                Button("Skip") { dismiss() }.foregroundStyle(Palette.muted)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 24)
        .presentationDetents([.height(380)])
        .presentationBackground(Palette.card)
    }
}
