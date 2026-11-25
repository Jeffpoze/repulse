import Charts
import RepulseCore
import SwiftUI

extension HistoryItem {
    var date: Date { Date(timeIntervalSince1970: Double(startedAtEpochMs) / 1000) }
}

extension BadgeItem: @retroactive Identifiable {}

// MARK: - Summary Tab (1:1 parity with Android HomeScreen.kt)

struct SummaryView: View {
    @EnvironmentObject var store: WorkoutStore
    let openWorkout: () -> Void
    let openProgress: (String) -> Void

    @State private var editingWeight = false
    @State private var weightText = ""
    @State private var selectedBadge: BadgeItem?

    var body: some View {
        let insights = store.insights
        let journal = store.journal
        let unit = store.app.weightUnitSymbol()
        let div = unit == "kg" ? 1.0 : 0.45359237
        let streak = Int(insights?.weekStreak ?? 0)
        let weekWorkouts = Int(insights?.weekWorkouts ?? 0)
        let weekMinutes = Int(insights?.weekActiveMinutes ?? 0)
        let weekSets = Int(insights?.weekSets ?? 0)
        let daysTrained = Set((insights?.daysTrained ?? []).map { Int(truncating: $0) })
        let todayDow = Int(insights?.todayDayOfWeek ?? 1)
        let weekKcal = journal?.weeks.last.map { Int($0.activeKcal) }
        let unlockedBadges = (journal?.badges ?? []).filter(\.unlocked).sorted { $0.latestEpochMs > $1.latestEpochMs }

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                // Header: date eyebrow + Wordmark + streak tag
                HStack(alignment: .center) {
                    VStack(alignment: .leading, spacing: 6) {
                        Eyebrow(Date.now.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated)))
                        Image("Wordmark")
                            .resizable()
                            .scaledToFit()
                            .frame(maxWidth: 200, maxHeight: 54, alignment: .leading)
                            .accessibilityLabel("REPULSE")
                    }
                    Spacer()
                    if streak > 0 {
                        Tag(text: "\(streak)-week streak", accent: true)
                    }
                }
                .padding(.top, 8)

                Text("Summary")
                    .font(.system(size: 36, weight: .black))
                    .foregroundStyle(Palette.text)

                if !store.loadError.isEmpty {
                    Panel {
                        Eyebrow("Storage warning", accent: true)
                        Hint("Previous workout file could not be read (\(store.loadError)). Export or restore a backup before saving.")
                    }
                }

                // Live Workout Banner (when a workout is active)
                if let live = store.live {
                    Button {
                        store.screen = live.cardKind == "bowflex" ? .pr3000 : .workout
                    } label: {
                        HStack(spacing: 12) {
                            if !live.paused { LiveDot() }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(live.title).font(.headline).foregroundStyle(Palette.text)
                                HStack(spacing: 4) {
                                    if live.paused { Text("Paused ·").font(.subheadline).foregroundStyle(Palette.muted) }
                                    Text(live.clockText).font(.number(22)).foregroundStyle(Palette.mint)
                                }
                            }
                            Spacer()
                            Text("Resume").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.mint)
                        }
                        .padding(18)
                        .background(Palette.mintDeep, in: RoundedRectangle(cornerRadius: 24))
                        .overlay(RoundedRectangle(cornerRadius: 24).stroke(Palette.mint.opacity(0.55), lineWidth: 1))
                    }
                    .buttonStyle(PressableButtonStyle())
                }

                // Activity this week
                Eyebrow("Activity this week")
                Button { openProgress("Overview") } label: {
                    Panel {
                        HStack(spacing: 16) {
                            VStack(alignment: .leading, spacing: 10) {
                                RingStat(label: "Workouts", value: "\(weekWorkouts)/4", color: Palette.mint)
                                RingStat(label: "Active", value: "\(weekMinutes)/150", unit: "min", color: Palette.lime)
                                RingStat(label: "Sets", value: "\(weekSets)", color: Palette.text)
                            }
                            Spacer()
                            ActivityRings(
                                fractions: [Double(weekWorkouts) / 4.0, Double(weekMinutes) / 150.0],
                                colors: [Palette.mint, Palette.lime],
                                size: 132,
                                stroke: 16
                            )
                        }
                        WeekStrip(trained: daysTrained, today: todayDow)
                            .padding(.top, 4)
                    }
                }
                .buttonStyle(PressableButtonStyle())

                // Recent Workouts
                HStack {
                    Eyebrow("Workouts")
                    Spacer()
                    if !store.history.isEmpty {
                        Button("Show more") { store.screen = .history }
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(Palette.mint)
                    }
                }
                if store.history.isEmpty {
                    Panel {
                        Text("No workouts yet").font(.headline).foregroundStyle(Palette.text)
                        Hint("Start one from the Workout tab. Your finished workouts show up here.")
                        Button("Choose a workout", action: openWorkout).buttonStyle(FilledButton())
                    }
                } else {
                    ForEach(store.history.prefix(3), id: \.id) { w in
                        RecentWorkoutRow(workout: w) { store.screen = .session(w.id) }
                    }
                }

                // Body & energy
                Eyebrow("Body & energy")
                BodyEnergyPanel(
                    health: store.health,
                    manualKg: store.app.bodyWeightKg(),
                    journalKg: store.app.journalWeightKg(),
                    weightUnit: unit,
                    calories: weekKcal.flatMap { $0 > 0 ? $0 : nil }
                ) {
                    let kg = store.app.effectiveWeightKgOrZero()
                    weightText = kg > 0 ? String(format: "%.1f", kg / div) : ""
                    editingWeight = true
                }

                // Awards shelf
                HStack {
                    Eyebrow("Awards")
                    Spacer()
                    Button("Show all") { openProgress("Awards") }
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Palette.mint)
                }
                Panel {
                    if unlockedBadges.isEmpty {
                        Hint("Finish workouts, hit streaks and set new bests to unlock achievements.")
                    } else {
                        BadgeRowView(badges: Array(unlockedBadges.prefix(6))) { selectedBadge = $0 }
                    }
                }

                // Apple Watch Sync Panel
                WatchSyncStatusPanel(watch: store.watch)

                // Muscle coverage · last 7 days
                if let muscles = insights?.muscleSets7d, !muscles.isEmpty {
                    Panel {
                        Eyebrow("Muscle coverage · last 7 days")
                        MuscleCoverageView(muscles: muscles)
                        Hint("Sets per muscle group from finished workouts. Built-in exercises only.")
                    }
                }

                // Personal bests
                Panel {
                    Eyebrow("Personal bests")
                    let bests = Array((insights?.bests ?? []).prefix(4))
                    if bests.isEmpty {
                        Hint("Finish a workout to start tracking your best sets.")
                    } else {
                        ForEach(Array(bests.enumerated()), id: \.element.exerciseId) { idx, b in
                            HStack(alignment: .center) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(b.exerciseName).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                                    let ago = daysAgoLabel(epochMs: b.achievedAtEpochMs)
                                    let repsPart = b.reps > 0 ? " · × \(b.reps) reps" : ""
                                    Hint("\(b.metric)\(repsPart) · \(ago)")
                                }
                                Spacer()
                                HStack(alignment: .firstTextBaseline, spacing: 3) {
                                    Text(b.valueText).font(.number(22)).foregroundStyle(Palette.mint)
                                    Text(b.unit).font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
                                }
                            }
                            if idx < bests.count - 1 { Divider().overlay(Palette.cardHighest) }
                        }
                        Hint("Rod values are nominal ratings, summed across both sides.")
                    }
                }

                // Apple Health quick panel
                AppleHealthPanel(health: store.health, weightUnit: unit) {
                    store.screen = .health
                }

                // More / Quick Actions grid (exact Android HomeScreen.kt parity)
                Eyebrow("More")
                HStack(spacing: 10) {
                    ActionTile(title: "Empty workout", subtitle: "Log anything", enabled: store.live == nil) {
                        store.startCustom()
                    }
                    ActionTile(title: "Routines", subtitle: "\(store.app.bowflex.routines().count) saved") {
                        store.screen = .routines
                    }
                }
                HStack(spacing: 10) {
                    ActionTile(title: "History", subtitle: "\(store.history.count) workouts") {
                        store.screen = .history
                    }
                    ActionTile(title: "Exercises", subtitle: "\(store.app.bowflex.catalog().count) in catalog") {
                        store.screen = .catalog
                    }
                }
                ActionTile(title: "Power Rods & settings", subtitle: "Inventory, presets, rest timer, units") {
                    store.screen = .equipment
                }
                ActionTile(
                    title: "AI Coach · ChatGPT & Gemini",
                    subtitle: store.aiCoach.hasSyncEndpoint ? "Live sync configured · 1-tap coaching" : "Send weekly workouts & nutrition to your AI"
                ) {
                    store.screen = .aiCoach
                }
                ActionTile(
                    title: "Phone sync",
                    subtitle: store.phoneSync.paired ? "On · encrypted iPhone ↔ Android sync" : "iPhone and Android, encrypted"
                ) {
                    store.screen = .phoneSync
                }
                ActionTile(
                    title: "Connect NutriJournal",
                    subtitle: store.nutriJournal.connected ? "Connected · encrypted sync" : "Encrypted workout and weight sync"
                ) {
                    store.screen = .nutrijournal
                }
                ActionTile(title: "Workout backups", subtitle: "Local copies, iCloud Drive and restore") {
                    store.screen = .backup
                }
                ActionTile(
                    title: "Apple Health",
                    subtitle: store.health.isConnected ? "Connected · workouts, HR & GPS routes" : "Sync workouts, heart rate and body weight"
                ) {
                    store.screen = .health
                }

                if store.live != nil {
                    Hint("Finish the current workout to start another.")
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 130)
        }
        .background(Palette.background)
        .sheet(item: $selectedBadge) { BadgeDetailSheet(badge: $0) }
        .alert("Body weight (\(unit))", isPresented: $editingWeight) {
            TextField("Weight in \(unit)", text: $weightText).keyboardType(.decimalPad)
            Button("Save") {
                if let val = Double(weightText), val > 0 {
                    let kg = unit == "kg" ? val : val * 0.45359237
                    store.app.setBodyWeightKg(kg: kg)
                    store.refresh()
                    Task { await store.health.writeWeight(kg) }
                }
            }
            if store.app.hasManualWeight() {
                Button("Clear manual", role: .destructive) {
                    store.app.clearBodyWeight()
                    store.refresh()
                }
            }
            Button("Cancel", role: .cancel) {}
        }
    }

    private func daysAgoLabel(epochMs: Int64) -> String {
        let d = Date(timeIntervalSince1970: Double(epochMs) / 1000)
        let days = Calendar.current.dateComponents([.day], from: Calendar.current.startOfDay(for: d), to: Calendar.current.startOfDay(for: .now)).day ?? 0
        if days <= 0 { return "today" }
        return "\(days)d ago"
    }
}

