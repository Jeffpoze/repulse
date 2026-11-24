import RepulseCore
import SwiftUI
import UniformTypeIdentifiers

// Exact iOS parity for Android's ManageScreens.kt (Equipment, Settings, Routines, Catalog) & BackupScreen.kt.

// MARK: - Power Rods & Settings (EquipmentScreen)

struct EquipmentSettingsView: View {
    @EnvironmentObject var store: WorkoutStore
    @State private var newRodSide = "LEFT"
    @State private var newRodRating = ""
    @State private var restSecText = ""
    @State private var autoRest = true
    @State private var unit = "LB"
    @State private var feedback: String?

    var body: some View {
        let api = store.app.bowflex
        ScreenScaffold(title: "Power Rods & settings") {
            SectionTitle("Your Power Rods")
            Hint("Stock Bowflex PR3000 rods come pre-loaded. Retire damaged rods or add upgrade rods (like 310 lb / 410 lb upgrades).")
            Hint("Left and right are as you sit on the seat, facing away from the rod box.")

            ForEach(["LEFT", "RIGHT"], id: \.self) { side in
                let label = side == "LEFT" ? "Left" : "Right"
                Panel {
                    Text("\(label) side").font(.headline).foregroundStyle(Palette.text)
                    ForEach(api.allRods(side: side), id: \.id) { rod in
                        HStack {
                            Text(rod.label + (rod.retired ? " (retired)" : ""))
                                .foregroundStyle(rod.retired ? Palette.muted : Palette.text)
                            Spacer()
                            Button(rod.retired ? "Restore" : "Retire") {
                                api.setRodRetired(rodId: rod.id, retired: !rod.retired)
                                store.refresh()
                            }
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(rod.retired ? Palette.mint : Palette.coral)
                        }
                        .frame(minHeight: 36)
                    }
                }
            }

            Panel {
                SectionTitle("Add a rod")
                HStack(spacing: 8) {
                    Chip(label: "Left", selected: newRodSide == "LEFT", check: true) { newRodSide = "LEFT" }
                    Chip(label: "Right", selected: newRodSide == "RIGHT", check: true) { newRodSide = "RIGHT" }
                }
                HStack(spacing: 10) {
                    TextField("Rating (lb)", text: $newRodRating)
                        .keyboardType(.numberPad)
                        .padding(12)
                        .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
                        .foregroundStyle(Palette.text)
                    Button("Add") {
                        if let lb = Int(newRodRating), let err = api.addRod(side: newRodSide, nominalLb: Int32(lb)) {
                            feedback = err
                        } else if Int(newRodRating) != nil {
                            newRodRating = ""
                            feedback = "Rod added."
                            store.refresh()
                        } else {
                            feedback = "Enter a number between 1 and 1000."
                        }
                    }
                    .buttonStyle(OutlineButton())
                }
            }

            Panel {
                SectionTitle("Presets")
                ForEach(api.presets(), id: \.key) { preset in
                    Text(preset.title).font(.subheadline).foregroundStyle(Palette.muted)
                }
            }

            Divider().overlay(Palette.line)

            Panel {
                SectionTitle("Settings")
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Default rest (seconds)").font(.subheadline).foregroundStyle(Palette.muted)
                        TextField("30", text: $restSecText)
                            .keyboardType(.numberPad)
                            .padding(12)
                            .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
                            .foregroundStyle(Palette.text)
                    }
                    Button("Save") {
                        if let sec = Int(restSecText) {
                            if let err = store.app.setDefaultRestSec(seconds: Int32(sec)) {
                                feedback = err
                            } else {
                                feedback = "Default rest saved."
                                store.refresh()
                            }
                        } else {
                            feedback = "Enter seconds (e.g. 30, 60, 90)."
                        }
                    }
                    .buttonStyle(OutlineButton())
                    .padding(.top, 18)
                }

                Toggle(isOn: $autoRest) {
                    Text("Start rest automatically after each set").font(.subheadline).foregroundStyle(Palette.text)
                }
                .tint(Palette.mint)
                .onChange(of: autoRest) { _, val in
                    store.app.setAutoStartRest(enabled: val)
                    store.refresh()
                }

                VStack(alignment: .leading, spacing: 6) {
                    Text("Default weight unit").font(.subheadline).foregroundStyle(Palette.muted)
                    HStack(spacing: 8) {
                        Chip(label: "lb", selected: unit == "LB", check: true) {
                            unit = "LB"; store.app.setWeightUnit(unit: "LB"); store.refresh()
                        }
                        Chip(label: "kg", selected: unit == "KG", check: true) {
                            unit = "KG"; store.app.setWeightUnit(unit: "KG"); store.refresh()
                        }
                    }
                }

                if let feedback { Text(feedback).font(.footnote).foregroundStyle(Palette.mint) }
                Hint("All workout data stays on your device unless you enable Apple Health, NutriJournal sync, or export a backup.")
            }
        }
        .onAppear {
            restSecText = "\(store.app.defaultRestSec())"
            autoRest = store.app.autoStartRest()
            unit = store.app.weightUnit()
        }
    }
}

