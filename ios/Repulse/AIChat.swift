import Foundation
import RepulseCore
import Security
import SwiftUI

/// The AI coach behind the floating button: same conversation logic as Android (shared core/ai),
/// with your API key in the iPhone's Keychain and requests sent straight to Gemini or OpenAI.
@MainActor
final class AIChatManager: ObservableObject {
    @Published private(set) var messages: [AiMessage] = []
    @Published private(set) var busy = false
    @Published private(set) var hasKey = false
    @Published private(set) var provider: AiProvider
    @Published private(set) var model: String
    @Published private(set) var models: [String]
    /// Shared with the AI Coach screen's goal.
    @Published var goal: String {
        didSet { UserDefaults.standard.set(goal, forKey: "repulse.ai.goal") }
    }
    /// What's on screen behind the chat, so "this workout" makes sense.
    var screen: String?

    static let goals = ["Build muscle & strength", "Fat loss & conditioning", "Endurance & running pace", "General fitness & recovery"]

    private var chat: AiChat?
    private var task: Task<Void, Never>?
    private let keyService = "app.repulse.ios.aichat"
    private let keyAccount = "apiKey"

    init() {
        let d = UserDefaults.standard
        provider = d.string(forKey: "repulse.aichat.provider") == "OPENAI" ? .openai : .gemini
        model = d.string(forKey: "repulse.aichat.model") ?? ""
        models = d.stringArray(forKey: "repulse.aichat.models") ?? []
        goal = d.string(forKey: "repulse.ai.goal") ?? Self.goals[0]
        hasKey = readKey() != nil
    }

    // MARK: Conversation

    func newChat() {
        task?.cancel()
        chat = nil
        messages = []
        busy = false
    }

    func ask(_ question: String, store: WorkoutStore) {
        let q = question.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty, !busy, let key = readKey() else { return }
        let c = chat ?? AiChat(provider: provider, model: model, apiKey: key)
        chat = c
        busy = true
        let snapshot = snapshot(store: store)
        var request = c.ask(question: q, snapshot: snapshot)
        messages = c.messages
        let providerName = provider.title
        task = Task { [weak self] in
            defer { self?.busy = false }
            while !Task.isCancelled {
                let reply = await Self.send(request)
                guard let self, !Task.isCancelled else { return }
                let step: AiStep
                if let (status, body) = reply {
                    step = c.receive(status: Int32(status), body: body, snapshot: snapshot)
                } else {
                    step = c.failed(message: "Couldn't reach \(providerName). Check your connection and try again.")
                }
                self.messages = c.messages
                guard let next = step as? AiStep.Send else { return }
                request = next.request
            }
        }
    }

    /// Your data as the AI sees it, read fresh for each question.
    func snapshot(store: WorkoutStore) -> AiSnapshot {
        var health: [String] = []
        if let steps = store.health.stepsToday, steps > 0 { health.append("Steps today (Apple Health): \(steps)") }
        if let kcal = store.health.activeCaloriesToday, kcal > 0 { health.append("Active energy today (Apple Health): \(kcal) kcal") }
        if let rhr = store.health.restingHeartRate, rhr > 0 { health.append("Resting heart rate: \(rhr) bpm") }
        return store.app.aiSnapshot(goal: goal, health: health, screen: screen)
    }

    /// The summary to paste into the ChatGPT or Gemini app.
    func handoffText(store: WorkoutStore) -> String {
        "I use the REPULSE workout app. Here is my latest training. Coach me: what went well, what to improve, and my next workout.\n\n"
            + AiContext.shared.summary(s: snapshot(store: store))
    }

    // MARK: Settings