private struct WatchSyncStatusPanel: View {
    @ObservedObject var watch: WatchLink
    var body: some View {
        Panel {
            Eyebrow("Apple Watch", accent: watch.paired && watch.watchAppInstalled)
            HStack(spacing: 10) {
                if watch.reachable { LiveDot() }
                VStack(alignment: .leading, spacing: 2) {
                    Text(watch.status).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                    if let d = watch.lastSyncDate {
                        Text("Last synced \(d.formatted(.relative(presentation: .named)))")
                            .font(.caption).foregroundStyle(Palette.muted)
                    } else {
                        Text("Standalone workouts, live heart rate, calories & Action Button ready.")
                            .font(.caption).foregroundStyle(Palette.muted)
                    }
                }
            }
        }
    }
}

// MARK: - Progress Tab (1:1 parity with Android ProgressScreens.kt + ProgressPanel.kt)

struct HistoryView: View {
    @EnvironmentObject var store: WorkoutStore
    @Binding var section: String

    @State private var selectedBadge: BadgeItem?
    @State private var selectedDay: Date = Calendar.current.startOfDay(for: .now)
    @State private var shownMonth: Date = Calendar.current.startOfDay(for: .now)

    private let tabs = ["Overview", "Calendar", "Workouts", "Awards"]

    var body: some View {
        let insights = store.insights
        let journal = store.journal

        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("Progress")
                    .font(.system(size: 36, weight: .black))
                    .foregroundStyle(Palette.text)
                    .padding(.top, 12)

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(tabs, id: \.self) { t in
                            Chip(label: t, selected: section == t, check: true) {
                                section = t
                            }
                        }
                    }
                }

                switch section {
                case "Calendar":
                    calendarSection(journal: journal)
                case "Workouts":
                    workoutsListSection
                case "Awards":
                    awardsSection(journal: journal)
                default:
                    overviewSection(insights: insights, journal: journal)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 130)
        }
        .background(Palette.background)
        .sheet(item: $selectedBadge) { BadgeDetailSheet(badge: $0) }
    }

    // MARK: Overview

    @ViewBuilder
    private func overviewSection(insights: InsightsSnapshot?, journal: JournalSnapshot?) -> some View {
        // 1. Latest Workout Card
        if let latest = journal?.latest {
            Button { store.screen = .session(latest.id) } label: {
                Panel {
                    Eyebrow("Latest workout", accent: true)
                    HStack {
                        Text(latest.title).font(.title3.bold()).foregroundStyle(Palette.text)
                        Spacer()
                        Text(Date(timeIntervalSince1970: Double(latest.startedAtEpochMs) / 1000), format: .dateTime.weekday(.abbreviated).day().month(.abbreviated).hour().minute())
                            .font(.caption).foregroundStyle(Palette.muted)
                    }
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                        StatTile(value: formatSec(Int(latest.activeSeconds)), label: "Time")
                        StatTile(
                            value: latest.activeKcal >= 0 ? "\(latest.activeKcal)" : "—",
                            unit: "cal",
                            label: "Calories" + (latest.measured ? " · watch" : latest.activeKcal >= 0 ? " · est." : "")
                        )
                        if latest.burnRate >= 0 {
                            StatTile(value: String(format: "%.1f", latest.burnRate), unit: "cal/min", label: "Avg burn rate")
                        }
                        if !latest.outdoorKind.isEmpty {
                            StatTile(value: String(format: "%.2f", latest.meters / 1000), unit: "km", label: "Distance")
                        } else if latest.heaviestRodLb > 0 {
                            StatTile(value: "\(latest.heaviestRodLb)", unit: "lb", label: "Top rods")
                            StatTile(value: latest.rodVolumeLb.formatted(), unit: "lb", label: "Volume")
                        } else {
                            StatTile(value: "\(latest.reps)", unit: "reps", label: "\(latest.sets) sets")
                        }
                    }
                    let hrSamples = store.app.heartRateSamples(sessionId: latest.id)
                    if !hrSamples.isEmpty {
                        HStack {
                            Text("Heart rate · avg \(latest.avgHr) · max \(latest.maxHr) bpm")
                                .font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
                        }
                        HeartRateScatterChart(samples: hrSamples)
                    }
                }
            }
            .buttonStyle(PressableButtonStyle())
        } else {
            Panel {
                Text("No finished workouts yet").font(.headline).foregroundStyle(Palette.text)
                Hint("Finish your first workout to unlock weekly calorie trends, goals and exercise progress.")
            }
        }

        // 2. Calories burned · 4 weeks
        if let journal, !journal.weeks.isEmpty {
            WeeklyCaloriesPanel(journal: journal)
        }

        // 3. Goals this week (GoalRings)
        if let insights {
            Panel {
                Eyebrow("Goals this week")
                HStack(spacing: 16) {
                    VStack(spacing: 8) {
                        ZStack {
                            ProgressRing(fraction: Double(insights.weekActiveMinutes) / 150.0, size: 112, stroke: 12, color: Palette.lime)
                            VStack(spacing: 0) {
                                Text("\(insights.weekActiveMinutes)").font(.number(26)).foregroundStyle(Palette.text)
                                Text("min").font(.caption).foregroundStyle(Palette.muted)
                            }
                        }
                        Text("Time").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                        Text("of 150 min").font(.caption).foregroundStyle(Palette.muted)
                    }
                    .frame(maxWidth: .infinity)

                    VStack(spacing: 8) {
                        ZStack {
                            ProgressRing(fraction: Double(insights.weekWorkouts) / 4.0, size: 112, stroke: 12, color: Palette.mint)
                            VStack(spacing: 0) {
                                Text("\(insights.weekWorkouts)").font(.number(26)).foregroundStyle(Palette.text)
                                Text("of 4").font(.caption).foregroundStyle(Palette.muted)
                            }
                        }
                        Text("Consistency").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                        Text("of 4 workouts").font(.caption).foregroundStyle(Palette.muted)
                    }
                    .frame(maxWidth: .infinity)
                }
                .padding(.vertical, 4)
            }
        }

        // 4. ProgressPanel (7 / 30 / 90 days + Exercise trends)
        if let insights {
            ProgressTrendsPanel(insights: insights)
        }
    }

    // MARK: Calendar (custom dark grid with mint dots & gold badge rings)

    @ViewBuilder
    private func calendarSection(journal: JournalSnapshot?) -> some View {
        let cal = Calendar.current
        let workoutDaySet = Set(store.history.map { cal.startOfDay(for: $0.date) })
        let badgeDaySet: Set<Date> = {
            var set = Set<Date>()
            let byId = Dictionary(uniqueKeysWithValues: store.history.map { ($0.id, $0.date) })
            for b in journal?.badges ?? [] where b.unlocked {
                for wid in b.workoutIds {
                    if let d = byId[wid] { set.insert(cal.startOfDay(for: d)) }
                }
            }
            return set
        }()

        WorkoutCalendarGrid(
            shownMonth: $shownMonth,
            selectedDay: $selectedDay,
            workoutDays: workoutDaySet,
            badgeDays: badgeDaySet
        )

        Eyebrow(selectedDay.formatted(.dateTime.weekday(.wide).day().month(.wide)))

        let dayWorkouts = store.history.filter { cal.isDate($0.date, inSameDayAs: selectedDay) }
        if dayWorkouts.isEmpty {
            Hint("No workouts this day.")
        } else {
            ForEach(dayWorkouts, id: \.id) { w in
                RecentWorkoutRow(workout: w) { store.screen = .session(w.id) }
            }
        }

        let dayIds = Set(dayWorkouts.map(\.id))
        let dayBadges = (journal?.badges ?? []).filter { b in b.unlocked && b.workoutIds.contains(where: { dayIds.contains($0) }) }
        if !dayBadges.isEmpty {
            Eyebrow("Earned this day", accent: true)
            Panel {
                BadgeRowView(badges: dayBadges) { selectedBadge = $0 }
            }
        }
    }

    // MARK: Workouts List

    @ViewBuilder
    private var workoutsListSection: some View {
        if store.history.isEmpty {
            Hint("Finished workouts appear here.")
        } else {
            ForEach(store.history, id: \.id) { w in
                RecentWorkoutRow(workout: w) { store.screen = .session(w.id) }
            }
        }
    }

    // MARK: Achievements (28 HexBadges + AwardsList)

    @ViewBuilder
    private func awardsSection(journal: JournalSnapshot?) -> some View {
        let badges = journal?.badges ?? []
        let unlockedCount = badges.filter(\.unlocked).count

        VStack(alignment: .leading, spacing: 4) {
            Text("My Achievements").font(.title2.bold()).foregroundStyle(Palette.text)
            Text("You have \(unlockedCount) of \(badges.count) badges so far")
                .font(.subheadline).foregroundStyle(Palette.muted)
        }

        LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
            ForEach(badges, id: \.id) { badge in
                Button { selectedBadge = badge } label: {
                    VStack(spacing: 8) {
                        HexBadgeView(badge: badge, size: 62)
                        Text(badge.title)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(badge.unlocked ? Palette.text : Palette.muted)
                            .multilineTextAlignment(.center)
                            .lineLimit(2)
                            .frame(minHeight: 30, alignment: .top)
                        Text(badge.unlocked ? (badge.times > 1 ? "Earned \(badge.times)×" : "Unlocked") : "Locked")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(badge.unlocked ? Palette.mint : Palette.muted)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 14)
                    .padding(.horizontal, 6)
                    .background(Palette.card, in: RoundedRectangle(cornerRadius: 22))
                    .overlay(RoundedRectangle(cornerRadius: 22).stroke(badge.unlocked ? Palette.mint.opacity(0.35) : Palette.outlineVariant, lineWidth: 1))
                }
                .buttonStyle(PressableButtonStyle())
                .accessibilityIdentifier("award-" + badge.title)
            }
        }

        // AwardsList (Records & Strength milestones matching Android ProgressScreens.kt)
        let awards = journal?.awards ?? []
        if !awards.isEmpty {
            ForEach(["RECORD", "STRENGTH", "STREAK", "FIRST"], id: \.self) { kind in
                let group = awards.filter { $0.kind == kind }
                if !group.isEmpty {
                    let heading = switch kind {
                    case "RECORD": "Records"
                    case "STRENGTH": "Strength"
                    case "STREAK": "Streaks"
                    default: "Milestones"
                    }
                    Eyebrow(heading)
                    Panel {
                        ForEach(Array(group.enumerated()), id: \.offset) { idx, a in
                            HStack(spacing: 12) {
                                GlyphIcon(glyph: awardGlyph(a.kind), color: Palette.mint, size: 22)
                                    .frame(width: 44, height: 44)
                                    .background(Palette.mintDeep, in: Circle())
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(a.title).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                                    let datePart = a.atEpochMs > 0
                                        ? " · " + Date(timeIntervalSince1970: Double(a.atEpochMs) / 1000).formatted(.dateTime.day().month(.abbreviated))
                                        : ""
                                    Text(a.detail + datePart).font(.caption).foregroundStyle(Palette.muted)
                                }
                                Spacer()
                            }
                            if idx < group.count - 1 { Divider().overlay(Palette.cardHighest) }
                        }
                    }
                }
            }
        }
    }

    private func awardGlyph(_ kind: String) -> Glyph {
        switch kind {
        case "RECORD": .trophy
        case "STRENGTH": .machine
        case "STREAK": .flame
        default: .star
        }
    }
}

