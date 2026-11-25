import RepulseCore
import SwiftUI

/// The Bowflex PR3000 screen, 1:1 with Android's Pr3000Screen.kt: watch HR tile, session chips,
/// machine view / body area wheel / searchable list, scroll-to rod banks, last-used rods per exercise,
/// set logging & feel coach, and rod-aware set editing.
struct Pr3000View: View {
    @EnvironmentObject var store: WorkoutStore
    @AppStorage("pr3000View") private var view = "machine"
    @State private var exerciseId: String?
    @State private var station: String?
    @State private var area = "CHEST"
    @State private var search = ""
    @State private var rods: Set<String> = []
    @State private var reps = 10
    @State private var feedback: Logged?
    @State private var mirrorNote: String?
    @State private var followed: String?
    @State private var appliedEightyPreset = false

    struct Logged: Identifiable { let id = UUID(); let exerciseId: String; let name: String; let reps: Int; let rods: [String]; let text: String }

    private var api: BowflexApi { store.app.bowflex }

    var body: some View {
        let session = api.session()
        let exercise = exerciseId.flatMap { api.exercise(id: $0) }
        ScrollViewReader { proxy in
            ScreenScaffold(title: "Bowflex PR3000") {
                if store.heartRate > 0 {
                    StatTile(value: "\(store.heartRate)", unit: "bpm", label: "Watch heart rate")
                }

                sessionCard(session)

                FlowLayout(spacing: 8) {
                    Chip(label: "Machine view", selected: view == "machine") { view = "machine" }
                    Chip(label: "By body area", selected: view == "area") {
                        view = "area"
                        if let e = exercise, let first = e.areas.first, let key = api.areas().first(where: { $0.title == first })?.key { area = key }
                    }
                    Chip(label: "Exercise list", selected: view == "list") { view = "list" }
                }

                switch view {
                case "area": areaView(exercise)
                case "list": listView(exercise)
                default: machineView(exercise, session) {
                    withAnimation { proxy.scrollTo("rod-banks-anchor", anchor: .top) }
                }
                }

                if let e = exercise {
                    exercisePanel(e, session) {
                        withAnimation { proxy.scrollTo("rod-banks-anchor", anchor: .top) }
                    }
                } else {
                    Hint(view == "machine" && station == nil ? "Choose a station, then an exercise." : "Choose an exercise to record a set.")
                }
            }
        }
        .onAppear { follow(session) }
        .onChange(of: exerciseId) { _, _ in store.watch.clearMachineSet() }
        .onChange(of: rods) { _, _ in store.watch.clearMachineSet() }
        .onChange(of: reps) { _, _ in store.watch.clearMachineSet() }
        .onChange(of: session?.currentExerciseId) { _, _ in follow(session) }
        .sheet(item: $feedback) { logged in
            SetFeedbackSheet(exerciseName: logged.name, described: logged.text, suggest: { feel in
                api.suggest(exerciseId: logged.exerciseId, reps: Int32(logged.reps), rodIds: logged.rods, feel: feel)
            }, apply: { s in
                if s.reps > 0 { reps = Int(s.reps) }
                if s.hasRods { rods = Set(s.rodIds) }
            })
        }
        .alert("Partial mirror", isPresented: Binding(get: { mirrorNote != nil }, set: { if !$0 { mirrorNote = nil } })) {
            Button("OK") { mirrorNote = nil }
        } message: { Text(mirrorNote ?? "") }
    }

    // Follow the workout's current exercise and load its last-used rods cleanly.
    private func follow(_ session: SessionInfo?) {
        guard let id = session?.currentExerciseId, !id.isEmpty, id != followed else { return }
        followed = id
        exerciseId = id
        let ex = api.exercise(id: id)
        station = ex?.station.isEmpty == true ? nil : ex?.station
        if let item = session?.items.first(where: { $0.current }), item.targetReps > 0 { reps = Int(item.targetReps) }
        if !appliedEightyPreset, let live = store.live, live.setCount == 0, live.title.contains("80") {
            let preset = api.applyPreset(id: "preset.50_30")
            if preset.message.isEmpty {
                rods = Set(preset.rodIds)
                appliedEightyPreset = true
                return
            }
        }
        if let last = api.lastUsed(exerciseId: id), last.available {
            rods = Set(last.rodIds)
        }
    }

