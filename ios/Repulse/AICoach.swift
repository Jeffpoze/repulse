import Foundation
import RepulseCore
import Security
import SwiftUI
import UIKit
import UniformTypeIdentifiers

enum AICoachPreset: String, CaseIterable, Identifiable {
    case weeklyReview = "Review my week"
    case nextWorkout = "Plan next workout"
    case lastWorkout = "Analyze workout"
    case nutritionRecovery = "Nutrition & recovery"

    var id: String { rawValue }

    var instruction: String {
        switch self {
        case .weeklyReview:
            return "Review my training week below. Point out what went well, any muscle groups I neglected, signs of fatigue or progress, and give me 3 specific priorities for the next 7 days (including nutrition/protein alignment)."
        case .nextWorkout:
            return "Based on my recent workouts, 7-day muscle coverage, and Bowflex PR3000 / bodyweight / outdoor history below, design my exact next workout with exercises, target sets, reps, Power Rod weights (or pace targets), and rest times."
        case .lastWorkout:
            return "Analyze my highlighted workout below in detail — evaluate intensity, heart rate / pacing or splits, Power Rod / weight progression, and tell me what to adjust next time I do this session."
        case .nutritionRecovery:
            return "Based on my actual weekly training volume, calories burned, heart rate, and body weight below (plus any meals/macros I've logged with you), recommend daily calories, protein/carb/fat targets, hydration, and recovery guidance for this week."
        }
    }
}

struct MarkdownCoachDocument: Transferable {
    let text: String
    let filename: String

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .plainText) { doc in
            Data(doc.text.utf8)
        }
        .suggestedFileName { $0.filename }
    }
}

@MainActor
final class AICoachManager: ObservableObject {
    @Published var goal: String {
        didSet { UserDefaults.standard.set(goal, forKey: "repulse.ai.goal") }
    }
    @Published var syncEndpointURL: String {
        didSet { UserDefaults.standard.set(syncEndpointURL.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "repulse.ai.syncUrl") }
    }
    @Published var autoPushOnFinish: Bool {
        didSet { UserDefaults.standard.set(autoPushOnFinish, forKey: "repulse.ai.autoPush") }
    }
    @Published var status: String?
    @Published private(set) var isPushing = false
    @Published private(set) var lastUpdatedAt: Date?

    private let tokenAccount = "repulse.ai.syncToken"
    private let tokenService = "app.repulse.ios.aicoach"

    static let goalPresets = [
        "Build muscle & strength",
        "Fat loss & conditioning",
        "Endurance & running pace",
        "General fitness & recovery"
    ]

    init() {
        goal = UserDefaults.standard.string(forKey: "repulse.ai.goal") ?? Self.goalPresets[0]
        syncEndpointURL = UserDefaults.standard.string(forKey: "repulse.ai.syncUrl") ?? ""
        autoPushOnFinish = UserDefaults.standard.bool(forKey: "repulse.ai.autoPush")
    }

    var syncToken: String {
        get { readKeychainToken() ?? "" }
        set { writeKeychainToken(newValue) }
    }

    var hasSyncEndpoint: Bool {
        guard let url = URL(string: syncEndpointURL.trimmingCharacters(in: .whitespacesAndNewlines)),
              let scheme = url.scheme?.lowercased(),
              scheme == "https" || scheme == "http" else { return false }
        return url.host != nil
    }

    var liveContextFileURL: URL {
        URL.documentsDirectory.appending(path: "REPULSE-AI-Coach.md")
    }

    // MARK: - Build Rich Coaching Context