// MARK: - Weekly Calories 4-Week Bar Chart

private struct WeeklyCaloriesPanel: View {
    let journal: JournalSnapshot

    var body: some View {
        let weeks = journal.weeks
        let thisW = weeks.last?.activeKcal ?? 0
        let lastW = weeks.count >= 2 ? weeks[weeks.count - 2].activeKcal : 0
        let avg = journal.weeklyAverage

        Panel {
            Eyebrow("Calories burned · 4 weeks")
            HStack(spacing: 8) {
                StatTile(value: "\(lastW)", unit: "cal", label: "Last week")
                StatTile(value: "\(thisW)", unit: "cal", label: "This week")
                StatTile(value: avg >= 0 ? "\(avg)" : "—", unit: "cal", label: "Average")
            }
            Chart {
                ForEach(Array(weeks.enumerated()), id: \.offset) { idx, w in
                    BarMark(
                        x: .value("Week", w.label),
                        y: .value("Calories", Int(w.activeKcal))
                    )
                    .foregroundStyle(idx == weeks.count - 1 ? Palette.mint : Palette.mint.opacity(0.45))
                    .cornerRadius(8)
                }
                if avg > 0 {
                    RuleMark(y: .value("Average", Int(avg)))
                        .foregroundStyle(Color.white.opacity(0.8))
                        .lineStyle(StrokeStyle(lineWidth: 1.5, dash: [6, 5]))
                }
            }
            .frame(height: 150)
            Hint("Dashed line is your average over the previous weeks. Matches NutriJournal Burned active calories.")
        }
    }
}

