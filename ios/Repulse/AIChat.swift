import AuthenticationServices
import CryptoKit
import Foundation
import Network
import RepulseCore
import Security
import SwiftUI

/// The AI coach behind the floating button: same conversation logic as Android (shared core/ai),
/// with your API keys in the iPhone's Keychain and requests sent straight to Gemini or OpenAI.
/// Gemini and ChatGPT can both stay connected; the chat uses one at a time.
@MainActor
final class AIChatManager: ObservableObject {
    @Published private(set) var messages: [AiMessage] = []
    @Published private(set) var busy = false
    /// Providers with a saved key.
    @Published private(set) var connected: Set<String> = []
    /// The provider the chat uses now.
    @Published private(set) var provider: AiProvider
    @Published private(set) var model: String
    /// Shared with the AI Coach screen's goal.
    @Published var goal: String {
        didSet { UserDefaults.standard.set(goal, forKey: "repulse.ai.goal") }
    }
    /// What's on screen behind the chat, so "this workout" makes sense.
    var screen: String?

    static let goals = ["Build muscle & strength", "Fat loss & conditioning", "Endurance & running pace", "General fitness & recovery"]
    static let providers: [AiProvider] = [.gemini, .chatgptPlan]
    /// True while the ChatGPT sign-in sheet is open.
    @Published private(set) var signingIn = false
    private var refreshing: Task<(String?, String?), Never>?

    var hasKey: Bool { isConnected(provider) }

    private var chat: AiChat?
    private var task: Task<Void, Never>?
    private let keyService = "app.repulse.ios.aichat"

    init() {
        let d = UserDefaults.standard
        let p = Self.provider(named: d.string(forKey: "repulse.aichat.provider"))
        provider = p
        goal = d.string(forKey: "repulse.ai.goal") ?? Self.goals[0]
        model = ""
        // The OpenAI API-key option was replaced by Sign in with ChatGPT: forget any saved key.
        writeKey(nil, account: "apiKey.OPENAI")
        // Version 0.5.0 kept one key; it belongs to the provider chosen then.
        if let old = readKey(account: "apiKey") {
            // A key saved for the old OpenAI option is dropped, never filed under Gemini.
            let wasOpenAi = d.string(forKey: "repulse.aichat.provider") == "OPENAI"
            if !wasOpenAi && readKey(account: Self.account(p)) == nil { writeKey(old, account: Self.account(p)) }
            writeKey(nil, account: "apiKey")
            if !wasOpenAi, let m = d.string(forKey: "repulse.aichat.model") { d.set(m, forKey: "repulse.aichat.model.\(Self.name(p))") }
            if !wasOpenAi, let list = d.stringArray(forKey: "repulse.aichat.models") { d.set(list, forKey: "repulse.aichat.models.\(Self.name(p))") }
        }
        refresh()
    }

    static func name(_ p: AiProvider) -> String { p.name }
    static func provider(named n: String?) -> AiProvider { providers.first { $0.name == n } ?? .gemini }
    private static func account(_ p: AiProvider) -> String { "apiKey.\(name(p))" }

    func isConnected(_ p: AiProvider) -> Bool { connected.contains(Self.name(p)) }
    func models(_ p: AiProvider) -> [String] { UserDefaults.standard.stringArray(forKey: "repulse.aichat.models.\(Self.name(p))") ?? [] }
    func model(_ p: AiProvider) -> String { UserDefaults.standard.string(forKey: "repulse.aichat.model.\(Self.name(p))") ?? "" }

    private func refresh() {
        connected = Set(Self.providers.filter { readKey(account: Self.account($0)) != nil }.map(Self.name))
        model = model(provider)
    }

    // MARK: Conversation

    func newChat() {
        task?.cancel()
        chat = nil
        messages = []
        busy = false
    }

    /// Switches the chat to [p] (already connected); starts a new conversation.
    func use(_ p: AiProvider) {
        guard p != provider else { return }
        provider = p
        UserDefaults.standard.set(Self.name(p), forKey: "repulse.aichat.provider")
        refresh()
        newChat()
    }