    func buildBrief(
        store: WorkoutStore,
        preset: AICoachPreset = .weeklyReview,
        focusSessionId: String? = nil
    ) -> String {
        let now = Date.now
        let unit = store.app.weightUnitSymbol()
        let div = unit == "kg" ? 1.0 : 0.45359237
        let insights = store.insights
        let journal = store.journal
        let effectiveKg = store.app.effectiveWeightKgOrZero()

        var lines: [String] = []
        lines.append("# REPULSE Fitness & Recovery Brief")
        lines.append("Generated: \(now.formatted(date: .abbreviated, time: .shortened))")
        lines.append("Primary goal: \(goal)")
        lines.append("")
        lines.append("## Coaching Request")
        lines.append(preset.instruction)
        lines.append("")

        // Athlete & Body / Health / NutriJournal snapshot
        lines.append("## Athlete & Health Snapshot")
        if effectiveKg > 0 {
            let source: String = store.app.hasManualWeight() ? "manual"
                : (store.app.healthWeightKg() > 0 ? "Apple Health"
                   : (store.app.journalWeightKg() > 0 ? "NutriJournal" : "saved"))
            lines.append(String(format: "- Body weight: %.1f %@ (%@)", effectiveKg / div, unit, source))
        }
        if let steps = store.health.stepsToday, steps > 0 {
            lines.append("- Today's steps (Apple Health): \(steps.formatted())")
        }
        if let kcal = store.health.activeCaloriesToday, kcal > 0 {
            lines.append("- Today's active energy (Apple Health): \(kcal) kcal")
        }
        if let rhr = store.health.restingHeartRate, rhr > 0 {
            lines.append("- Resting heart rate: \(rhr) bpm")
        }
        if let lhr = store.health.latestHeartRate, lhr > 0 {
            lines.append("- Latest heart rate: \(lhr) bpm")
        }
        if store.nutriJournal.connected {
            lines.append("- NutriJournal sync: Connected (workouts & body weight synced)")
        }
        lines.append("")

        // Weekly Totals & Muscle Coverage
        lines.append("## This Week (7-Day Summary)")
        let weekWorkouts = Int(insights?.weekWorkouts ?? 0)
        let weekMins = Int(insights?.weekActiveMinutes ?? 0)
        let weekSets = Int(insights?.weekSets ?? 0)
        let streak = Int(insights?.weekStreak ?? 0)
        lines.append("- Workouts this week: \(weekWorkouts) / 4 target")
        lines.append("- Active minutes: \(weekMins) / 150 min target")
        lines.append("- Strength sets logged: \(weekSets)")
        if let weekKcal = journal?.weeks.last.map({ Int($0.activeKcal) }), weekKcal > 0 {
            lines.append("- Weekly workout calories burned: \(weekKcal) kcal")
        }
        if streak > 0 {
            lines.append("- Active streak: \(streak) week\(streak == 1 ? "" : "s")")
        }

        if let muscles = insights?.muscleSets7d, !muscles.isEmpty {
            let trained = muscles.filter { $0.sets > 0 }.map { "\($0.name) (\($0.sets) sets)" }
            let untouched = muscles.filter { $0.sets == 0 }.map(\.name)
            if !trained.isEmpty {
                lines.append("- Muscles trained (last 7d): \(trained.joined(separator: ", "))")
            }
            if !untouched.isEmpty {
                lines.append("- Muscles NOT hit (last 7d): \(untouched.joined(separator: ", "))")
            }
        }
        lines.append("")

        // Highlighted / Focus Session (Full Detail)
        let targetFocusId = focusSessionId ?? store.history.first?.id
        if let fid = targetFocusId, let detail = store.app.sessionDetail(sessionId: fid) {
            lines.append("## Highlighted Workout (Full Breakdown)")
            appendSessionDetail(detail, store: store, into: &lines)
            lines.append("")
        }

        // Recent 14-day History
        let cutoff = now.addingTimeInterval(-14 * 86_400)
        let recent = store.history.filter { $0.date >= cutoff && $0.id != targetFocusId }.prefix(8)
        if !recent.isEmpty {
            lines.append("## Other Recent Workouts (Last 14 Days)")
            for item in recent {
                var parts: [String] = [
                    item.date.formatted(.dateTime.weekday(.abbreviated).month(.abbreviated).day()),
                    item.title,
                    item.durationText
                ]
                if item.activeCalories > 0 {
                    parts.append("\(item.activeCalories) kcal" + (item.caloriesMeasured ? " (watch)" : " (est)"))
                }
                if item.meters > 50 {
                    parts.append(String(format: "%.2f km", item.meters / 1000))
                } else if item.sets > 0 {
                    parts.append("\(item.sets) sets · \(item.reps) reps")
                }
                if item.avgHr > 0 {
                    parts.append("avg HR \(item.avgHr) bpm (max \(item.maxHr))")
                }
                lines.append("- " + parts.joined(separator: " | "))
            }
            lines.append("")
        }

        // Personal Bests
        if let bests = insights?.bests, !bests.isEmpty {
            lines.append("## Personal Bests")
            for b in bests.prefix(6) {
                let repsPart = b.reps > 0 ? " × \(b.reps) reps" : ""
                lines.append("- \(b.exerciseName): \(b.valueText) \(b.unit)\(repsPart) (\(b.metric))")
            }
            lines.append("")
        }

        return lines.joined(separator: "\n")
    }