// MARK: - ProgressPanel (7 / 30 / 90 days + Interactive Exercise Trends)

private struct ProgressTrendsPanel: View {
    let insights: InsightsSnapshot
    @State private var rangeDays = 7
    @State private var selectedExerciseId: String = ""
    @State private var showRods = true
    @State private var selectedSetIndex: Int = -1

    var body: some View {
        let nowDay = insights.trainingDays.last?.epochDay ?? Int32(Date.now.timeIntervalSince1970 / 86400)
        let todayEpoch = Int32(floor(Date.now.timeIntervalSince1970 / 86400))
        let anchorDay = max(nowDay, todayEpoch)
        let bucketSize = rangeDays == 7 ? 1 : (rangeDays == 30 ? 5 : 15)
        let bucketCount = rangeDays / bucketSize
        let startDay = anchorDay - Int32(rangeDays) + 1
        let dayMap = Dictionary(uniqueKeysWithValues: insights.trainingDays.map { ($0.epochDay, $0) })

        let rangeWorkouts = insights.trainingDays.filter { $0.epochDay >= startDay }.reduce(0) { $0 + Int($1.workouts) }
        let rangeSets = insights.trainingDays.filter { $0.epochDay >= startDay }.reduce(0) { $0 + Int($1.sets) }
        let rangeMin = insights.trainingDays.filter { $0.epochDay >= startDay }.reduce(Int64(0)) { $0 + $1.activeMillis } / 60_000

        let buckets: [(Int, Int)] = (0..<bucketCount).map { b in
            let from = startDay + Int32(b * bucketSize)
            let to = from + Int32(bucketSize) - 1
            let sum = (from...to).reduce(0) { acc, d in acc + Int(dayMap[d]?.sets ?? 0) }
            return (b, sum)
        }
        let maxBucket = max(1, buckets.map(\.1).max() ?? 1)

        Panel {
            Eyebrow("Progress")
            HStack(spacing: 8) {
                ForEach([7, 30, 90], id: \.self) { d in
                    Chip(label: "\(d) days", selected: rangeDays == d) { rangeDays = d }
                }
            }
            HStack(spacing: 8) {
                StatTile(value: "\(rangeWorkouts)", label: "Workouts")
                StatTile(value: "\(rangeSets)", label: "Sets")
                StatTile(value: "\(rangeMin)", unit: "min", label: "Active min")
            }

            Text(bucketSize == 1 ? "Sets by day" : "Sets per \(bucketSize) days")
                .font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
            HStack(alignment: .bottom, spacing: 6) {
                ForEach(buckets, id: \.0) { _, val in
                    let h = val == 0 ? 4.0 : max(8.0, 72.0 * Double(val) / Double(maxBucket))
                    RoundedRectangle(cornerRadius: 5)
                        .fill(val > 0 ? Palette.mint : Palette.cardHighest)
                        .frame(maxWidth: .infinity)
                        .frame(height: h)
                }
            }
            .frame(height: 76, alignment: .bottom)

            // Exercise trends
            if !insights.exerciseProgress.isEmpty {
                Divider().overlay(Palette.cardHighest).padding(.vertical, 4)
                let chosen = insights.exerciseProgress.first(where: { $0.exerciseId == selectedExerciseId }) ?? insights.exerciseProgress[0]
                let last7 = Array(chosen.sets.suffix(7))
                HStack {
                    Text("Exercise trends").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                    Spacer()
                    Menu {
                        ForEach(insights.exerciseProgress, id: \.exerciseId) { ex in
                            Button(ex.exerciseName) {
                                selectedExerciseId = ex.exerciseId
                                selectedSetIndex = -1
                            }
                        }
                    } label: {
                        HStack(spacing: 4) {
                            Text(chosen.exerciseName).lineLimit(1)
                            Image(systemName: "chevron.up.chevron.down").font(.caption)
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(Palette.mint)
                        .padding(.horizontal, 10).padding(.vertical, 6)
                        .background(Palette.mintDeep, in: Capsule())
                    }
                }

                if chosen.usesRods {
                    Button(showRods ? "Show reps" : "Show nominal rods") {
                        showRods.toggle()
                    }
                    .font(.caption.weight(.semibold)).foregroundStyle(Palette.mint)
                }

                let values = last7.map { (chosen.usesRods && showRods) ? Int($0.nominalRodsLb) : Int($0.reps) }
                let maxVal = max(1, values.max() ?? 1)
                let idx = (0..<last7.count).contains(selectedSetIndex) ? selectedSetIndex : max(0, last7.count - 1)

                HStack(alignment: .bottom, spacing: 8) {
                    ForEach(Array(last7.enumerated()), id: \.offset) { i, _ in
                        let v = values[i]
                        let h = v == 0 ? 6.0 : max(10.0, 68.0 * Double(v) / Double(maxVal))
                        VStack(spacing: 4) {
                            RoundedRectangle(cornerRadius: 5)
                                .fill(i == idx ? Palette.mint : Palette.mint.opacity(0.4))
                                .frame(maxWidth: .infinity)
                                .frame(height: h)
                            Text(i == idx ? "●" : "○")
                                .font(.caption2)
                                .foregroundStyle(i == idx ? Palette.mint : Palette.muted)
                        }
                        .contentShape(Rectangle())
                        .onTapGesture { selectedSetIndex = i }
                    }
                }
                .frame(height: 90, alignment: .bottom)

                if !last7.isEmpty {
                    let s = last7[idx]
                    let d = Date(timeIntervalSince1970: Double(s.atEpochMs) / 1000)
                    let detail = "\(d.formatted(.dateTime.day().month(.abbreviated))) · \(s.reps) reps" + (s.rodSummary.isEmpty ? "" : " · \(s.rodSummary)")
                    Hint(detail)
                }
            }
        }
    }
}

// MARK: - Custom Dark Calendar Grid (Android ProgressScreens.kt WorkoutCalendar parity)

private struct WorkoutCalendarGrid: View {
    @Binding var shownMonth: Date
    @Binding var selectedDay: Date
    let workoutDays: Set<Date>
    let badgeDays: Set<Date>