    /// Checks the key with the provider and keeps it only if it works. Returns an error to show.
    func connect(_ provider: AiProvider, key: String) async -> String? {
        let trimmed = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 20 else { return "That doesn't look like a full API key." }
        guard let (status, body) = await Self.send(AiModels.shared.listRequest(provider: provider, apiKey: trimmed)) else {
            return "Couldn't reach \(provider.title). Check your connection."
        }
        guard let list = AiModels.shared.parse(provider: provider, status: Int32(status), body: body) else {
            return [400, 401, 403].contains(status) ? "\(provider.title) didn't accept that key." : "\(provider.title) answered with error \(status)."
        }
        guard let pick = AiModels.shared.pick(provider: provider, models: list) else {
            return "Your key works, but no chat models are available to it."
        }
        writeKey(trimmed)
        self.provider = provider
        model = pick
        models = list
        hasKey = true
        let d = UserDefaults.standard
        d.set(provider == .openai ? "OPENAI" : "GEMINI", forKey: "repulse.aichat.provider")
        d.set(pick, forKey: "repulse.aichat.model")
        d.set(list, forKey: "repulse.aichat.models")
        newChat()
        return nil
    }

    func setModel(_ m: String) {
        model = m
        UserDefaults.standard.set(m, forKey: "repulse.aichat.model")
        newChat()
    }

    func removeKey() {
        writeKey(nil)
        hasKey = false
        models = []
        UserDefaults.standard.removeObject(forKey: "repulse.aichat.models")
        newChat()
    }

    // MARK: Network and Keychain

    private static func send(_ r: AiHttpRequest) async -> (Int, String)? {
        guard let url = URL(string: r.url) else { return nil }
        var req = URLRequest(url: url, timeoutInterval: 90)
        req.httpMethod = r.method
        for (k, v) in r.headers { req.setValue(v, forHTTPHeaderField: k) }
        if let body = r.body { req.httpBody = Data(body.utf8) }
        guard let (data, resp) = try? await URLSession.shared.data(for: req), let http = resp as? HTTPURLResponse else { return nil }
        return (http.statusCode, String(decoding: data, as: UTF8.self))
    }

    private var keyQuery: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: keyService, kSecAttrAccount as String: keyAccount]
    }

    private func readKey() -> String? {
        var q = keyQuery
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private func writeKey(_ value: String?) {
        SecItemDelete(keyQuery as CFDictionary)
        guard let value, let data = value.data(using: .utf8) else { return }
        var item = keyQuery
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(item as CFDictionary, nil)
    }
}

// MARK: - Floating button

/// The floating AI button over every screen. Drag it; it snaps to the nearer side. Tap to chat.
struct AIChatBubble: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var chat: AIChatManager
    let screenName: String
    @AppStorage("repulse.aichat.bubbleX") private var fx = 1.0
    @AppStorage("repulse.aichat.bubbleY") private var fy = 0.74
    @State private var drag: CGSize = .zero
    @State private var open = false

    private let size: CGFloat = 56

    var body: some View {
        GeometryReader { geo in
            let maxX = geo.size.width - size - 32
            let maxY = geo.size.height - size - 60
            ZStack {
                Circle().fill(LinearGradient(colors: [Color(red: 0.48, green: 0.38, blue: 1), Color(red: 0.18, green: 0.72, blue: 1)], startPoint: .topLeading, endPoint: .bottomTrailing))
                if chat.busy { ProgressView().tint(.white).scaleEffect(1.4) }
                Image(systemName: "sparkles").font(.system(size: 24, weight: .semibold)).foregroundStyle(.white)
            }
            .frame(width: size, height: size)
            .shadow(color: .black.opacity(0.4), radius: 10, y: 4)
            .position(x: 16 + size / 2 + fx * maxX + drag.width, y: 30 + size / 2 + fy * maxY + drag.height)
            .gesture(
                DragGesture(minimumDistance: 6)
                    .onChanged { drag = $0.translation }
                    .onEnded { v in
                        let x = min(max(fx + v.translation.width / maxX, 0), 1)
                        fy = min(max(fy + v.translation.height / maxY, 0), 1)
                        drag = .zero
                        withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) { fx = x < 0.5 ? 0 : 1 }
                    }
            )
            .onTapGesture {
                chat.screen = screenName
                open = true
            }
            .accessibilityLabel("Ask the AI coach")
            .accessibilityAddTraits(.isButton)
        }
        .sheet(isPresented: $open) {
            AIChatSheet(chat: chat, screenName: screenName)
                .environmentObject(store)
                .presentationDetents([.large])
                .presentationBackground(Palette.surfaceLow)
        }
    }
}