    private func appendSessionDetail(_ d: SessionDetailInfo, store: WorkoutStore, into lines: inout [String]) {
        let dt = Date(timeIntervalSince1970: Double(d.startedAtEpochMs) / 1000)
        lines.append("- Session: **\(d.title)** on \(dt.formatted(date: .abbreviated, time: .shortened))")
        lines.append("- Active time: \(formatDuration(Int(d.activeSeconds))) (elapsed \(formatDuration(Int(d.elapsedSeconds))))")
        if d.activeKcal >= 0 {
            lines.append("- Active calories: \(d.activeKcal) kcal" + (d.caloriesMeasured ? " (measured by Apple Watch)" : " (estimated)"))
        }
        if d.avgHr > 0 {
            lines.append("- Heart rate: avg \(d.avgHr) bpm, max \(d.maxHr) bpm")
        }
        if !d.outdoorKind.isEmpty && d.meters > 0 {
            let route = store.outdoor.route(for: d.id)
            lines.append(String(format: "- Distance: %.2f km", d.meters / 1000))
            if let route, route.allPoints.count >= 2 {
                let summary = store.app.routeSummary(points: route.toRouteInputs(), maxMetersPerSecond: store.outdoor.maxSpeed(for: d.cardKind))
                lines.append("- Moving pace: \(summary.movingPaceText) /km | Climb: \(max(0, summary.elevationGainM)) m")
                if !summary.splits.isEmpty {
                    let splitStr = summary.splits.map { "\($0.label): \($0.paceText)" }.joined(separator: ", ")
                    lines.append("- Splits: \(splitStr)")
                }
                if route.steps > 0 {
                    lines.append("- Steps: \(route.steps.formatted())")
                }
            }
        }
        if !d.groups.isEmpty {
            lines.append("- Exercises:")
            for g in d.groups {
                let setsStr = g.sets.map { "S\($0.number): \($0.text)" }.joined(separator: "; ")
                lines.append("  - \(g.exerciseName): \(setsStr)")
            }
        }
        if !d.records.isEmpty {
            lines.append("- New PRs: \(d.records.joined(separator: ", "))")
        }
    }

    // MARK: - 1-Tap Launchers (ChatGPT, Gemini, Local File, Optional Sync Webhook)

    func copyBrief(store: WorkoutStore, preset: AICoachPreset, focusSessionId: String? = nil) {
        let text = buildBrief(store: store, preset: preset, focusSessionId: focusSessionId)
        UIPasteboard.general.string = text
        writeLiveContextFile(store: store, prebuiltMarkdown: text)
        status = "Copied your REPULSE brief to clipboard."
    }

    func openChatGPT(store: WorkoutStore, preset: AICoachPreset, focusSessionId: String? = nil) {
        let text = buildBrief(store: store, preset: preset, focusSessionId: focusSessionId)
        UIPasteboard.general.string = text
        writeLiveContextFile(store: store, prebuiltMarkdown: text)

        // ChatGPT Universal Link supports ?q= prefill (keep URL under ~3,800 chars so iOS opens smoothly).
        let urlPrompt = text.count <= 3200 ? text : String(text.prefix(3150)) + "\n\n(Full brief is also copied to clipboard)"
        var comps = URLComponents(string: "https://chatgpt.com/")!
        comps.queryItems = [URLQueryItem(name: "q", value: urlPrompt)]
        if let url = comps.url {
            UIApplication.shared.open(url)
            status = "Opening ChatGPT with your REPULSE brief (also copied to clipboard)."
        }
    }

    func openGemini(store: WorkoutStore, preset: AICoachPreset, focusSessionId: String? = nil) {
        let text = buildBrief(store: store, preset: preset, focusSessionId: focusSessionId)
        UIPasteboard.general.string = text
        writeLiveContextFile(store: store, prebuiltMarkdown: text)

        if let url = URL(string: "https://gemini.google.com/app") {
            UIApplication.shared.open(url)
            status = "Brief copied — paste right into Gemini!"
        }
    }

    func writeLiveContextFile(store: WorkoutStore, prebuiltMarkdown: String? = nil) {
        let md = prebuiltMarkdown ?? buildBrief(store: store, preset: .weeklyReview)
        try? md.write(to: liveContextFileURL, atomically: true, encoding: .utf8)
        lastUpdatedAt = .now
    }