// MARK: - Routines Manager & Editor (RoutinesScreen / RoutineEditScreen)

struct RoutinesManageView: View {
    @EnvironmentObject var store: WorkoutStore
    @State private var editingId: String?
    @State private var creatingNew = false

    var body: some View {
        let routines = store.app.bowflex.routines()
        let idle = store.live == nil
        ScreenScaffold(title: "Routines") {
            ForEach(routines, id: \.id) { r in
                Panel {
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(r.name).font(.headline).foregroundStyle(Palette.text)
                            Text(r.detail).font(.caption).foregroundStyle(Palette.muted)
                        }
                        Spacer()
                        Button("Start") {
                            store.startAfterCountdown(r.name, .machine) { store.startRoutine(r.id) }
                        }
                        .buttonStyle(OutlineButton())
                        .disabled(!idle)
                        Button("Edit") { editingId = r.id }
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(Palette.mint)
                            .padding(.leading, 6)
                    }
                }
            }
            Button("New routine") { creatingNew = true }
                .buttonStyle(FilledButton())
        }
        .sheet(isPresented: $creatingNew) {
            RoutineEditSheet(routineId: nil)
        }
        .sheet(item: Binding(
            get: { editingId.map { IdentifiableString(id: $0) } },
            set: { editingId = $0?.id }
        )) { item in
            RoutineEditSheet(routineId: item.id)
        }
    }
}

struct IdentifiableString: Identifiable { let id: String }

struct RoutineEditSheet: View {
    @EnvironmentObject var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    let routineId: String?

    struct DraftEntry: Identifiable {
        let id = UUID()
        let exerciseId: String
        let exerciseName: String
        var setsText: String
        var repsText: String
        var restText: String
    }

    @State private var name = ""
    @State private var entries: [DraftEntry] = []
    @State private var pickingExercise = false
    @State private var confirmDelete = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    TextField("Routine name", text: $name)
                        .padding(14)
                        .background(Palette.card, in: RoundedRectangle(cornerRadius: 14))
                        .foregroundStyle(Palette.text)

                    Hint("Targets are optional. Leave blank to use defaults.")

                    ForEach(Array(entries.enumerated()), id: \.element.id) { idx, _ in
                        Panel {
                            HStack {
                                Text("\(idx + 1). \(entries[idx].exerciseName)").font(.headline).foregroundStyle(Palette.text)
                                Spacer()
                                Button { if idx > 0 { entries.swapAt(idx, idx - 1) } } label: { Image(systemName: "arrow.up") }
                                    .disabled(idx == 0).foregroundStyle(Palette.mint)
                                Button { if idx < entries.count - 1 { entries.swapAt(idx, idx + 1) } } label: { Image(systemName: "arrow.down") }
                                    .disabled(idx == entries.count - 1).foregroundStyle(Palette.mint)
                                Button { entries.remove(at: idx) } label: { Image(systemName: "trash") }
                                    .foregroundStyle(Palette.coral)
                            }
                            HStack(spacing: 8) {
                                smallField("Sets", text: $entries[idx].setsText)
                                smallField("Reps", text: $entries[idx].repsText)
                                smallField("Rest s", text: $entries[idx].restText)
                            }
                        }
                    }

                    Button("Add exercise") { pickingExercise = true }.buttonStyle(OutlineButton())

                    if let error { Text(error).font(.footnote).foregroundStyle(Palette.coral) }

                    Button("Save") { save() }.buttonStyle(FilledButton())