    private func choose(_ e: ExerciseInfo) {
        exerciseId = e.id
        station = e.station.isEmpty ? station : e.station
        if let last = api.lastUsed(exerciseId: e.id), last.available {
            rods = Set(last.rodIds)
        }
        if let error = api.choose(exerciseId: e.id) { store.message = error }
        store.refresh()
    }

    // MARK: Session

    @ViewBuilder private func sessionCard(_ s: SessionInfo?) -> some View {
        Panel {
            if let s {
                Text(s.title).font(.headline).foregroundStyle(Palette.text)
                Text(s.statusText).foregroundStyle(Palette.text)
                if !s.items.isEmpty {
                    FlowLayout(spacing: 8) {
                        ForEach(s.items, id: \.index) { item in
                            Chip(label: "\(item.index + 1). \(item.name)" + (item.done > 0 ? " (\(item.done))" : item.skipped ? " (skipped)" : ""), selected: item.current, check: true) {
                                store.report(api.selectIndex(index: item.index))
                                if let e = api.exercise(id: item.exerciseId) {
                                    exerciseId = e.id
                                    station = e.station.isEmpty ? station : e.station
                                    if let last = api.lastUsed(exerciseId: e.id), last.available { rods = Set(last.rodIds) }
                                }
                            }
                        }
                    }
                }
                Button("Workout overview & finish") { store.screen = .workout }
                    .font(.subheadline.weight(.semibold)).foregroundStyle(Palette.mint)
                    .padding(.horizontal, 16).frame(minHeight: 40).background(Palette.mintDeep, in: Capsule())
            } else {
                Text("No workout running").font(.headline).foregroundStyle(Palette.text)
                Button("Start saved routine") { store.startRoutine(store.app.fullBodyRoutineId()) }.buttonStyle(FilledButton())
                Hint("Or choose a station and exercise below. The workout starts when you record the first set.")
            }
        }
    }

    // MARK: Views

    @ViewBuilder private func machineView(_ exercise: ExerciseInfo?, _ s: SessionInfo?, scrollToRods: @escaping () -> Void) -> some View {
        let resting = (store.live?.restLeftMs ?? -1) > 0
        let moving = s != nil && s?.paused == false && !resting && exercise.map { !$0.station.isEmpty } == true
        let usesRods = exercise?.usesRods == true
        Pr3000Schematic(
            selected: station, floorSeated: exercise?.floorSeated == true, moving: moving,
            leftRods: api.rods(side: "LEFT").sorted { $0.nominalLb > $1.nominalLb },
            rightRods: api.rods(side: "RIGHT").sorted { $0.nominalLb > $1.nominalLb },
            selectedRods: usesRods ? rods : [],
            onToggleRod: usesRods ? { id in toggle(id) } : nil,
            onSelect: { st in
                station = st
                if exercise?.station != st { exerciseId = nil }
            },
            onRods: usesRods ? scrollToRods : nil,
            stations: api.stations()
        )
        if usesRods { Hint("Tap a rod cap to toggle it. Rod banks shows each rating and both totals.") }
        if moving { Hint("Tempo preview · follow your own pace") }
        if let station, let title = api.stations().first(where: { $0.key == station })?.title {
            SectionTitle("\(title) exercises")
            let here = api.atStation(station: station)
            if here.isEmpty { Hint("No exercises at this station yet.") }
            ForEach(here, id: \.id) { e in SelectRow(selected: e.id == exercise?.id, title: e.name, subtitle: e.manualName.isEmpty ? nil : "Manual: \(e.manualName)") { choose(e) } }
        }
        SectionTitle("Off the machine")
        ForEach(api.offMachine(), id: \.id) { e in SelectRow(selected: e.id == exercise?.id, title: e.name, subtitle: e.kindLabel) { choose(e) } }
    }