    func ask(_ question: String, store: WorkoutStore) {
        let q = question.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty, !busy, readKey(account: Self.account(provider)) != nil else { return }
        let p = provider
        busy = true
        let snapshot = snapshot(store: store)
        let providerName = p.title
        task = Task { [weak self] in
            defer { self?.busy = false }
            guard let self else { return }
            let (key, problem) = await self.credential(p)
            guard let key else {
                let c = self.chat ?? AiChat(provider: p, model: self.model, apiKey: "")
                self.chat = c
                c.cannotAsk(question: q, message: problem ?? "Couldn't connect.")
                self.messages = c.messages
                return
            }
            let c = self.chat ?? AiChat(provider: p, model: self.model, apiKey: key)
            self.chat = c
            c.updateKey(key: key)
            var request = c.ask(question: q, snapshot: snapshot)
            withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) { self.messages = c.messages }
            while !Task.isCancelled {
                let reply = await Self.send(request)
                guard !Task.isCancelled else { return }
                let step: AiStep
                if let (status, body) = reply {
                    step = c.receive(status: Int32(status), body: body, snapshot: snapshot)
                } else {
                    step = c.failed(message: "Couldn't reach \(providerName). Check your connection and try again.")
                }
                withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) { self.messages = c.messages }
                if let failed = step as? AiStep.Failed, failed.signInAgain { self.forget(p) }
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
    func connect(_ p: AiProvider, key: String) async -> String? {
        let trimmed = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 20 else { return "That doesn't look like a full API key." }
        guard let (status, body) = await Self.send(AiModels.shared.listRequest(provider: p, apiKey: trimmed)) else {
            return "Couldn't reach \(p.title). Check your connection."
        }
        guard let list = AiModels.shared.parse(provider: p, status: Int32(status), body: body) else {
            return [400, 401, 403].contains(status) ? "\(p.title) didn't accept that key." : "\(p.title) answered with error \(status)."
        }
        guard let pick = AiModels.shared.pick(provider: p, models: list) else {
            return "Your key works, but no chat models are available to it."
        }
        writeKey(trimmed, account: Self.account(p))
        let d = UserDefaults.standard
        d.set(pick, forKey: "repulse.aichat.model.\(Self.name(p))")
        d.set(list, forKey: "repulse.aichat.models.\(Self.name(p))")
        provider = p
        d.set(Self.name(p), forKey: "repulse.aichat.provider")
        refresh()
        newChat()
        return nil
    }

    func setModel(_ m: String, for p: AiProvider) {
        UserDefaults.standard.set(m, forKey: "repulse.aichat.model.\(Self.name(p))")
        if p == provider { refresh(); newChat() }
    }

    /// Forgets [p]'s key (or signs out of ChatGPT); the chat moves to another connected provider.
    func removeKey(_ p: AiProvider) {
        if p.signIn, let c = ChatGptConnection.companion.fromJson(text: readKey(account: Self.account(p))) {
            // Ends the session at OpenAI too; best effort (you can also disconnect in ChatGPT settings).
            Task { _ = await Self.send(ChatGptAuth.shared.revoke(c: c)) }
        }
        forget(p)
    }

    private func forget(_ p: AiProvider) {
        writeKey(nil, account: Self.account(p))
        UserDefaults.standard.removeObject(forKey: "repulse.aichat.models.\(Self.name(p))")
        refresh()
        if p == provider, let other = Self.providers.first(where: { $0 != p && isConnected($0) }) { use(other) } else { newChat() }
    }

    // MARK: Sign in with ChatGPT (uses your Plus/Pro plan)

    var chatGptEmail: String? { ChatGptConnection.companion.fromJson(text: readKey(account: Self.account(.chatgptPlan)))?.email }

    /// Signs in with ChatGPT in a browser sheet; a one-off listener on 127.0.0.1 receives the result.
    /// Returns an error to show, or nil when connected.
    func signInWithChatGpt() async -> String? {
        guard !signingIn else { return nil }
        signingIn = true
        defer { signingIn = false }
        let d = UserDefaults.standard
        let hostId = d.string(forKey: "repulse.chatgpt.hostId") ?? {
            let h = ChatGptAuth.shared.doNewHostId()
            d.set(h, forKey: "repulse.chatgpt.hostId")
            return h
        }()
        let savedClient = d.string(forKey: "repulse.chatgpt.clientId")
        let state = Self.randomToken(), nonce = Self.randomToken(), verifier = Self.randomToken()
        let challenge = Self.base64Url(Data(SHA256.hash(data: Data(verifier.utf8))))

        let loop = LoopbackCallback(state: state, savedClientId: savedClient)
        guard let port = await loop.start() else { return "Couldn't start sign-in on this iPhone. Try again." }
        let url = ChatGptAuth.shared.authorizeUrl(clientId: savedClient, port: Int32(port), state: state, nonce: nonce,
                                                  codeChallenge: challenge, hostId: hostId, loginHint: chatGptEmail)
        let result = await loop.run(authorizeURL: URL(string: url)!)
        guard let code = result as? ChatGptAuth.CallbackCode else {
            return (result as? ChatGptAuth.CallbackFailed)?.message ?? "Sign-in was cancelled or didn't finish. Try again."
        }
        d.set(code.clientId, forKey: "repulse.chatgpt.clientId")
        guard let (status, body) = await Self.send(ChatGptAuth.shared.codeExchange(clientId: code.clientId, code: code.code, verifier: verifier, port: Int32(port))) else {
            return "Couldn't reach ChatGPT. Check your connection."
        }
        let tokens = ChatGptAuth.shared.parseTokens(status: Int32(status), body: body, nowMs: Self.nowMs, clientId: code.clientId, hostId: hostId, nonce: nonce, previous: nil)
        guard let ok = tokens as? ChatGptAuth.TokenResultOk else { return (tokens as? ChatGptAuth.TokenResultFailed)?.message ?? "Sign-in failed." }
        let connection = ok.connection
        guard connection.canUsePlan else { return "You signed in, but didn't allow REPULSE to use your ChatGPT plan. Sign in again and allow it." }
        guard let (mStatus, mBody) = await Self.send(AiModels.shared.listRequest(provider: .chatgptPlan, apiKey: connection.accessToken)) else {
            return "Couldn't reach ChatGPT. Check your connection."
        }
        guard let list = AiModels.shared.parse(provider: .chatgptPlan, status: Int32(mStatus), body: mBody) else {
            return mStatus == 403 ? "This ChatGPT account can't share its plan with apps (it needs Plus or Pro)." : "ChatGPT answered with error \(mStatus)."
        }
        guard let pick = AiModels.shared.pick(provider: .chatgptPlan, models: list) else { return "Your ChatGPT plan has no models available to apps." }
        writeKey(connection.toJson(), account: Self.account(.chatgptPlan))
        d.set(pick, forKey: "repulse.aichat.model.CHATGPT_PLAN")
        d.set(list, forKey: "repulse.aichat.models.CHATGPT_PLAN")
        provider = .chatgptPlan
        d.set("CHATGPT_PLAN", forKey: "repulse.aichat.provider")
        refresh()
        newChat()
        return nil
    }

    /// The credential to send: the API key, or a fresh ChatGPT access token (refreshed near expiry).
    private func credential(_ p: AiProvider) async -> (String?, String?) {
        guard let saved = readKey(account: Self.account(p)) else { return (nil, "Connect \(p.title) in AI settings first.") }
        guard p.signIn else { return (saved, nil) }
        if let running = refreshing { return await running.value }
        let task = Task { () -> (String?, String?) in
            guard let c = ChatGptConnection.companion.fromJson(text: saved) else { return (nil, "Sign in with ChatGPT again in AI settings.") }
            if !c.needsRefresh(nowMs: Self.nowMs) { return (c.accessToken, nil) }
            guard let (status, body) = await Self.send(ChatGptAuth.shared.refresh(c: c)) else { return (nil, "Couldn't reach ChatGPT. Check your connection.") }
            let r = ChatGptAuth.shared.parseTokens(status: Int32(status), body: body, nowMs: Self.nowMs, clientId: c.clientId, hostId: c.hostId, nonce: nil, previous: c)
            if let ok = r as? ChatGptAuth.TokenResultOk {
                writeKey(ok.connection.toJson(), account: Self.account(p))
                return (ok.connection.accessToken, nil)
            }
            let failed = r as? ChatGptAuth.TokenResultFailed
            if failed?.signInAgain == true { forget(p) }
            return (nil, failed?.message ?? "ChatGPT sign-in failed.")
        }
        refreshing = task
        defer { refreshing = nil }
        return await task.value
    }

    private static var nowMs: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private static func randomToken() -> String {
        var bytes = [UInt8](repeating: 0, count: 32)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        return base64Url(Data(bytes))
    }

    private static func base64Url(_ d: Data) -> String {
        d.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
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

    private func query(_ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: keyService, kSecAttrAccount as String: account]
    }

    private func readKey(account: String) -> String? {
        var q = query(account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private func writeKey(_ value: String?, account: String) {
        SecItemDelete(query(account) as CFDictionary)
        guard let value, let data = value.data(using: .utf8) else { return }
        var item = query(account)
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(item as CFDictionary, nil)
    }
}

/// The one-off sign-in: shows OpenAI's page in a browser sheet (so REPULSE stays awake) and listens
/// on 127.0.0.1 for the redirect, which carries the result. Closes the sheet when it arrives.
@MainActor
private final class LoopbackCallback: NSObject, ASWebAuthenticationPresentationContextProviding {
    private let state: String
    private let savedClientId: String?
    private var listener: NWListener?
    private var session: ASWebAuthenticationSession?
    private var continuation: CheckedContinuation<ChatGptAuth.Callback?, Never>?
    private var finished = false

    init(state: String, savedClientId: String?) {
        self.state = state
        self.savedClientId = savedClientId
    }

    /// Starts listening on a free loopback port; returns it, or nil.
    func start() async -> UInt16? {
        let params = NWParameters.tcp
        params.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any)
        guard let l = try? NWListener(using: params) else { return nil }
        listener = l
        l.newConnectionHandler = { [weak self] conn in Task { @MainActor in self?.handle(conn) } }
        return await withCheckedContinuation { (cont: CheckedContinuation<UInt16?, Never>) in
            var resumed = false
            l.stateUpdateHandler = { st in
                switch st {
                case .ready: if !resumed { resumed = true; cont.resume(returning: l.port?.rawValue) }
                case .failed, .cancelled: if !resumed { resumed = true; cont.resume(returning: nil) }
                default: break
                }
            }
            l.start(queue: .main)
        }
    }

    func run(authorizeURL: URL) async -> ChatGptAuth.Callback? {
        await withCheckedContinuation { cont in
            continuation = cont
            let s = ASWebAuthenticationSession(url: authorizeURL, callbackURLScheme: "repulse-chatgpt") { [weak self] _, _ in
                // Closed by the person (or by us after the callback arrived).
                Task { @MainActor in self?.finish(nil) }
            }
            s.presentationContextProvider = self
            s.prefersEphemeralWebBrowserSession = false
            session = s
            if !s.start() { finish(nil) }
        }
    }

    nonisolated func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        MainActor.assumeIsolated {
            UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first ?? ASPresentationAnchor()
        }
    }

    private func handle(_ conn: NWConnection) {
        conn.start(queue: .main)
        conn.receive(minimumIncompleteLength: 1, maximumLength: 16_384) { [weak self] data, _, _, _ in
            Task { @MainActor in
                guard let self else { conn.cancel(); return }
                let request = data.flatMap { String(data: $0, encoding: .utf8) } ?? ""
                let parts = (request.components(separatedBy: "\r\n").first ?? "").split(separator: " ")
                let result: ChatGptAuth.Callback = parts.count >= 2 && parts[0] == "GET"
                    ? ChatGptAuth.shared.parseCallback(target: String(parts[1]), state: self.state, savedClientId: self.savedClientId)
                    : ChatGptAuth.CallbackIgnore.shared
                let response: String
                if result is ChatGptAuth.CallbackIgnore {
                    response = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                } else {
                    let page = ChatGptAuth.shared.callbackPage(ok: result is ChatGptAuth.CallbackCode, returnLink: nil)
                    response = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: \(page.utf8.count)\r\nConnection: close\r\n\r\n" + page
                }
                conn.send(content: Data(response.utf8), completion: .contentProcessed { _ in conn.cancel() })
                if !(result is ChatGptAuth.CallbackIgnore) {
                    self.finish(result)
                    // Give the page a moment to show, then close the sheet.
                    try? await Task.sleep(for: .milliseconds(600))
                    self.session?.cancel()
                }
            }
        }
    }

    private func finish(_ result: ChatGptAuth.Callback?) {
        guard !finished else { return }
        finished = true
        listener?.cancel()
        continuation?.resume(returning: result)
        continuation = nil
    }
}

private let aiGradient = LinearGradient(colors: [Color(red: 0.48, green: 0.38, blue: 1), Color(red: 0.18, green: 0.72, blue: 1)], startPoint: .topLeading, endPoint: .bottomTrailing)

// MARK: - Floating button and window

/// The AI coach, floating over every screen: a button you can drag anywhere, and a chat window that
/// grows out of it when tapped. Drag the window by its top bar to move it; tap the button or ✕ to
/// shrink it back into the button. The app behind stays usable.
struct AIChatBubble: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var chat: AIChatManager
    let screenName: String
    @AppStorage("repulse.aichat.bubbleX") private var bx = 1.0
    @AppStorage("repulse.aichat.bubbleY") private var by = 0.74
    @AppStorage("repulse.aichat.windowX") private var wx = -1.0
    @AppStorage("repulse.aichat.windowY") private var wy = -1.0
    @State private var bubbleDrag: CGSize = .zero
    @State private var windowDrag: CGSize = .zero
    @State private var open = false

