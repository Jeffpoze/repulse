import CoreImage.CIFilterBuiltins
import CryptoKit
import Foundation
import RepulseCore
import Security
import SwiftUI
import UIKit

/// Encrypted sync with your other phones (Android or iPhone) through the repulse-sync relay.
/// Same format and keys as Android (core/sync CloudSync); the secret stays in the Keychain.
@MainActor
final class PhoneSync: ObservableObject {
    @Published private(set) var paired = false
    @Published private(set) var code: String?
    @Published private(set) var syncing = false
    @Published private(set) var lastSync: Date?
    @Published private(set) var otherPhones = 0
    @Published var message: String?

    private let service = "app.repulse.phonesync"
    private let defaults = UserDefaults.standard
    private var pending: Task<Void, Never>?

    init() { reload() }

    // MARK: Keys (HMAC-SHA256 labels and AES-GCM, matching CloudKeys on Android)

    private struct Keys {
        let group: String
        let token: String
        let enc: SymmetricKey

        init(secret: Data) {
            let key = SymmetricKey(data: secret)
            func mac(_ label: String) -> Data { Data(HMAC<SHA256>.authenticationCode(for: Data(label.utf8), using: key)) }
            group = PhoneSync.hex(mac(CloudSync.shared.GROUP_LABEL).prefix(16))
            token = PhoneSync.hex(mac(CloudSync.shared.AUTH_LABEL))
            enc = SymmetricKey(data: mac(CloudSync.shared.ENC_LABEL))
        }

        func seal(_ plain: Data, device: String) throws -> Data {
            let box = try AES.GCM.seal(plain, using: enc, authenticating: Data("\(group):\(device)".utf8))
            guard let combined = box.combined else { throw CocoaError(.coderInvalidValue) }
            return Data([UInt8(CloudSync.shared.BLOB_VERSION)]) + combined
        }

        func open(_ blob: Data, device: String) -> Data? {
            guard blob.count >= 1 + 12 + 16, blob.first == UInt8(CloudSync.shared.BLOB_VERSION),
                  let box = try? AES.GCM.SealedBox(combined: blob.dropFirst()) else { return nil }
            return try? AES.GCM.open(box, using: enc, authenticating: Data("\(group):\(device)".utf8))
        }
    }

    nonisolated static func hex<D: Sequence>(_ d: D) -> String where D.Element == UInt8 {
        d.map { String(format: "%02x", $0) }.joined()
    }

    private var deviceId: String {
        if let id = defaults.string(forKey: "repulse.sync.device") { return id }
        var bytes = [UInt8](repeating: 0, count: 8)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        let id = Self.hex(bytes)
        defaults.set(id, forKey: "repulse.sync.device")
        return id
    }

    private func reload() {
        let s = secret()
        paired = s != nil
        code = s.map { CloudSync.shared.code(secret: $0.kotlinBytes) }
        let t = defaults.double(forKey: "repulse.sync.last")
        lastSync = t > 0 ? Date(timeIntervalSince1970: t) : nil
        otherPhones = defaults.integer(forKey: "repulse.sync.others")
    }

    // MARK: Pairing