    @ViewBuilder private func areaView(_ exercise: ExerciseInfo?) -> some View {
        FlowLayout(spacing: 8) {
            ForEach(api.areas(), id: \.key) { a in Chip(label: a.title, selected: a.key == area, check: true) { area = a.key } }
        }
        let here = api.inArea(area: area)
        let title = api.areas().first { $0.key == area }?.title ?? ""
        if here.isEmpty {
            Hint("No \(title.lowercased()) exercises yet.")
        } else {
            Panel {
                HStack {
                    Text("\(title) exercise").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                    Spacer()
                    Tag(text: exercise.flatMap { e in here.contains { $0.id == e.id } ? e.name : nil } ?? "Scroll to choose", accent: true)
                }
                ExerciseWheel(items: here, selectedId: exercise?.id) { choose($0) }.id(area)
                if let e = exercise, here.contains(where: { $0.id == e.id }) {
                    let where_ = e.station.isEmpty ? e.kindLabel : "\(e.stationNumber). \(e.stationTitle)"
                    let also = e.areas.filter { $0 != title }.joined(separator: ", ")
                    Hint(also.isEmpty ? where_ : "\(where_) · also works \(also)")
                }
            }
        }
    }

    @ViewBuilder private func listView(_ exercise: ExerciseInfo?) -> some View {
        TextField("Search exercises", text: $search)
            .padding(14).background(Palette.card, in: RoundedRectangle(cornerRadius: 14)).foregroundStyle(Palette.text)
        let matching = api.search(query: search)
        if matching.isEmpty { Hint("No matching exercises.") }
        ForEach(api.stations(), id: \.key) { st in
            let here = matching.filter { $0.station == st.key }
            if !here.isEmpty {
                SectionTitle("\(here[0].stationNumber). \(st.title)")
                ForEach(here, id: \.id) { e in SelectRow(selected: e.id == exercise?.id, title: e.name, subtitle: e.manualName.isEmpty ? nil : "Manual: \(e.manualName)") { choose(e) } }
            }
        }
        let off = matching.filter { $0.station.isEmpty }
        if !off.isEmpty {
            SectionTitle("Off the machine")
            ForEach(off, id: \.id) { e in SelectRow(selected: e.id == exercise?.id, title: e.name, subtitle: e.kindLabel) { choose(e) } }
        }
    }

    // MARK: Current exercise