// MARK: - Chat sheet

struct AIChatSheet: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var chat: AIChatManager
    let screenName: String
    @State private var input = ""
    @State private var showSettings = false
    @FocusState private var focused: Bool

    var body: some View {
        if !chat.hasKey || showSettings {
            AIChatSettings(chat: chat, onDone: { showSettings = false })
        } else {
            conversation
        }
    }

    private var suggestions: [String] {
        switch screenName {
        case let s where s.hasPrefix("Details of one"): return ["How did this workout go?", "What should I change next time?", "Compare it with my last similar workout"]
        case "Live workout in progress": return ["What load should I use for my next set?", "How long should I rest?", "What should I do after this?"]
        case "Progress tab", "Workout history": return ["Am I getting stronger?", "Which muscles am I neglecting?", "Review my last month"]
        case "Workout tab (choosing a workout)", "Bowflex PR3000 workouts": return ["Plan my workout for today", "What should I train today?", "How do I pick body-area exercises?"]
        default: return ["Review my week", "Plan my next workout", "What should I eat to recover?", "How do I set my Power Rods?"]
        }
    }

    private var conversation: some View {
        VStack(spacing: 0) {
            HStack {
                Image(systemName: "sparkles").foregroundStyle(Palette.mint)
                VStack(alignment: .leading, spacing: 2) {
                    Text("AI coach").font(.title2.bold()).foregroundStyle(Palette.text)
                    Text("\(chat.provider.title) · \(chat.model)").font(.caption).foregroundStyle(Palette.muted)
                }
                Spacer()
                Menu {
                    Button("New chat") { chat.newChat() }
                    ShareLink(item: chat.handoffText(store: store)) { Label("Send my summary to ChatGPT or Gemini app", systemImage: "square.and.arrow.up") }
                    Button("AI settings") { showSettings = true }
                } label: { Text("More").foregroundStyle(Palette.mint) }
            }
            .padding(16)

            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 10) {
                        if chat.messages.isEmpty {
                            Text("Ask about your training, recovery or how REPULSE works. Your latest workouts are included automatically.")
                                .foregroundStyle(Palette.muted).padding(.vertical, 12)
                        }
                        ForEach(Array(chat.messages.enumerated()), id: \.offset) { i, m in
                            AIMessageBubble(message: m).id(i)
                        }
                        if chat.busy {
                            HStack(spacing: 8) { ProgressView(); Text("Thinking…").foregroundStyle(Palette.muted) }.id("busy")
                        }
                    }
                    .padding(.horizontal, 16)
                }
                .onChange(of: chat.messages.count) { _, n in withAnimation { proxy.scrollTo(chat.busy ? AnyHashable("busy") : AnyHashable(n - 1), anchor: .bottom) } }
                .onChange(of: chat.busy) { _, b in if b { withAnimation { proxy.scrollTo("busy", anchor: .bottom) } } }
            }

            if chat.messages.isEmpty && !chat.busy {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(suggestions, id: \.self) { q in
                            Button(q) { chat.ask(q, store: store) }
                                .font(.subheadline).padding(.horizontal, 12).padding(.vertical, 8)
                                .background(Capsule().stroke(Palette.line)).foregroundStyle(Palette.text)
                        }
                    }
                    .padding(.horizontal, 16)
                }
            }

            HStack(spacing: 8) {
                TextField("Ask anything…", text: $input, axis: .vertical)
                    .lineLimit(1...5)
                    .focused($focused)
                    .padding(12)
                    .background(RoundedRectangle(cornerRadius: 14).stroke(Palette.line))
                    .foregroundStyle(Palette.text)
                Button("Send") { chat.ask(input, store: store); input = "" }
                    .buttonStyle(.borderedProminent).tint(Palette.mint).foregroundStyle(Palette.onPrimary)
                    .disabled(chat.busy || input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .padding(16)
        }
    }
}