    private let size: CGFloat = 58
    private let edge: CGFloat = 12

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width, h = geo.size.height
            let bRangeX = max(w - size - 2 * edge, 1), bRangeY = max(h - size - 2 * edge, 1)
            let bLeft = edge + bx * bRangeX, bTop = edge + by * bRangeY
            let bCenter = CGPoint(x: bLeft + size / 2 + bubbleDrag.width, y: bTop + size / 2 + bubbleDrag.height)

            // A compact window that opens on the side of the button with more room, sized to fit there.
            let winW = min(w * 0.9, 380)
            let spaceAbove = bTop - 2 * edge, spaceBelow = h - (bTop + size) - 2 * edge
            let above = spaceAbove >= spaceBelow
            let winH = min(h - 2 * edge, max(min(min(540, h * 0.62), above ? spaceAbove : spaceBelow), 300))
            let wRangeX = max(w - winW - 2 * edge, 0), wRangeY = max(h - winH - 2 * edge, 0)
            let anchoredLeft = bx > 0.5 ? bLeft + size - winW : bLeft
            let anchoredTop = above ? bTop - winH - edge : bTop + size + edge
            let wLeft = wx >= 0 ? edge + wx * wRangeX : min(max(anchoredLeft, edge), edge + wRangeX)
            let wTop = wy >= 0 ? edge + wy * wRangeY : min(max(anchoredTop, edge), edge + wRangeY)
            let liveLeft = min(max(wLeft + windowDrag.width, edge), edge + wRangeX)
            let liveTop = min(max(wTop + windowDrag.height, edge), edge + wRangeY)