                    if routineId != nil {
                        Button("Delete routine", role: .destructive) { confirmDelete = true }
                            .foregroundStyle(Palette.coral)
                            .frame(maxWidth: .infinity)
                            .padding(.top, 4)
                    }
                }
                .padding(16)
            }
            .background(Palette.background)
            .navigationTitle(routineId == nil ? "New routine" : "Edit routine")
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
        .presentationBackground(Palette.background)
        .onAppear { load() }
        .sheet(isPresented: $pickingExercise) {
            ExercisePickerSheet(title: "Add exercise") { exId in
                let exName = store.app.bowflex.exercise(id: exId)?.name ?? exId
                entries.append(DraftEntry(exerciseId: exId, exerciseName: exName, setsText: "3", repsText: "10", restText: "\(store.app.defaultRestSec())"))
            }
        }
        .confirmationDialog("Delete routine?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Delete routine", role: .destructive) {
                if let routineId {
                    store.app.archiveRoutine(id: routineId)
                    store.refresh()
                }
                dismiss()
            }
        }
    }

    private func smallField(_ label: String, text: Binding<String>) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).font(.caption).foregroundStyle(Palette.muted)
            TextField("—", text: text)
                .keyboardType(.numberPad)
                .padding(10)
                .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 10))
                .foregroundStyle(Palette.text)
        }
    }

    private func load() {
        guard let routineId, let detail = store.app.bowflex.routineDetail(id: routineId) else { return }
        name = detail.name
        entries = detail.entries.map { e in
            DraftEntry(
                exerciseId: e.exerciseId,
                exerciseName: e.exerciseName,
                setsText: e.targetSets > 0 ? "\(e.targetSets)" : "",
                repsText: e.targetReps > 0 ? "\(e.targetReps)" : "",
                restText: e.restSec > 0 ? "\(e.restSec)" : ""
            )
        }
    }

    private func save() {
        let mapped = entries.map { e in
            RoutineEntryInput(
                exerciseId: e.exerciseId,
                targetSets: Int32(Int(e.setsText) ?? 0),
                targetReps: Int32(Int(e.repsText) ?? 0),
                restSec: Int32(Int(e.restText) ?? 0)
            )
        }
        if let err = store.app.saveRoutine(id: routineId ?? "", name: name, entries: mapped) {
            error = err
        } else {
            store.refresh()
            dismiss()
        }
    }
}

// MARK: - Exercise Catalog (CatalogScreen)

struct CatalogManageView: View {
    @EnvironmentObject var store: WorkoutStore
    @State private var adding = false
    @State private var archiving: ExerciseInfo?

    private let kinds: [(String, String)] = [
        ("ROD_MACHINE", "Power Rod machine"),
        ("EXTERNAL_WEIGHT", "Free weight"),
        ("BODYWEIGHT", "Bodyweight"),
        ("TIMED_HOLD", "Timed hold"),
        ("CARDIO", "Cardio"),
    ]

    var body: some View {
        let all = store.app.bowflex.catalog()
        ScreenScaffold(title: "Exercises") {
            Button("New custom exercise") { adding = true }.buttonStyle(FilledButton())

            ForEach(kinds, id: \.0) { kindKey, kindTitle in
                let list = all.filter { $0.kind == kindKey }
                if !list.isEmpty {
                    SectionTitle(kindTitle)
                    Panel {
                        ForEach(Array(list.enumerated()), id: \.element.id) { idx, e in
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(e.name).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                                    let sub = (e.stationTitle.isEmpty ? "" : "\(e.stationTitle) · ") + (e.builtIn ? "Built-in" : "Custom")
                                    Text(sub).font(.caption).foregroundStyle(Palette.muted)
                                }
                                Spacer()
                                if !e.builtIn {
                                    Button("Archive") { archiving = e }
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(Palette.coral)
                                }
                            }
                            .frame(minHeight: 40)
                            if idx < list.count - 1 { Divider().overlay(Palette.cardHighest) }
                        }
                    }
                }
            }
        }
        .sheet(isPresented: $adding) { NewExerciseSheet() }
        .confirmationDialog("Archive exercise?", isPresented: Binding(get: { archiving != nil }, set: { if !$0 { archiving = nil } }), titleVisibility: .visible, presenting: archiving) { e in
            Button("Archive", role: .destructive) {
                store.app.archiveExercise(id: e.id)
                store.refresh()
            }
        } message: { e in
            Text("Past sets of \(e.name) stay in your history.")
        }
    }
}

private struct NewExerciseSheet: View {
    @EnvironmentObject var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var kind = "EXTERNAL_WEIGHT"
    @State private var station = ""
    @State private var error: String?

    private let kinds: [(String, String)] = [
        ("ROD_MACHINE", "Power Rod machine"),
        ("EXTERNAL_WEIGHT", "Free weight"),
        ("BODYWEIGHT", "Bodyweight"),
        ("TIMED_HOLD", "Timed hold"),
        ("CARDIO", "Cardio"),
    ]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    TextField("Exercise name", text: $name)
                        .padding(14)
                        .background(Palette.card, in: RoundedRectangle(cornerRadius: 14))
                        .foregroundStyle(Palette.text)

                    SectionTitle("Type")
                    FlowLayout(spacing: 8) {
                        ForEach(kinds, id: \.0) { k, title in
                            Chip(label: title, selected: kind == k, check: true) { kind = k }
                        }
                    }