    @ViewBuilder private func exercisePanel(_ e: ExerciseInfo, _ s: SessionInfo?, scrollToRods: @escaping () -> Void) -> some View {
        let rodSummary = "Left \(api.sideTotal(side: "LEFT", rodIds: Array(rods))) · Right \(api.sideTotal(side: "RIGHT", rodIds: Array(rods))) lb nominal"
        Panel(highlight: true) {
            Eyebrow(e.kindLabel, accent: true)
            Text(e.name).font(.title2.bold()).foregroundStyle(Palette.text).accessibilityAddTraits(.isHeader)
            FlowLayout(spacing: 6) { ForEach(e.muscles, id: \.self) { Tag(text: $0, accent: true) } }
            if let item = s?.items.first(where: { $0.exerciseId == e.id }) {
                SetProgressRow(item: item)
                TargetsEditor(item: item)
            }
            if e.floorSeated { Text("Position: seated on the floor").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text) }
            if !e.stationNote.isEmpty { Hint(e.stationNote) }
            if !e.station.isEmpty && !e.stationVerified { Hint("Station not confirmed in the manual text.") }
        }
        if e.usesRods {
            HStack {
                Text(rodSummary).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                Spacer()
                Button("Adjust rods", action: scrollToRods).buttonStyle(OutlineButton())
            }
        } else if e.kind != "BODYWEIGHT" {
            Hint("Sets of this kind are logged on the workout screen.")
        }
        if e.usesRods || e.kind == "BODYWEIGHT" {
            NumberStepper(label: "Reps", value: $reps, min: 1)
            Button("End set · \(reps) reps") { record(e) }
                .buttonStyle(FilledButton()).disabled(s?.paused == true)
            if s?.currentExerciseId == e.id, store.live?.paused == false,
               (store.live?.restLeftMs ?? 0) <= 0, !e.usesRods || !rods.isEmpty {
                Button("Send set to Apple Watch") {
                    store.watch.prepareMachineSet(exercise: e.id, target: reps, rods: Array(rods))
                    store.message = "Sent set target to Apple Watch."
                }
                .buttonStyle(OutlineButton())
            }
            if s?.paused == true { Hint("Resume the workout to record sets.") }
        } else {
            Button("Open workout screen") { store.screen = .workout }.buttonStyle(OutlineButton())
        }
        if s != nil { RestCard() }
        if e.usesRods {
            rodBanks(e).id("rod-banks-anchor")
        }
        if s != nil {
            SectionTitle("This workout: \(e.name)")
            SetList(
                exerciseId: e.id,
                kind: e.kind,
                currentRodIds: e.usesRods ? Array(rods) : nil,
                currentRodSummary: e.usesRods ? rodSummary : nil
            )
        }
        if let m = store.message { Text(m).font(.subheadline).foregroundStyle(Palette.mint) }
    }

    private func record(_ e: ExerciseInfo) {
        let r = api.record(exerciseId: e.id, reps: Int32(reps), rodIds: Array(rods))
        if !r.error.isEmpty { store.message = r.error; return }
        store.message = r.message.isEmpty ? nil : r.message
        store.refresh()
        let text = api.sets(exerciseId: e.id).last?.text ?? "\(reps) reps"
        feedback = Logged(exerciseId: e.id, name: e.name, reps: reps, rods: e.usesRods ? Array(rods) : [], text: text)
    }

    private func toggle(_ id: String) { if rods.contains(id) { rods.remove(id) } else { rods.insert(id) } }

    // MARK: Rod banks

    @ViewBuilder private func rodBanks(_ e: ExerciseInfo) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("Power Rods")
            Hint("Left and right are as you sit on the seat, facing away from the rod box. This is REPULSE's convention; the manual doesn't name sides.")
            ForEach(["LEFT", "RIGHT"], id: \.self) { side in
                let label = side == "LEFT" ? "Left" : "Right"
                let total = api.sideTotal(side: side, rodIds: Array(rods))
                Panel {
                    Text("\(label) side: \(total) lb nominal").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                    Text(api.sideText(side: side, rodIds: Array(rods))).font(.footnote).foregroundStyle(Palette.muted)
                    FlowLayout(spacing: 8) {
                        ForEach(api.rods(side: side), id: \.id) { rod in
                            Chip(label: rod.label, selected: rods.contains(rod.id), check: true) { toggle(rod.id) }
                                .accessibilityLabel("\(label) \(rod.label) rod")
                        }
                    }
                    Button("Clear \(label.lowercased())") { rods = Set(api.clearSide(side: side, rodIds: Array(rods))) }
                        .disabled(total == 0).foregroundStyle(Palette.mint)
                }
            }
            FlowLayout(spacing: 8) {
                ForEach(["LEFT", "RIGHT"], id: \.self) { from in
                    Button("Mirror \(from == "LEFT" ? "left → right" : "right → left")") {
                        let r = api.mirror(from: from, rodIds: Array(rods))
                        rods = Set(r.rodIds)
                        if !r.message.isEmpty { mirrorNote = r.message }
                    }.buttonStyle(OutlineButton())
                }
                Button("Clear both sides") { rods = [] }.foregroundStyle(Palette.mint).frame(minHeight: 40)
            }
            ForEach(api.presets(), id: \.key) { p in
                Button("Apply preset: \(p.title)") {
                    let r = api.applyPreset(id: p.key)
                    if r.message.isEmpty { rods = Set(r.rodIds) } else { store.message = r.message }
                }.buttonStyle(OutlineButton())
            }
            if let last = api.lastUsed(exerciseId: e.id) {
                Panel {
                    Text("Last used for \(e.name)").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                    Text(last.summary).foregroundStyle(Palette.text)
                    Button("Use last-used rods") {
                        if last.available { rods = Set(last.rodIds) } else { store.message = "Some of those rods are no longer in your active inventory." }
                    }.foregroundStyle(Palette.mint)
                }
            }
            Hint("Sums are nominal rod ratings. Actual resistance varies (the manual notes temperature and humidity). REPULSE has no connection to your PR3000: this is a record of what you clip on.")
        }
    }
}