struct AIMessageBubble: View {
    let message: AiMessage

    var body: some View {
        let text = (try? AttributedString(markdown: message.text, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace))) ?? AttributedString(message.text)
        HStack {
            if message.fromUser { Spacer(minLength: 40) }
            Text(text)
                .textSelection(.enabled)
                .padding(.horizontal, 14).padding(.vertical, 10)
                .foregroundStyle(message.isError ? Palette.coral : message.fromUser ? Palette.onPrimaryContainer : Palette.text)
                .background(RoundedRectangle(cornerRadius: 18).fill(message.isError ? Palette.coral.opacity(0.15) : message.fromUser ? Palette.mintDeep : Palette.cardHigh))
            if !message.fromUser { Spacer(minLength: 40) }
        }
    }
}

struct AIChatSettings: View {
    @ObservedObject var chat: AIChatManager
    let onDone: () -> Void
    @State private var provider: AiProvider = .gemini
    @State private var key = ""
    @State private var error: String?
    @State private var checking = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("AI coach settings").font(.title2.bold()).foregroundStyle(Palette.text)
                Text("Chat with Gemini or ChatGPT about your training. REPULSE sends your goal, body weight and workouts with each question, straight from this iPhone to the AI you choose using your own API key.")
                    .foregroundStyle(Palette.muted)
                Picker("Provider", selection: $provider) {
                    Text(AiProvider.gemini.title).tag(AiProvider.gemini)
                    Text(AiProvider.openai.title).tag(AiProvider.openai)
                }
                .pickerStyle(.segmented)

                if chat.hasKey && provider == chat.provider {
                    Text("Connected to \(chat.provider.title)").bold().foregroundStyle(Palette.text)
                    Picker("Model", selection: Binding(get: { chat.model }, set: { chat.setModel($0) })) {
                        ForEach(chat.models, id: \.self) { Text($0).tag($0) }
                    }
                    .tint(Palette.mint)
                    Button("Remove key", role: .destructive) { chat.removeKey() }
                } else {
                    Text(provider.keyHint).font(.subheadline.bold()).foregroundStyle(Palette.text)
                    if provider == .gemini {
                        Text("On Gemini's free tier, Google may use your chats to improve its products.").font(.footnote).foregroundStyle(Palette.muted)
                    }
                    if let url = URL(string: provider.keyUrl) { Link("Get a key", destination: url).foregroundStyle(Palette.mint) }
                    SecureField("API key", text: $key)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .padding(12).background(RoundedRectangle(cornerRadius: 12).stroke(Palette.line)).foregroundStyle(Palette.text)
                    if let error { Text(error).foregroundStyle(Palette.coral) }
                    Button(checking ? "Checking…" : "Connect") {
                        checking = true
                        Task {
                            error = await chat.connect(provider, key: key)
                            checking = false
                            if error == nil { key = ""; onDone() }
                        }
                    }
                    .buttonStyle(.borderedProminent).tint(Palette.mint).foregroundStyle(Palette.onPrimary)
                    .disabled(checking || key.isEmpty)
                }

                Text("Your goal").font(.headline).foregroundStyle(Palette.text).padding(.top, 8)
                ForEach(AIChatManager.goals, id: \.self) { g in
                    Button { chat.goal = g } label: {
                        HStack { Text(g); Spacer(); if chat.goal == g { Image(systemName: "checkmark") } }
                            .padding(12).background(RoundedRectangle(cornerRadius: 12).fill(chat.goal == g ? Palette.mintDeep : Palette.card))
                    }
                    .foregroundStyle(Palette.text)
                }
                TextField("Or describe it", text: $chat.goal)
                    .padding(12).background(RoundedRectangle(cornerRadius: 12).stroke(Palette.line)).foregroundStyle(Palette.text)
                if chat.hasKey {
                    Button("Back to chat", action: onDone).buttonStyle(.borderedProminent).tint(Palette.mint).foregroundStyle(Palette.onPrimary).frame(maxWidth: .infinity)
                }
            }
            .padding(16)
        }
        .onAppear { provider = chat.provider }
    }
}