    private let headers = ["M", "T", "W", "T", "F", "S", "S"]

    var body: some View {
        let cal = Calendar.current
        let comps = cal.dateComponents([.year, .month], from: shownMonth)
        let firstOfMonth = cal.date(from: comps) ?? shownMonth
        let daysInMonth = cal.range(of: .day, in: .month, for: firstOfMonth)?.count ?? 30
        let firstWeekday = cal.component(.weekday, from: firstOfMonth) // 1=Sun, 2=Mon...
        let leadingBlanks = (firstWeekday + 5) % 7
        let today = cal.startOfDay(for: .now)

        Panel {
            HStack {
                Button {
                    if let prev = cal.date(byAdding: .month, value: -1, to: firstOfMonth) { shownMonth = prev }
                } label: {
                    Image(systemName: "chevron.left").font(.headline).foregroundStyle(Palette.mint).frame(width: 40, height: 40)
                }
                Spacer()
                Text(firstOfMonth, format: .dateTime.month(.wide).year())
                    .font(.headline).foregroundStyle(Palette.text)
                Spacer()
                Button {
                    if let next = cal.date(byAdding: .month, value: 1, to: firstOfMonth) { shownMonth = next }
                } label: {
                    Image(systemName: "chevron.right").font(.headline).foregroundStyle(Palette.mint).frame(width: 40, height: 40)
                }
            }

            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 7), spacing: 6) {
                ForEach(Array(headers.enumerated()), id: \.offset) { offset, h in
                    Text(h).font(.caption.weight(.semibold)).foregroundStyle(Palette.muted).id(-10 - offset)
                }
                ForEach((0..<leadingBlanks).map { -100 - $0 }, id: \.self) { _ in
                    Color.clear.frame(height: 44)
                }
                ForEach(1...daysInMonth, id: \.self) { day in
                    let date = cal.date(byAdding: .day, value: day - 1, to: firstOfMonth) ?? firstOfMonth
                    let start = cal.startOfDay(for: date)
                    let isSelected = cal.isDate(start, inSameDayAs: selectedDay)
                    let isToday = cal.isDate(start, inSameDayAs: today)
                    let hasWorkout = workoutDays.contains(start)
                    let hasBadge = badgeDays.contains(start)

                    Button { selectedDay = start } label: {
                        VStack(spacing: 3) {
                            Text("\(day)")
                                .font(.subheadline.weight(isToday || isSelected ? .bold : .regular))
                                .foregroundStyle(isToday ? Palette.mint : Palette.text)
                            Circle()
                                .fill(hasWorkout ? Palette.mint : Color.clear)
                                .frame(width: 5, height: 5)
                        }
                        .frame(width: 42, height: 42)
                        .background(isSelected ? Palette.mintDeep : Color.clear, in: Circle())
                        .overlay(Circle().stroke(hasBadge ? Palette.gold : Color.clear, lineWidth: 2))
                    }
                    .buttonStyle(.plain)
                    .id("day-\(day)")
                }
            }
            Hint("Dot: a workout that day. Gold ring: a badge earned that day.")
        }
    }
}