            ZStack {
                if open {
                    AIChatWindow(chat: chat, screenName: screenName, onClose: toggle) { drag in
                        windowDrag = drag
                    } onDragEnd: { drag in
                        let l = min(max(wLeft + drag.width, edge), edge + wRangeX)
                        let t = min(max(wTop + drag.height, edge), edge + wRangeY)
                        wx = wRangeX > 0 ? (l - edge) / wRangeX : 0
                        wy = wRangeY > 0 ? (t - edge) / wRangeY : 0
                        windowDrag = .zero
                    }
                    .environmentObject(store)
                    .frame(width: winW, height: winH)
                    .position(x: liveLeft + winW / 2, y: liveTop + winH / 2)
                    // Grows out of (and shrinks back into) the button's centre.
                    .transition(.scale(scale: 0.04, anchor: UnitPoint(x: bCenter.x / max(w, 1), y: bCenter.y / max(h, 1))).combined(with: .opacity))
                }

                ZStack {
                    Circle().fill(aiGradient)
                    if chat.busy { ProgressView().tint(.white).scaleEffect(1.4) }
                    Image(systemName: open ? "xmark" : "sparkles")
                        .font(.system(size: open ? 22 : 24, weight: .bold))
                        .foregroundStyle(.white)
                        .rotationEffect(.degrees(open ? 90 : 0))
                        .contentTransition(.symbolEffect(.replace))
                }
                .frame(width: size, height: size)
                .shadow(color: .black.opacity(0.4), radius: 10, y: 4)
                .position(bCenter)
                .gesture(
                    DragGesture(minimumDistance: 6)
                        .onChanged { bubbleDrag = $0.translation }
                        .onEnded { v in
                            let x = min(max(bx + v.translation.width / bRangeX, 0), 1)
                            by = min(max(by + v.translation.height / bRangeY, 0), 1)
                            bubbleDrag = .zero
                            withAnimation(.spring(response: 0.35, dampingFraction: 0.8)) { bx = x < 0.5 ? 0 : 1 } // snap to the nearer side
                        }
                )
                .onTapGesture(perform: toggle)
                .accessibilityLabel(open ? "Close the AI coach" : "Ask the AI coach")
                .accessibilityAddTraits(.isButton)
            }
        }
    }

    private func toggle() {
        chat.screen = screenName
        withAnimation(open ? .easeIn(duration: 0.22) : .spring(response: 0.42, dampingFraction: 0.72)) { open.toggle() }
    }
}