    func autoSyncAfterWorkout(store: WorkoutStore, sessionId: String?) {
        let md = buildBrief(store: store, preset: .weeklyReview, focusSessionId: sessionId)
        writeLiveContextFile(store: store, prebuiltMarkdown: md)
        if autoPushOnFinish && hasSyncEndpoint {
            Task { await pushToWebhook(store: store, focusSessionId: sessionId) }
        }
    }

    /// Optional hands-free push to a user-owned Cloudflare Worker / MCP sync endpoint.
    func pushToWebhook(store: WorkoutStore, focusSessionId: String? = nil) async {
        guard !isPushing else { return }
        let trimmed = syncEndpointURL.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: trimmed), hasSyncEndpoint else {
            status = "Enter a valid https:// sync endpoint URL first."
            return
        }
        isPushing = true
        defer { isPushing = false }

        let md = buildBrief(store: store, preset: .weeklyReview, focusSessionId: focusSessionId)
        writeLiveContextFile(store: store, prebuiltMarkdown: md)

        let body: [String: Any] = [
            "source": "repulse-ios",
            "generatedAt": ISO8601DateFormatter().string(from: .now),
            "goal": goal,
            "weekWorkouts": Int(store.insights?.weekWorkouts ?? 0),
            "weekActiveMinutes": Int(store.insights?.weekActiveMinutes ?? 0),
            "weekStreak": Int(store.insights?.weekStreak ?? 0),
            "bodyWeightKg": store.app.effectiveWeightKgOrZero(),
            "markdown": md
        ]

        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.timeoutInterval = 15
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let token = syncToken.trimmingCharacters(in: .whitespacesAndNewlines)
        if !token.isEmpty {
            req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        req.httpBody = try? JSONSerialization.data(withJSONObject: body)

        do {
            let (_, resp) = try await URLSession.shared.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            if (200...299).contains(code) {
                lastUpdatedAt = .now
                status = "Synced live fitness brief to your AI endpoint."
            } else {
                status = "Sync failed (HTTP \(code)). Check your endpoint URL and token."
            }
        } catch {
            status = "Sync failed: \(error.localizedDescription)"
        }
    }

    // MARK: - Keychain Token Helpers

    private func readKeychainToken() -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: tokenService,
            kSecAttrAccount as String: tokenAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var out: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &out) == errSecSuccess,
              let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private func writeKeychainToken(_ value: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: tokenService,
            kSecAttrAccount as String: tokenAccount
        ]
        SecItemDelete(query as CFDictionary)
        guard !value.isEmpty, let data = value.data(using: .utf8) else { return }
        var item = query
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(item as CFDictionary, nil)
    }

    private func formatDuration(_ total: Int) -> String {
        let s = max(0, total)
        let h = s / 3600
        let m = (s % 3600) / 60
        let sec = s % 60
        return h > 0 ? String(format: "%d:%02d:%02d", h, m, sec) : String(format: "%d:%02d", m, sec)
    }
}

// MARK: - Dedicated AI Coach Screen