// MARK: - Heart Rate Scatter Chart (Android HistoryScreens.kt HeartRateChart parity)

struct HeartRateScatterChart: View {
    let samples: [HeartRatePoint]
    var body: some View {
        Chart(Array(samples.enumerated()), id: \.offset) { _, pt in
            PointMark(
                x: .value("Time", Date(timeIntervalSince1970: Double(pt.epochMs) / 1000)),
                y: .value("BPM", Int(pt.bpm))
            )
            .foregroundStyle(Palette.mint)
            .symbolSize(24)
        }
        .chartYScale(domain: .automatic(includesZero: false))
        .frame(height: 100)
    }
}

// MARK: - Full History Screen (pushed from Summary -> Show more / History)

struct FullHistoryScreen: View {
    @EnvironmentObject var store: WorkoutStore
    var body: some View {
        ScreenScaffold(title: "History") {
            if store.history.isEmpty {
                Hint("Finished workouts appear here.")
            } else {
                ForEach(store.history, id: \.id) { w in
                    RecentWorkoutRow(workout: w) { store.screen = .session(w.id) }
                }
            }
        }
    }
}

// MARK: - Session Detail Screen (1:1 parity with Android HistoryScreens.kt SessionDetailScreen)

struct SessionDetailScreen: View {
    @EnvironmentObject var store: WorkoutStore
    let sessionId: String
    @State private var confirmDelete = false
    @State private var healthStatus: String?
    @State private var selectedBadge: BadgeItem?