/// The floating chat window. Its top bar is the handle you drag it by.
struct AIChatWindow: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var chat: AIChatManager
    let screenName: String
    let onClose: () -> Void
    let onDrag: (CGSize) -> Void
    let onDragEnd: (CGSize) -> Void
    @State private var input = ""
    @State private var showSettings = false

    var body: some View {
        VStack(spacing: 0) {
            header
            if !chat.hasKey || showSettings {
                AIChatSettings(chat: chat, onDone: { showSettings = false })
            } else {
                conversation
            }
        }
        .background(RoundedRectangle(cornerRadius: 28, style: .continuous).fill(Palette.surfaceLow))
        .overlay(RoundedRectangle(cornerRadius: 28, style: .continuous).stroke(aiGradient.opacity(0.6), lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .shadow(color: .black.opacity(0.55), radius: 24, y: 10)
    }

    private var header: some View {
        VStack(spacing: 6) {
            Capsule().fill(Palette.muted.opacity(0.4)).frame(width: 36, height: 4).padding(.top, 6)
            HStack(spacing: 8) {
                Image(systemName: "sparkles").foregroundStyle(Palette.mint)
                VStack(alignment: .leading, spacing: 1) {
                    Text("AI coach").font(.headline).foregroundStyle(Palette.text)
                    if chat.hasKey && !showSettings { Text(chat.model).font(.caption2).foregroundStyle(Palette.muted).lineLimit(1) }
                }
                Spacer()
                if chat.hasKey && !showSettings {
                    Menu {
                        Button("New chat") { chat.newChat() }
                        ShareLink(item: chat.handoffText(store: store)) { Label("Send my summary to ChatGPT or Gemini app", systemImage: "square.and.arrow.up") }
                        Button("AI settings") { showSettings = true }
                    } label: { Text("More").foregroundStyle(Palette.mint) }
                }
                Button(action: onClose) { Image(systemName: "xmark").font(.headline).foregroundStyle(Palette.mint).padding(8) }
                    .accessibilityLabel("Close")
            }
            // Both connected? Switch between them right here.
            if chat.connected.count > 1 && !showSettings {
                AIProviderChips(providers: AIChatManager.providers.filter { chat.isConnected($0) }, selected: chat.provider, connected: { _ in false }) { chat.use($0) }
            }
        }
        .padding(.horizontal, 14).padding(.bottom, 8)
        .background(LinearGradient(colors: [Color(red: 0.48, green: 0.38, blue: 1).opacity(0.22), .clear], startPoint: .top, endPoint: .bottom))
        .contentShape(Rectangle())
        .gesture(DragGesture(minimumDistance: 4, coordinateSpace: .global).onChanged { onDrag($0.translation) }.onEnded { onDragEnd($0.translation) })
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

    private func send() {
        chat.ask(input, store: store)
        input = ""
    }

    private var conversation: some View {
        VStack(spacing: 0) {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 8) {
                        if chat.messages.isEmpty {
                            Text("Ask about your training, recovery or how REPULSE works. Your latest workouts are included automatically.")
                                .foregroundStyle(Palette.muted).padding(.vertical, 10)
                        }
                        ForEach(Array(chat.messages.enumerated()), id: \.offset) { i, m in
                            AIMessageBubble(message: m).id(i)
                                .transition(.asymmetric(insertion: .scale(scale: 0.85, anchor: m.fromUser ? .bottomTrailing : .bottomLeading).combined(with: .opacity), removal: .opacity))
                        }
                        if chat.busy {
                            HStack(spacing: 8) { ProgressView(); Text("Thinking…").foregroundStyle(Palette.muted) }.id("busy")
                        }
                    }
                    .padding(.horizontal, 14)
                }
                .onChange(of: chat.messages.count) { _, n in withAnimation { proxy.scrollTo(chat.busy ? AnyHashable("busy") : AnyHashable(n - 1), anchor: .bottom) } }
                .onChange(of: chat.busy) { _, b in if b { withAnimation { proxy.scrollTo("busy", anchor: .bottom) } } }
            }

            if chat.messages.isEmpty && !chat.busy {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        ForEach(suggestions, id: \.self) { q in
                            Button(q) { chat.ask(q, store: store) }
                                .font(.subheadline).padding(.horizontal, 12).padding(.vertical, 8)
                                .background(Capsule().stroke(Palette.line)).foregroundStyle(Palette.text)
                        }
                    }
                    .padding(.horizontal, 14)
                }
            }

            HStack(spacing: 8) {
                TextField("Ask anything…", text: $input, axis: .vertical)
                    .lineLimit(1...4)
                    .submitLabel(.send)
                    .onSubmit(send)
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .background(RoundedRectangle(cornerRadius: 20).stroke(Palette.line))
                    .foregroundStyle(Palette.text)
                let ready = !chat.busy && !input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                Button(action: send) {
                    Image(systemName: "arrow.up").font(.headline.bold()).foregroundStyle(.white)
                        .frame(width: 44, height: 44)
                        .background(Circle().fill(ready ? AnyShapeStyle(aiGradient) : AnyShapeStyle(Color.gray.opacity(0.3))))
                }
                .disabled(!ready)
                .accessibilityLabel("Send")
            }
            .padding(12)
        }
    }
}