                    if kind == "ROD_MACHINE" {
                        SectionTitle("PR3000 station (optional)")
                        FlowLayout(spacing: 8) {
                            Chip(label: "None", selected: station.isEmpty, check: true) { station = "" }
                            ForEach(store.app.bowflex.stations(), id: \.key) { st in
                                Chip(label: st.title, selected: station == st.key, check: true) { station = st.key }
                            }
                        }
                    }

                    if let error { Text(error).font(.footnote).foregroundStyle(Palette.coral) }

                    Button("Save exercise") {
                        if let err = store.app.saveCustomExercise(name: name, kind: kind, station: station) {
                            error = err
                        } else {
                            store.refresh()
                            dismiss()
                        }
                    }
                    .buttonStyle(FilledButton())
                }
                .padding(16)
            }
            .background(Palette.background)
            .navigationTitle("New custom exercise")
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
        .presentationBackground(Palette.background)
    }
}

// MARK: - Workout Backups & Merge-Restore (BackupScreen)

struct BackupManageView: View {
    @EnvironmentObject var store: WorkoutStore
    @State private var exporting = false
    @State private var importing = false
    @State private var exportDoc: RepulseBackupFile?
    @State private var pendingRestoreJson: String?
    @State private var pendingPreview: RestorePreview?
    @State private var statusMessage: String?

    var body: some View {
        ScreenScaffold(title: "Workout backups") {
            Hint("Backups use the same REPULSE format as Android, so you can save to iCloud Drive, Files, or move history directly between your Pixel and iPhone.")

            Panel {
                SectionTitle("Export backup")
                Hint("Saves finished workouts, set revisions, heart rate, watch calories, and custom exercises as JSON.")
                Button("Save backup to Files / iCloud Drive") {
                    exportDoc = RepulseBackupFile(json: store.app.exportJson())
                    exporting = true
                }
                .buttonStyle(FilledButton())
            }

            Panel {
                SectionTitle("Restore from file")
                Hint("Merges workouts by ID without erasing newer sessions on this phone.")
                Button("Restore from backup file") { importing = true }
                    .buttonStyle(OutlineButton())
            }

            if let statusMessage {
                Panel(highlight: true) {
                    Text(statusMessage).font(.subheadline).foregroundStyle(Palette.text)
                }
            }
        }
        .fileExporter(
            isPresented: $exporting,
            document: exportDoc,
            contentType: .json,
            defaultFilename: backupFilename()
        ) { result in
            switch result {
            case .success: statusMessage = "Backup saved at \(Date.now.formatted(date: .abbreviated, time: .shortened))."
            case .failure(let err): statusMessage = err.localizedDescription
            }
        }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json]) { result in
            switch result {
            case .success(let url):
                let scoped = url.startAccessingSecurityScopedResource()
                defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                do {
                    let raw = try String(contentsOf: url, encoding: .utf8)
                    let preview = store.app.previewRestore(rawJson: raw)
                    if preview.valid {
                        pendingRestoreJson = raw
                        pendingPreview = preview
                    } else {
                        statusMessage = preview.error
                    }
                } catch {
                    statusMessage = error.localizedDescription
                }
            case .failure(let err):
                statusMessage = err.localizedDescription
            }
        }
        .alert(
            "Restore workout history?",
            isPresented: Binding(get: { pendingPreview != nil }, set: { if !$0 { pendingPreview = nil; pendingRestoreJson = nil } })
        ) {
            Button("Merge backup") {
                if let raw = pendingRestoreJson {
                    let res = store.app.mergeRestore(rawJson: raw)
                    if res.error.isEmpty {
                        statusMessage = "Merged \(res.sessionsRestored) workout(s), \(res.setsRestored) set revision(s), and \(res.exercisesRestored) custom exercise(s)."
                        store.refresh()
                    } else {
                        statusMessage = res.error
                    }
                }
                pendingPreview = nil
                pendingRestoreJson = nil
            }
            Button("Cancel", role: .cancel) {
                pendingPreview = nil
                pendingRestoreJson = nil
            }
        } message: {
            if let p = pendingPreview {
                Text("Found \(p.workoutCount) finished workout(s) and \(p.exerciseCount) custom exercise(s). Existing workouts will be preserved.")
            }
        }
    }

    private func backupFilename() -> String {
        let f = DateFormatter()
        f.dateFormat = "yyyyMMdd-HHmmss"
        return "REPULSE-\(f.string(from: .now)).json"
    }
}

struct RepulseBackupFile: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    let json: String
    init(json: String) { self.json = json }
    init(configuration: ReadConfiguration) throws {
        json = String(decoding: configuration.file.regularFileContents ?? Data(), as: UTF8.self)
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: Data(json.utf8))
    }
}