    var body: some View {
        let detail = store.app.sessionDetail(sessionId: sessionId)
        let route = store.outdoor.route(for: sessionId)
        let historyRow = store.history.first(where: { $0.id == sessionId })

        ScreenScaffold(title: "Workout") {
            if let d = detail {
                let started = Date(timeIntervalSince1970: Double(d.startedAtEpochMs) / 1000)
                Text(d.title).font(.title.bold()).foregroundStyle(Palette.text)
                Hint("\(started.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated).year().hour().minute())) · Active \(formatSec(Int(d.activeSeconds)))")
                Hint(d.totalsSummary)

                // Earned badges & PRs
                if !d.earnedBadges.isEmpty {
                    Eyebrow("Earned in this workout", accent: true)
                    Panel {
                        BadgeRowView(badges: d.earnedBadges) { selectedBadge = $0 }
                    }
                }
                if !d.records.isEmpty {
                    FlowLayout(spacing: 6) {
                        ForEach(d.records, id: \.self) { rec in
                            Tag(text: "New best · \(rec)", accent: true)
                        }
                    }
                }

                // Active & Elapsed time
                HStack(spacing: 8) {
                    StatTile(value: formatSec(Int(d.activeSeconds)), label: "Active time")
                    StatTile(value: formatSec(Int(d.elapsedSeconds)), label: "Elapsed time")
                }

                // Active & Total calories
                if d.activeKcal >= 0 {
                    let suffix = d.caloriesMeasured ? " · watch" : " · est."
                    HStack(spacing: 8) {
                        StatTile(value: "\(d.activeKcal)", unit: "cal", label: "Active calories\(suffix)")
                        StatTile(value: d.totalKcal >= 0 ? "\(d.totalKcal)" : "—", unit: "cal", label: "Total calories\(suffix)")
                    }
                    Hint(d.caloriesMeasured ? "Calories measured by Apple Watch." : "Estimated from body weight and duration.")
                }

                // Heart rate
                if !d.hrSamples.isEmpty {
                    HStack(spacing: 8) {
                        StatTile(value: "\(d.avgHr)", unit: "bpm", label: "Avg heart rate")
                        StatTile(value: "\(d.maxHr)", unit: "bpm", label: "Max heart rate")
                    }
                    Panel {
                        Eyebrow("Heart rate", accent: true)
                        HeartRateScatterChart(samples: d.hrSamples)
                        Hint("From Apple Watch (\(d.hrSamples.count) readings).")
                    }
                }

                // Outdoor Route + Summary
                if let route, route.allPoints.count >= 2 {
                    OutdoorRouteDetailCard(title: d.title, cardKind: d.cardKind, route: route)
                    WorkoutRouteSection(lib: store.savedRoutes, sessionId: sessionId, cardKind: d.cardKind, title: d.title, track: route)
                }
                if !d.outdoorKind.isEmpty {
                    Panel {
                        Eyebrow("Outdoor summary")
                        HStack(spacing: 8) {
                            StatTile(value: String(format: "%.2f", d.meters / 1000), unit: "km", label: "Distance")
                            let pace = d.meters > 0 && d.activeSeconds > 0 ? formatSec(Int(Double(d.activeSeconds) * 1000 / d.meters)) : "—"
                            StatTile(value: pace, unit: "/km", label: "Average pace")
                        }
                        if let steps = route?.steps, steps > 0 {
                            Hint("\(steps.formatted()) steps recorded.")
                        }
                    }
                }

                // Recorded Sets grouped by exercise (editable & deletable!)
                if !d.groups.isEmpty {
                    SectionTitle("Recorded sets")
                    ForEach(d.groups, id: \.exerciseId) { group in
                        Panel {
                            Text(group.exerciseName).font(.headline).foregroundStyle(Palette.mint)
                            SetList(
                                exerciseId: group.exerciseId,
                                sessionId: d.id,
                                kind: group.kind,
                                providedSets: group.sets
                            )
                        }
                    }
                }

                // 1-Tap AI Coach for this workout
                SessionAICoachCard(sessionId: d.id)

                // Actions
                Button("Repeat workout") {
                    store.repeatWorkout(d.id)
                }
                .buttonStyle(FilledButton())
                .disabled(store.live != nil)

                if let historyRow {
                    Button("Save to Apple Health") {
                        Task {
                            do {
                                let cal = store.calories(for: historyRow)
                                healthStatus = try await store.health.saveWorkout(historyRow, calories: cal, hrSamples: d.hrSamples, route: route)
                            } catch {
                                healthStatus = error.localizedDescription
                            }
                        }
                    }
                    .buttonStyle(OutlineButton())
                }

                if let healthStatus { Hint(healthStatus) }

                Button("Delete workout", role: .destructive) {
                    confirmDelete = true
                }
                .font(.headline)
                .foregroundStyle(Palette.coral)
                .frame(maxWidth: .infinity, minHeight: 48)
            } else {
                Hint("This workout was removed.")
            }
        }
        .sheet(item: $selectedBadge) { BadgeDetailSheet(badge: $0) }
        .confirmationDialog("Delete workout?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Delete workout", role: .destructive) {
                store.deleteWorkout(sessionId)
                store.screen = nil
            }
        } message: {
            Text("This removes the workout from REPULSE history.")
        }
    }
}

private func formatSec(_ total: Int) -> String {
    let s = max(0, total)
    let h = s / 3600
    let m = (s % 3600) / 60
    let sec = s % 60
    return h > 0 ? String(format: "%d:%02d:%02d", h, m, sec) : String(format: "%d:%02d", m, sec)
}