/// A radio row: title and subtitle, selected with a filled circle.
struct SelectRow: View {
    let selected: Bool
    let title: String
    let subtitle: String?
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: selected ? "largecircle.fill.circle" : "circle").font(.title3).foregroundStyle(selected ? Palette.mint : Palette.muted)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(selected ? .headline : .body).foregroundStyle(Palette.text)
                    if let subtitle { Text(subtitle).font(.footnote).foregroundStyle(Palette.muted) }
                }
                Spacer()
            }
            .frame(minHeight: 48)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }
}

/// A scroll wheel of exercises; the one in the middle is chosen, with a tick per row.
struct ExerciseWheel: View {
    let items: [ExerciseInfo]
    let selectedId: String?
    let onSelect: (ExerciseInfo) -> Void
    @State private var centered: String?

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 18).fill(Palette.cardHighest).frame(height: 44)
            ScrollView(.vertical, showsIndicators: false) {
                LazyVStack(spacing: 0) {
                    ForEach(items, id: \.id) { e in
                        let distance = abs((items.firstIndex { $0.id == e.id } ?? 0) - (items.firstIndex { $0.id == centered } ?? 0))
                        Text(e.name)
                            .font(.system(size: distance == 0 ? 20 : 16, weight: distance == 0 ? .semibold : .regular))
                            .foregroundStyle(Palette.text.opacity(distance == 0 ? 1 : distance == 1 ? 0.6 : 0.3))
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .id(e.id)
                            .onTapGesture { withAnimation { centered = e.id } }
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollPosition(id: $centered, anchor: .center)
            .contentMargins(.vertical, 88, for: .scrollContent)
        }
        .frame(height: 220)
        .sensoryFeedback(.selection, trigger: centered)
        .onAppear { centered = selectedId ?? items.first?.id }
        .onChange(of: centered) { _, id in
            if let id, id != selectedId, let e = items.first(where: { $0.id == id }) { onSelect(e) }
        }
    }
}

/// A screen over the tabs with a back arrow and title (Android's RepulseScaffold).
struct ScreenScaffold<Content: View>: View {
    @EnvironmentObject var store: WorkoutStore
    let title: String
    var onBack: (() -> Void)? = nil
    @ViewBuilder var content: () -> Content
    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                Button { if let onBack { onBack() } else { store.screen = nil } } label: { GlyphIcon(glyph: .back, color: Palette.text, size: 24).frame(width: 44, height: 44) }
                    .accessibilityLabel("Back")
                Text(title).font(.title2.bold()).foregroundStyle(Palette.text)
                Spacer()
            }
            .padding(.horizontal, 8)
            ScrollView {
                VStack(alignment: .leading, spacing: 14, content: content)
                    .padding(.horizontal, 16).padding(.bottom, 60)
            }
        }
        .background(Palette.background.ignoresSafeArea())
    }
}