    /// First phone: makes the secret and shows its code.
    func start(store: WorkoutStore) {
        if secret() == nil {
            var bytes = [UInt8](repeating: 0, count: 32)
            guard SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) == errSecSuccess else { return }
            saveSecret(Data(bytes))
        }
        reload()
        message = "Scan this code with REPULSE on your other phone."
        syncSoon(store: store, after: 0)
    }

    /// Other phones: joins with a scanned or pasted code. Returns an error message or nil.
    func join(_ text: String, store: WorkoutStore) -> String? {
        guard let bytes = CloudSync.shared.parseCode(text: text) else { return "That isn't a REPULSE sync code." }
        saveSecret(bytes.data)
        defaults.removeObject(forKey: "repulse.sync.seen")
        reload()
        syncSoon(store: store, after: 0)
        return nil
    }

    /// Stops syncing here and removes this phone's copy from the relay.
    func unpair() async {
        if let s = secret() {
            let keys = Keys(secret: s)
            _ = await http("DELETE", CloudSync.shared.deviceUrl(group: keys.group, device: deviceId), token: keys.token, body: nil)
        }
        SecItemDelete(query() as CFDictionary)
        for k in ["repulse.sync.seen", "repulse.sync.last", "repulse.sync.others"] { defaults.removeObject(forKey: k) }
        message = nil
        reload()
    }

    // MARK: Syncing

    func syncSoon(store: WorkoutStore, after seconds: Double = 3) {
        guard paired else { return }
        pending?.cancel()
        pending = Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            guard !Task.isCancelled else { return }
            await self?.syncNow(store: store)
        }
    }

    func syncNow(store: WorkoutStore) async {
        guard !syncing, let s = secret() else { return }
        syncing = true
        message = await exchange(keys: Keys(secret: s), store: store)
        syncing = false
        reload()
    }

    /// Uploads this phone's data, then merges every other phone's newer upload.
    private func exchange(keys: Keys, store: WorkoutStore) async -> String? {
        let me = deviceId
        var routes: [String: [RoutePointInput]] = [:]
        for w in store.history where ["walk", "run", "cycle"].contains(w.cardKind) {
            if let r = store.outdoor.route(for: w.id), r.allPoints.count >= 2 { routes[w.id] = r.toRouteInputs() }
        }
        let json = store.app.cloudPayloadJson(
            deviceName: UIDevice.current.name,
            routes: routes,
            savedRoutesJson: store.savedRoutes.exportJson(),
            deletedRouteIds: Array(store.savedRoutes.deletedIds),
            nowMs: Int64(Date.now.timeIntervalSince1970 * 1000)
        )
        guard let blob = try? keys.seal(Data(json.utf8), device: me) else { return "Couldn't encrypt your data." }
        guard let (put, _) = await http("PUT", CloudSync.shared.deviceUrl(group: keys.group, device: me), token: keys.token, body: blob) else {
            return "Couldn't reach the sync server. Check your connection."
        }
        if put == 403 { return "This code was replaced on another phone. Pair again." }
        guard (200..<300).contains(put) else { return "The sync server answered \(put)." }

        guard let (listed, body) = await http("GET", CloudSync.shared.groupUrl(group: keys.group), token: keys.token, body: nil),
              (200..<300).contains(listed) else { return "Couldn't reach the sync server. Check your connection." }
        let others = CloudSync.shared.parseDevices(text: String(decoding: body, as: UTF8.self)).filter { $0.device != me }
        var seen = defaults.dictionary(forKey: "repulse.sync.seen") as? [String: Int64] ?? [:]
        var problems = 0
        for d in others where d.updatedAt > (seen[d.device] ?? 0) {
            guard let (status, data) = await http("GET", CloudSync.shared.deviceUrl(group: keys.group, device: d.device), token: keys.token, body: nil),
                  (200..<300).contains(status) else { continue }
            guard let plain = keys.open(data, device: d.device) else { problems += 1; continue }
            let result = store.app.mergeCloudPayload(json: String(decoding: plain, as: UTF8.self))
            guard result.ok else { problems += 1; continue }
            // GPS trails of workouts from the other phone (kept if this phone already has one).
            for r in result.routes where store.outdoor.route(for: r.sessionId) == nil {
                let pts = r.points.map {
                    OutdoorTracking.Point(latitude: $0.latitude, longitude: $0.longitude, epochMs: $0.epochMs,
                                          accuracyM: $0.accuracyM, altitudeM: $0.altitudeM > -9000 ? $0.altitudeM : nil)
                }
                var route = OutdoorTracking.Route()
                route.segments = [pts]
                route.meters = store.app.routeSummary(points: r.points, maxMetersPerSecond: 25).meters
                store.outdoor.saveRoute(route, for: r.sessionId)
            }
            store.savedRoutes.mergeRemote(result.savedRoutesJson, deletedThere: result.deletedRouteIds)
            seen[d.device] = d.updatedAt
        }
        defaults.set(seen, forKey: "repulse.sync.seen")
        defaults.set(Date.now.timeIntervalSince1970, forKey: "repulse.sync.last")
        defaults.set(others.count, forKey: "repulse.sync.others")
        store.refresh()
        return problems > 0 ? "Couldn't read \(problems) phone's data. Pair it again with this phone's code." : nil
    }

    private func http(_ method: String, _ url: String, token: String, body: Data?) async -> (Int, Data)? {
        guard let u = URL(string: url) else { return nil }
        var req = URLRequest(url: u, timeoutInterval: 60)
        req.httpMethod = method
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        if let body {
            req.httpBody = body
            req.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        }
        guard let (data, resp) = try? await URLSession.shared.data(for: req), let http = resp as? HTTPURLResponse else { return nil }
        return (http.statusCode, data)
    }

    // MARK: Keychain

    private func query() -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: "secret"]
    }

    private func secret() -> Data? {
        var q = query()
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data, data.count == 32 else { return nil }
        return data
    }

    private func saveSecret(_ data: Data) {
        SecItemDelete(query() as CFDictionary)
        var item = query()
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(item as CFDictionary, nil)
    }
}