struct AIMessageBubble: View {
    let message: AiMessage

    var body: some View {
        let text = (try? AttributedString(markdown: message.text, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace))) ?? AttributedString(message.text)
        HStack {
            if message.fromUser { Spacer(minLength: 32) }
            Text(text)
                .textSelection(.enabled)
                .padding(.horizontal, 12).padding(.vertical, 9)
                .foregroundStyle(message.isError ? Palette.coral : message.fromUser ? Palette.onPrimaryContainer : Palette.text)
                .background(RoundedRectangle(cornerRadius: 18).fill(message.isError ? Palette.coral.opacity(0.15) : message.fromUser ? Palette.mintDeep : Palette.cardHigh))
            if !message.fromUser { Spacer(minLength: 32) }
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
            VStack(alignment: .leading, spacing: 12) {
                Text("Connect Gemini, your ChatGPT Plus/Pro account, or both. REPULSE sends your goal, body weight and workouts with each question, straight from this iPhone.")
                    .font(.subheadline).foregroundStyle(Palette.muted)
                AIProviderChips(providers: AIChatManager.providers, selected: provider, connected: { chat.isConnected($0) }) { p in
                    provider = p; key = ""; error = nil
                }

                if chat.isConnected(provider) {
                    Text(provider.signIn ? "Signed in to ChatGPT" + (chat.chatGptEmail.map { " as \($0)" } ?? "") : "\(provider.title) is connected")
                        .bold().foregroundStyle(Palette.text)
                    if provider.signIn {
                        Text("Uses your plan's limits (Plus has a 5-hour limit shared by all apps).").font(.footnote).foregroundStyle(Palette.muted)
                    }
                    if chat.provider != provider {
                        Button("Chat with \(provider.title)") { chat.use(provider) }
                            .buttonStyle(.borderedProminent).tint(Palette.mint).foregroundStyle(Palette.onPrimary)
                    }
                    Picker("Model", selection: Binding(get: { chat.model(provider) }, set: { chat.setModel($0, for: provider) })) {
                        ForEach(chat.models(provider), id: \.self) { Text($0).tag($0) }
                    }
                    .tint(Palette.mint)
                    Button(provider.signIn ? "Sign out of ChatGPT" : "Remove \(provider.title) key", role: .destructive) { chat.removeKey(provider) }
                } else if provider.signIn {
                    Text("Use your ChatGPT Plus or Pro plan").font(.subheadline.bold()).foregroundStyle(Palette.text)
                    Text("Sign in with your ChatGPT account; no API key or extra billing. It counts against your plan's limits (Plus has a 5-hour limit shared by all apps) and can't see your ChatGPT chats.")
                        .font(.footnote).foregroundStyle(Palette.muted)
                    if let error { Text(error).foregroundStyle(Palette.coral) }
                    Button(chat.signingIn ? "Finish signing in…" : "Sign in with ChatGPT") {
                        error = nil
                        Task { error = await chat.signInWithChatGpt() }
                    }
                    .buttonStyle(.borderedProminent).tint(Palette.mint).foregroundStyle(Palette.onPrimary)
                    .disabled(chat.signingIn)
                } else {
                    Text(provider.keyHint).font(.subheadline.bold()).foregroundStyle(Palette.text)
                    if provider == .gemini {
                        Text("On Gemini's free tier, Google may use your chats to improve its products.").font(.footnote).foregroundStyle(Palette.muted)
                    }
                    if let url = URL(string: provider.keyUrl) { Link("Get a key", destination: url).foregroundStyle(Palette.mint) }
                    SecureField("\(provider.title) API key", text: $key)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .padding(12).background(RoundedRectangle(cornerRadius: 12).stroke(Palette.line)).foregroundStyle(Palette.text)
                    if let error { Text(error).foregroundStyle(Palette.coral) }
                    Button(checking ? "Checking…" : "Connect") {
                        checking = true
                        Task {
                            error = await chat.connect(provider, key: key)
                            checking = false
                            if error == nil { key = "" }
                        }
                    }
                    .buttonStyle(.borderedProminent).tint(Palette.mint).foregroundStyle(Palette.onPrimary)
                    .disabled(checking || key.isEmpty)
                }

                Text("Your goal").font(.headline).foregroundStyle(Palette.text).padding(.top, 6)
                ForEach(AIChatManager.goals, id: \.self) { g in
                    Button { chat.goal = g } label: {
                        HStack { Text(g); Spacer(); if chat.goal == g { Image(systemName: "checkmark") } }
                            .padding(10).background(RoundedRectangle(cornerRadius: 12).fill(chat.goal == g ? Palette.mintDeep : Palette.card))
                    }
                    .foregroundStyle(Palette.text)
                }
                TextField("Or describe it", text: $chat.goal)
                    .padding(12).background(RoundedRectangle(cornerRadius: 12).stroke(Palette.line)).foregroundStyle(Palette.text)
                if chat.hasKey {
                    Button("Back to chat", action: onDone).buttonStyle(.borderedProminent).tint(Palette.mint).foregroundStyle(Palette.onPrimary).frame(maxWidth: .infinity)
                }
            }
            .padding(14)
        }
        .onAppear { provider = chat.provider }
    }
}

/// A row of provider choices that scrolls sideways (three don't fit a segmented control).
struct AIProviderChips: View {
    let providers: [AiProvider]
    let selected: AiProvider
    let connected: (AiProvider) -> Bool
    let onPick: (AiProvider) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(providers, id: \.self) { p in
                    let on = p == selected
                    Button { onPick(p) } label: {
                        Text(p.title + (connected(p) ? " ✓" : ""))
                            .font(.subheadline.weight(on ? .semibold : .regular))
                            .padding(.horizontal, 12).padding(.vertical, 7)
                            .background(Capsule().fill(on ? Palette.mintDeep : Color.clear))
                            .overlay(Capsule().stroke(on ? Palette.mint.opacity(0.6) : Palette.line))
                            .foregroundStyle(on ? Palette.mint : Palette.text)
                    }
                }
            }
        }
    }
}