struct AICoachView: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var coach: AICoachManager

    @State private var preset: AICoachPreset = .weeklyReview
    @State private var showPreview = false
    @State private var showWebhook = false
    @State private var tokenDraft = ""

    var body: some View {
        let brief = coach.buildBrief(store: store, preset: preset)

        ScreenScaffold(title: "AI Coach") {
            Hint("Send your live REPULSE workouts, Bowflex rods, muscle coverage, heart rate, GPS splits and body weight straight to your own ChatGPT or Gemini account — no extra subscription or API key needed.")

            // 1. Coaching Goal
            Panel {
                Eyebrow("Your goal", accent: true)
                FlowLayout(spacing: 8) {
                    ForEach(AICoachManager.goalPresets, id: \.self) { item in
                        Chip(label: item, selected: coach.goal == item) {
                            coach.goal = item
                        }
                    }
                }
            }

            // 2. Ask Preset + 1-Tap Launchers
            Panel {
                Eyebrow("What do you want to ask?", accent: true)
                FlowLayout(spacing: 8) {
                    ForEach(AICoachPreset.allCases) { item in
                        Chip(label: item.rawValue, selected: preset == item) {
                            preset = item
                        }
                    }
                }

                VStack(spacing: 10) {
                    Button {
                        coach.openChatGPT(store: store, preset: preset)
                    } label: {
                        Label("Ask ChatGPT", systemImage: "sparkles")
                    }
                    .buttonStyle(FilledButton())

                    Button {
                        coach.openGemini(store: store, preset: preset)
                    } label: {
                        Label("Ask Gemini", systemImage: "wand.and.stars")
                    }
                    .buttonStyle(OutlineButton())

                    HStack(spacing: 10) {
                        Button {
                            coach.copyBrief(store: store, preset: preset)
                        } label: {
                            Label("Copy brief", systemImage: "doc.on.doc")
                        }
                        .buttonStyle(OutlineButton())

                        ShareLink(
                            item: MarkdownCoachDocument(text: brief, filename: "REPULSE-AI-Coach.md"),
                            preview: SharePreview("REPULSE-AI-Coach.md")
                        ) {
                            Label("Save .md", systemImage: "square.and.arrow.up")
                        }
                        .buttonStyle(OutlineButton())
                    }
                }
                .padding(.top, 4)

                if let status = coach.status {
                    Text(status)
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(Palette.mint)
                }

                Hint("Tip: Save REPULSE-AI-Coach.md to Google Drive (attach to a Gemini Gem) or a ChatGPT Project so your AI always has your latest log.")
            }

            // 3. Transparent Brief Preview
            Panel {
                Button {
                    withAnimation { showPreview.toggle() }
                } label: {
                    HStack {
                        Eyebrow("Preview data sent to AI", accent: false)
                        Spacer()
                        Image(systemName: showPreview ? "chevron.up" : "chevron.down")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(Palette.mint)
                    }
                }
                .buttonStyle(.plain)

                if showPreview {
                    Text(brief)
                        .font(.system(.caption, design: .monospaced))
                        .foregroundStyle(Palette.muted)
                        .textSelection(.enabled)
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Palette.surfaceLowest, in: RoundedRectangle(cornerRadius: 12))
                }
            }

            // 4. Optional Hands-Free Webhook / MCP Sync (Upgrade path to Option B)
            Panel {
                Button {
                    withAnimation { showWebhook.toggle() }
                } label: {
                    HStack {
                        Eyebrow("Hands-free AI Sync (Optional)", accent: coach.hasSyncEndpoint)
                        Spacer()
                        Image(systemName: showWebhook ? "chevron.up" : "chevron.down")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(Palette.mint)
                    }
                }
                .buttonStyle(.plain)

                if showWebhook {
                    Hint("Optional: paste your personal Cloudflare Worker or MCP sync URL to automatically push your updated brief after every finished workout.")

                    TextField("https://your-worker.workers.dev/repulse", text: $coach.syncEndpointURL)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .padding(12)
                        .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
                        .foregroundStyle(Palette.text)

                    SecureField("Bearer token (stored in Keychain)", text: $tokenDraft)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .padding(12)
                        .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
                        .foregroundStyle(Palette.text)
                        .onChange(of: tokenDraft) { _, val in
                            coach.syncToken = val
                        }

                    Toggle("Auto-sync after every workout", isOn: $coach.autoPushOnFinish)
                        .tint(Palette.mint)
                        .foregroundStyle(Palette.text)

                    Button(coach.isPushing ? "Syncing…" : "Push latest brief now") {
                        Task { await coach.pushToWebhook(store: store) }
                    }
                    .buttonStyle(OutlineButton())
                    .disabled(!coach.hasSyncEndpoint || coach.isPushing)
                }
            }
        }
        .onAppear {
            tokenDraft = coach.syncToken
            coach.writeLiveContextFile(store: store)
        }
    }
}

/// Compact 1-tap AI coaching panel shown right inside SessionDetailScreen for any finished workout.
struct SessionAICoachCard: View {
    @EnvironmentObject var store: WorkoutStore
    let sessionId: String

    var body: some View {
        Panel {
            Eyebrow("AI Coach", accent: true)
            Hint("Send this workout + your weekly context straight to your ChatGPT or Gemini account for coaching.")
            HStack(spacing: 10) {
                Button {
                    store.aiCoach.openChatGPT(store: store, preset: .lastWorkout, focusSessionId: sessionId)
                } label: {
                    Label("Ask ChatGPT", systemImage: "sparkles")
                }
                .buttonStyle(FilledButton())

                Button {
                    store.aiCoach.openGemini(store: store, preset: .lastWorkout, focusSessionId: sessionId)
                } label: {
                    Label("Ask Gemini", systemImage: "wand.and.stars")
                }
                .buttonStyle(OutlineButton())
            }
            if let status = store.aiCoach.status {
                Text(status)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Palette.mint)
            }
        }
    }
}