private extension Data {
    var kotlinBytes: KotlinByteArray {
        let array = KotlinByteArray(size: Int32(count))
        for (i, b) in enumerated() { array.set(index: Int32(i), value: Int8(bitPattern: b)) }
        return array
    }
}

private extension KotlinByteArray {
    var data: Data { Data((0..<Int(size)).map { UInt8(bitPattern: get(index: Int32($0))) }) }
}

/// Pair phones by QR code and keep workouts and routes in sync (same screen as Android).
struct PhoneSyncView: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var sync: PhoneSync
    @State private var scanning = false
    @State private var pasted = ""
    @State private var error: String?
    @State private var unpairing = false

    var body: some View {
        ScreenScaffold(title: "Phone sync") {
            Hint("Keep REPULSE the same on your iPhone and Android phone: workouts with sets, heart rate and GPS, your exercises and saved routes. Everything is encrypted on the phone with a key only your phones have; the sync server can't read it.")
            if !sync.paired {
                Panel {
                    Eyebrow("First phone", accent: true)
                    Text("Start here, then scan the code with your other phone.").foregroundStyle(Palette.text)
                    Button("Start sync on this phone") { sync.start(store: store) }.buttonStyle(FilledButton())
                }
                Panel {
                    Eyebrow("Joining phone", accent: true)
                    Text("Already started on your other phone? Scan the code it shows.").foregroundStyle(Palette.text)
                    Button("Scan code") { scanning = true }.buttonStyle(FilledButton())
                    TextField("Or paste the code", text: $pasted)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .padding(12)
                        .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
                        .foregroundStyle(Palette.text)
                    Button("Join") { error = sync.join(pasted, store: store) }
                        .buttonStyle(OutlineButton())
                        .disabled(pasted.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            } else {
                Panel {
                    Eyebrow("Pair another phone", accent: true)
                    Text("On your other phone, open REPULSE → Phone sync → Scan code.").foregroundStyle(Palette.text)
                    if let code = sync.code, let qr = Self.qr(code) {
                        HStack {
                            Spacer()
                            Image(uiImage: qr).interpolation(.none).resizable().frame(width: 230, height: 230)
                                .padding(10).background(.white, in: RoundedRectangle(cornerRadius: 12))
                                .accessibilityLabel("Pairing QR code")
                            Spacer()
                        }
                        Button("Copy code") { UIPasteboard.general.string = code }.buttonStyle(OutlineButton())
                        Hint("Anyone with this code can read your REPULSE data. Only show it to your own phones.")
                    }
                }
                Panel {
                    Eyebrow("Status", accent: true)
                    Text(statusText).foregroundStyle(Palette.text)
                    HStack(spacing: 8) {
                        Button("Sync now") { Task { await sync.syncNow(store: store) } }
                            .buttonStyle(FilledButton()).disabled(sync.syncing)
                        Button("Stop syncing") { unpairing = true }.buttonStyle(OutlineButton())
                    }
                }
            }
            if let text = error ?? sync.message { Hint(text) }
        }
        .sheet(isPresented: $scanning) {
            QrScannerView { text in
                guard scanning, CloudSync.shared.parseCode(text: text) != nil else { return }
                scanning = false
                error = sync.join(text, store: store)
            }
            .ignoresSafeArea()
        }
        .confirmationDialog("Stop syncing this phone?", isPresented: $unpairing, titleVisibility: .visible) {
            Button("Stop syncing", role: .destructive) { Task { await sync.unpair() } }
        } message: {
            Text("Your workouts stay on this phone. Its copy is removed from the sync server, and your other phones keep theirs.")
        }
    }

    private var statusText: String {
        if sync.syncing { return "Syncing…" }
        guard let last = sync.lastSync else { return "Not synced yet" }
        let ago = last.formatted(.relative(presentation: .named))
        return "Synced \(ago)" + (sync.otherPhones == 0 ? " · waiting for your other phone" : " · \(sync.otherPhones) other phone" + (sync.otherPhones > 1 ? "s" : ""))
    }

    static func qr(_ text: String) -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let out = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: 10, y: 10)),
              let cg = CIContext().createCGImage(out, from: out.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
}
