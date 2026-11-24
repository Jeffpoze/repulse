import AVFoundation
import CryptoKit
import Foundation
import RepulseCore
import Security
import SwiftUI

/// Byte-for-byte wire-compatible iOS port of Android's JournalWire.kt + NutriJournalSync.kt + JournalScreen.kt.
/// Uses exact HKDF-like HMAC-SHA256 derivation ("nutrition-journal-sync" salt + label + 0x01),
/// base64url (no padding), and HChaCha20 + CryptoKit ChaChaPoly (XChaCha20-Poly1305).
@MainActor
final class NutriJournalManager: ObservableObject {
    @Published private(set) var connected = false
    @Published private(set) var lastSyncedAt: Date?
    @Published private(set) var syncing = false
    @Published private(set) var errorMessage: String?
    @Published private(set) var journalWeightKg: Double?
    @Published private(set) var journalWeightDate: String?

    private let relayURL = URL(string: "https://nutrition-journal-sync.jeffpoze.workers.dev")!
    private let keychainAccount = "app.repulse.nj.pairing"
    private let lastSyncKey = "repulse.nj.lastSync"
    private let cursorKey = "repulse.nj.cursorInt"
    private let vaultKey = "repulse.nj.vault"
    private let weightKgKey = "repulse.nj.weightKg"
    private let weightDateKey = "repulse.nj.weightDate"
    private let pushedIdsKey = "repulse.nj.pushedIds"

    init() {
        connected = loadSecret() != nil
        if let ts = UserDefaults.standard.object(forKey: lastSyncKey) as? Double {
            lastSyncedAt = Date(timeIntervalSince1970: ts)
        }
        let w = UserDefaults.standard.double(forKey: weightKgKey)
        if (25...350).contains(w) { journalWeightKg = w }
        journalWeightDate = UserDefaults.standard.string(forKey: weightDateKey)
    }

    func connect(code: String) -> String? {
        guard let secret = Self.parsePairingCode(code) else {
            return "Enter a valid NutriJournal code (NJ1-…)."
        }
        guard saveSecret(secret) else {
            return "Could not store pairing key securely in Keychain."
        }
        let keys = DerivedKeys(secret: secret)
        if UserDefaults.standard.string(forKey: vaultKey) != keys.vault {
            UserDefaults.standard.set(keys.vault, forKey: vaultKey)
            UserDefaults.standard.set(Int64(0), forKey: cursorKey)
            UserDefaults.standard.removeObject(forKey: pushedIdsKey)
        }
        connected = true
        errorMessage = nil
        return nil
    }

    func disconnect() {
        deleteSecret()
        connected = false
        lastSyncedAt = nil
        journalWeightKg = nil
        journalWeightDate = nil
        errorMessage = nil
        UserDefaults.standard.removeObject(forKey: lastSyncKey)
        UserDefaults.standard.removeObject(forKey: cursorKey)
        UserDefaults.standard.removeObject(forKey: vaultKey)
        UserDefaults.standard.removeObject(forKey: weightKgKey)
        UserDefaults.standard.removeObject(forKey: weightDateKey)
        UserDefaults.standard.removeObject(forKey: pushedIdsKey)
    }

    func syncNow(store: WorkoutStore) async {
        guard let secret = loadSecret(), !syncing else { return }
        syncing = true
        errorMessage = nil
        defer { syncing = false }
        let keys = DerivedKeys(secret: secret)

        do {
            // 1. Pull paginated encrypted changes from /v1/pull?since=<Int64>&limit=100
            var cursor = Int64(UserDefaults.standard.integer(forKey: cursorKey))
            if UserDefaults.standard.string(forKey: vaultKey) != keys.vault {
                cursor = 0
                UserDefaults.standard.set(keys.vault, forKey: vaultKey)
            }
            var newestWeightDate: Date = journalWeightDate.flatMap { Self.parseIsoDate($0) } ?? .distantPast
            var newestWeightDateStr = journalWeightDate
            var newestWeightKg = journalWeightKg

            let isoFmt = ISO8601DateFormatter()
            isoFmt.formatOptions = [.withInternetDateTime, .withFractionalSeconds]

            for _ in 0..<20 {
                let url = URL(string: "https://nutrition-journal-sync.jeffpoze.workers.dev/v1/pull?since=\(cursor)&limit=100")!
                var req = URLRequest(url: url)
                req.httpMethod = "GET"
                req.timeoutInterval = 20
                req.setValue("application/json", forHTTPHeaderField: "content-type")
                req.setValue(keys.vault, forHTTPHeaderField: "x-vault")
                req.setValue("Bearer \(keys.token)", forHTTPHeaderField: "authorization")

                let (data, resp) = try await URLSession.shared.data(for: req)
                guard let http = resp as? HTTPURLResponse else {
                    throw NSError(domain: "NutriJournal", code: 1, userInfo: [NSLocalizedDescriptionKey: "Sync service unavailable."])
                }
                if http.statusCode == 401 {
                    throw NSError(domain: "NutriJournal", code: 401, userInfo: [NSLocalizedDescriptionKey: "Connection rejected. Reconnect with your current pairing code."])
                }
                guard (200...299).contains(http.statusCode) else {
                    throw NSError(domain: "NutriJournal", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "Sync service unavailable (HTTP \(http.statusCode))."])
                }
                guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                      let items = json["items"] as? [[String: Any]] else {
                    throw NSError(domain: "NutriJournal", code: 2, userInfo: [NSLocalizedDescriptionKey: "Unexpected sync response."])
                }

                for item in items {
                    guard let opened = Self.openItem(keys: keys, item: item) else { continue }
                    if opened.kind == "health", opened.id.hasPrefix("weight|"), !opened.deleted,
                       let samples = opened.body as? [[String: Any]] {
                        for sample in samples {
                            guard sample["type"] as? String == "weight",
                                  let amount = (sample["value"] as? NSNumber)?.doubleValue,
                                  let unit = sample["unit"] as? String,
                                  let startStr = sample["start"] as? String,
                                  let sampleDate = Self.parseIsoDate(startStr),
                                  sampleDate <= Date.now.addingTimeInterval(300) else { continue }
                            let kg: Double
                            switch unit {
                            case "lb": kg = amount * 0.45359237
                            case "kg": kg = amount
                            default: continue
                            }
                            guard kg.isFinite, (25.0...350.0).contains(kg) else { continue }
                            if sampleDate >= newestWeightDate {
                                newestWeightDate = sampleDate
                                newestWeightDateStr = String(startStr.prefix(10))
                                newestWeightKg = kg
                            }
                        }
                    }
                }

                let nextCursor = (json["next"] as? NSNumber)?.int64Value ?? cursor
                let more = (json["more"] as? Bool) == true
                cursor = max(cursor, nextCursor)
                UserDefaults.standard.set(Int(cursor), forKey: cursorKey)
                if !more || items.isEmpty { break }
            }

            if let kg = newestWeightKg {
                journalWeightKg = kg
                journalWeightDate = newestWeightDateStr
                UserDefaults.standard.set(kg, forKey: weightKgKey)
                UserDefaults.standard.set(newestWeightDateStr, forKey: weightDateKey)
                store.app.setJournalWeightKg(kg: kg)
            }

            // 2. Push finished REPULSE workouts using exact JournalWire.seal envelope
            let dayFmt = DateFormatter()
            dayFmt.dateFormat = "yyyy-MM-dd"
            dayFmt.locale = Locale(identifier: "en_US_POSIX")
            let isoSecFmt = ISO8601DateFormatter()
            isoSecFmt.formatOptions = [.withInternetDateTime]

            let nowMs = Int64(Date.now.timeIntervalSince1970 * 1000)
            let workoutsToPush = Array(store.history.prefix(100))
            let sealedItems: [[String: Any]] = workoutsToPush.compactMap { w in
                let detail = store.app.sessionDetail(sessionId: w.id)
                let route = store.outdoor.route(for: w.id)
                let wid = "repulse-\(w.id)"
                let startDate = Date(timeIntervalSince1970: Double(w.startedAtEpochMs) / 1000)
                let endDate = Date(timeIntervalSince1970: Double(max(w.endedAtEpochMs, w.startedAtEpochMs + w.activeSeconds * 1000)) / 1000)
                let kind: String = switch w.cardKind {
                case "walk": "walk"
                case "run": "run"
                case "cycle": "cycle"
                default: w.sets > 0 ? "strength" : "other"
                }

                var body: [String: Any] = [
                    "id": wid,
                    "day": dayFmt.string(from: startDate),
                    "kind": kind,
                    "name": w.title,
                    "source": "REPULSE",
                    "startedAt": isoSecFmt.string(from: startDate),
                    "startOffsetSeconds": Int(detail?.startOffsetSec ?? Int32(TimeZone.current.secondsFromGMT(for: startDate))),
                    "endedAt": isoSecFmt.string(from: endDate),
                    "finishedAt": isoSecFmt.string(from: endDate),
                    "minutes": Int((Double(w.activeSeconds) / 60.0).rounded()),
                    "activeSeconds": Int(w.activeSeconds),
                    "exercises": [],
                    "notes": "",
                    "v": 1
                ]
                if let activeCal = store.calories(for: w) {
                    body["activeCalories"] = activeCal
                    body["totalCalories"] = w.totalCalories > 0 ? Int(w.totalCalories) : activeCal
                }
                if w.avgHr > 0 { body["avgHeartRate"] = Int(w.avgHr) }
                if w.maxHr > 0 { body["maxHeartRate"] = Int(w.maxHr) }
                if w.meters > 0 {
                    body["distance"] = (w.meters / 10.0).rounded() / 100.0
                    body["unit"] = "km"
                }
                if let steps = route?.steps, steps > 0 {
                    body["steps"] = steps
                }
                let updatedMs = max(w.endedAtEpochMs, nowMs)
                return Self.sealItem(keys: keys, kind: "workout", id: wid, body: body, updated: updatedMs, deleted: false)
            }

            if !sealedItems.isEmpty {
                var req = URLRequest(url: relayURL.appendingPathComponent("v1/push"))
                req.httpMethod = "POST"
                req.timeoutInterval = 20
                req.setValue("application/json", forHTTPHeaderField: "content-type")
                req.setValue(keys.vault, forHTTPHeaderField: "x-vault")
                req.setValue("Bearer \(keys.token)", forHTTPHeaderField: "authorization")
                req.httpBody = try JSONSerialization.data(withJSONObject: ["items": sealedItems])
                let (respData, resp) = try await URLSession.shared.data(for: req)
                guard let http = resp as? HTTPURLResponse else {
                    throw NSError(domain: "NutriJournal", code: 3, userInfo: [NSLocalizedDescriptionKey: "Sync push unavailable."])
                }
                if http.statusCode == 401 {
                    throw NSError(domain: "NutriJournal", code: 401, userInfo: [NSLocalizedDescriptionKey: "Connection rejected. Reconnect with your current pairing code."])
                }
                guard (200...299).contains(http.statusCode),
                      let obj = try? JSONSerialization.jsonObject(with: respData) as? [String: Any],
                      (obj["ok"] as? Bool) == true else {
                    throw NSError(domain: "NutriJournal", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "Sync push failed (HTTP \(http.statusCode))."])
                }
            }

            let now = Date.now
            lastSyncedAt = now
            UserDefaults.standard.set(now.timeIntervalSince1970, forKey: lastSyncKey)
            store.refresh()
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    // MARK: Wire Seal / Open (exact JournalWire.kt parity)

    private struct OpenedChange {
        let kind: String
        let id: String
        let body: Any?
        let updated: Int64
        let deleted: Bool
    }

    private static func sealItem(keys: DerivedKeys, kind: String, id: String, body: Any, updated: Int64, deleted: Bool) -> [String: Any]? {
        let envelope: [String: Any] = ["kind": kind, "id": id, "body": body]
        guard let plain = try? JSONSerialization.data(withJSONObject: envelope),
              let encoded = try? XChaChaPoly.sealBase64Url(plain, key: keys.enc) else { return nil }
        return [
            "id": keys.itemId(kind: kind, id: id),
            "updated": updated,
            "deleted": deleted ? 1 : 0,
            "data": encoded
        ]
    }

    private static func openItem(keys: DerivedKeys, item: [String: Any]) -> OpenedChange? {
        guard let encoded = item["data"] as? String,
              let wireId = item["id"] as? String,
              let updated = (item["updated"] as? NSNumber)?.int64Value, updated > 0,
              let deletedInt = (item["deleted"] as? NSNumber)?.intValue, (0...1).contains(deletedInt),
              let plain = try? XChaChaPoly.openBase64Url(encoded, key: keys.enc),
              let obj = try? JSONSerialization.jsonObject(with: plain) as? [String: Any],
              let kind = obj["kind"] as? String,
              let id = obj["id"] as? String,
              keys.itemId(kind: kind, id: id) == wireId else { return nil }
        return OpenedChange(kind: kind, id: id, body: obj["body"], updated: updated, deleted: deletedInt == 1)
    }

    private static func parseIsoDate(_ raw: String) -> Date? {
        let frac = ISO8601DateFormatter()
        frac.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let d = frac.date(from: raw) { return d }
        let plain = ISO8601DateFormatter()
        plain.formatOptions = [.withInternetDateTime]
        return plain.date(from: raw)
    }

    // MARK: Pairing Code & Keychain

    static func parsePairingCode(_ raw: String) -> Data? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.hasPrefix("NJ1-") else { return nil }
        let tail = String(trimmed.dropFirst(4))
        guard tail.count == 43, let data = base64UrlDecode(tail), data.count == 32,
              base64UrlEncode(data) == tail else { return nil }
        return data
    }

    private func saveSecret(_ secret: Data) -> Bool {
        deleteSecret()
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: keychainAccount,
            kSecValueData as String: secret,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        return SecItemAdd(query as CFDictionary, nil) == errSecSuccess
    }

    private func loadSecret() -> Data? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: keychainAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var ref: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &ref) == errSecSuccess,
              let data = ref as? Data, data.count == 32 else { return nil }
        return data
    }

    private func deleteSecret() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: keychainAccount
        ]
        SecItemDelete(query as CFDictionary)
    }
}

// MARK: - Crypto (Exact JournalWire.kt HKDF + HChaCha20 + ChaChaPoly = XChaCha20-Poly1305)

private struct DerivedKeys {
    let vault: String
    let token: String
    let enc: Data
    let ids: SymmetricKey

    init(secret: Data) {
        // JournalWire.kt:41-43:
        // val prk = hmac("nutrition-journal-sync", secret)
        // derive(label, size) = hmac(prk, label + 0x01).copyOf(size)
        let saltKey = SymmetricKey(data: Data("nutrition-journal-sync".utf8))
        let prk = Data(HMAC<SHA256>.authenticationCode(for: secret, using: saltKey))
        let prkKey = SymmetricKey(data: prk)

        func derive(_ label: String, _ size: Int) -> Data {
            var input = Data(label.utf8)
            input.append(1)
            return Data(HMAC<SHA256>.authenticationCode(for: input, using: prkKey)).prefix(size)
        }

        self.vault = derive("vault", 16).hexString
        self.token = derive("auth", 32).hexString
        self.enc = derive("encrypt", 32)
        self.ids = SymmetricKey(data: derive("ids", 32))
    }

    func itemId(kind: String, id: String) -> String {
        let mac = Data(HMAC<SHA256>.authenticationCode(for: Data("\(kind)\u{0000}\(id)".utf8), using: ids))
        return String(mac.hexString.prefix(40))
    }
}

private func base64UrlEncode(_ data: Data) -> String {
    data.base64EncodedString()
        .replacingOccurrences(of: "+", with: "-")
        .replacingOccurrences(of: "/", with: "_")
        .replacingOccurrences(of: "=", with: "")
}

private func base64UrlDecode(_ str: String) -> Data? {
    var b64 = str.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
    let rem = b64.count % 4
    if rem > 0 { b64.append(String(repeating: "=", count: 4 - rem)) }
    return Data(base64Encoded: b64)
}

private enum XChaChaPoly {
    static func sealBase64Url(_ plaintext: Data, key: Data) throws -> String {
        var nonce24 = Data(count: 24)
        _ = nonce24.withUnsafeMutableBytes { SecRandomCopyBytes(kSecRandomDefault, 24, $0.baseAddress!) }
        let subkey = hChaCha20(key: key, nonce16: nonce24.prefix(16))
        var ietfNonce = Data(count: 12)
        ietfNonce.replaceSubrange(4..<12, with: nonce24.suffix(8))
        let sealed = try ChaChaPoly.seal(plaintext, using: SymmetricKey(data: subkey), nonce: ChaChaPoly.Nonce(data: ietfNonce))
        var out = Data()
        out.append(nonce24)
        out.append(sealed.ciphertext)
        out.append(sealed.tag)
        return base64UrlEncode(out)
    }

    static func openBase64Url(_ encoded: String, key: Data) throws -> Data {
        guard let raw = base64UrlDecode(encoded), raw.count >= 40 else {
            throw NSError(domain: "XChaChaPoly", code: 1)
        }
        let nonce24 = raw.prefix(24)
        let body = raw.dropFirst(24)
        let ciphertext = body.dropLast(16)
        let tag = body.suffix(16)
        let subkey = hChaCha20(key: key, nonce16: nonce24.prefix(16))
        var ietfNonce = Data(count: 12)
        ietfNonce.replaceSubrange(4..<12, with: nonce24.suffix(8))
        let box = try ChaChaPoly.SealedBox(nonce: ChaChaPoly.Nonce(data: ietfNonce), ciphertext: ciphertext, tag: tag)
        return try ChaChaPoly.open(box, using: SymmetricKey(data: subkey))
    }

    /// Standard HChaCha20 subkey derivation (draft-irtf-cfrg-xchacha).
    private static func hChaCha20(key: Data, nonce16: Data) -> Data {
        func u32(_ data: Data, _ offset: Int) -> UInt32 {
            let b0 = UInt32(data[data.startIndex + offset])
            let b1 = UInt32(data[data.startIndex + offset + 1]) << 8
            let b2 = UInt32(data[data.startIndex + offset + 2]) << 16
            let b3 = UInt32(data[data.startIndex + offset + 3]) << 24
            return b0 | b1 | b2 | b3
        }
        var s: [UInt32] = [
            0x61707865, 0x3320646e, 0x79622d32, 0x6b206574,
            u32(key, 0), u32(key, 4), u32(key, 8), u32(key, 12),
            u32(key, 16), u32(key, 20), u32(key, 24), u32(key, 28),
            u32(nonce16, 0), u32(nonce16, 4), u32(nonce16, 8), u32(nonce16, 12)
        ]
        func rotl(_ v: UInt32, _ n: UInt32) -> UInt32 { (v << n) | (v >> (32 - n)) }
        func qr(_ a: Int, _ b: Int, _ c: Int, _ d: Int) {
            s[a] = s[a] &+ s[b]; s[d] = rotl(s[d] ^ s[a], 16)
            s[c] = s[c] &+ s[d]; s[b] = rotl(s[b] ^ s[c], 12)
            s[a] = s[a] &+ s[b]; s[d] = rotl(s[d] ^ s[a], 8)
            s[c] = s[c] &+ s[d]; s[b] = rotl(s[b] ^ s[c], 7)
        }
        for _ in 0..<10 {
            qr(0, 4, 8, 12); qr(1, 5, 9, 13); qr(2, 6, 10, 14); qr(3, 7, 11, 15)
            qr(0, 5, 10, 15); qr(1, 6, 11, 12); qr(2, 7, 8, 13); qr(3, 4, 9, 14)
        }
        var out = Data(capacity: 32)
        for i in [0, 1, 2, 3, 12, 13, 14, 15] {
            var le = s[i].littleEndian
            withUnsafeBytes(of: &le) { out.append(contentsOf: $0) }
        }
        return out
    }
}

private extension Data {
    var hexString: String { map { String(format: "%02x", $0) }.joined() }
}

// MARK: - NutriJournal UI (Android JournalScreen.kt parity)

struct NutriJournalView: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var nj: NutriJournalManager
    @State private var code = ""
    @State private var scanning = false
    @State private var confirmDisconnect = false
    @State private var localError: String?

    var body: some View {
        let unit = store.app.weightUnitSymbol()
        let div = unit == "kg" ? 1.0 : 0.45359237

        ScreenScaffold(title: "Connect NutriJournal") {
            if nj.connected {
                Panel(highlight: true) {
                    Eyebrow("Connected", accent: true)
                    if let d = nj.lastSyncedAt {
                        Text("Last synced \(d.formatted(date: .abbreviated, time: .shortened))")
                            .font(.subheadline).foregroundStyle(Palette.text)
                    } else {
                        Text("Waiting for first sync").font(.subheadline).foregroundStyle(Palette.text)
                    }
                    if let err = nj.errorMessage { Hint(err) }

                    if let kg = nj.journalWeightKg {
                        let val = (kg / div).formatted(.number.precision(.fractionLength(1)))
                        Text("NutriJournal weight: \(val) \(unit)" + (nj.journalWeightDate.map { " · \($0)" } ?? ""))
                            .font(.subheadline).foregroundStyle(Palette.text)
                    }
                    let eff = store.app.effectiveWeightKgOrZero()
                    if eff > 0 {
                        let val = (eff / div).formatted(.number.precision(.fractionLength(1)))
                        Text("Weight used for estimates: \(val) \(unit)").font(.footnote).foregroundStyle(Palette.muted)
                    }
                    if store.app.hasManualWeight() && nj.journalWeightKg != nil {
                        Hint("You have a manual weight set, which overrides NutriJournal.")
                        Button("Use NutriJournal weight when available") {
                            store.app.clearBodyWeight()
                            store.refresh()
                        }
                        .buttonStyle(OutlineButton())
                    }
                    Button(nj.syncing ? "Syncing…" : "Sync now") {
                        Task { await nj.syncNow(store: store) }
                    }
                    .buttonStyle(FilledButton())
                    .disabled(nj.syncing)

                    Button("Disconnect", role: .destructive) { confirmDisconnect = true }
                        .foregroundStyle(Palette.coral)
                        .padding(.top, 4)
                }
            } else {
                Panel {
                    Hint("Open NutriJournal → Settings → Sync → Pairing code. Scan the QR code or paste the NJ1-… code below.")
                    Button(scanning ? "Close scanner" : "Scan pairing QR") {
                        scanning.toggle()
                    }
                    .buttonStyle(OutlineButton())

                    if scanning {
                        QrScannerView { scanned in
                            if scanned.hasPrefix("NJ1-") {
                                code = scanned
                                scanning = false
                                connectNow()
                            }
                        }
                        .frame(height: 240)
                        .clipShape(RoundedRectangle(cornerRadius: 16))
                    }

                    SecureField("Pairing code (NJ1-…)", text: $code)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .padding(14)
                        .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 14))
                        .foregroundStyle(Palette.text)

                    if let localError { Text(localError).font(.footnote).foregroundStyle(Palette.coral) }

                    Button("Connect") { connectNow() }
                        .buttonStyle(FilledButton())
                        .disabled(code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
        .confirmationDialog("Disconnect NutriJournal?", isPresented: $confirmDisconnect, titleVisibility: .visible) {
            Button("Disconnect", role: .destructive) {
                nj.disconnect()
                store.app.setJournalWeightKg(kg: 0)
                store.refresh()
            }
        } message: {
            Text("Local workouts stay on this phone. You can pair again anytime.")
        }
    }

    private func connectNow() {
        if let err = nj.connect(code: code) {
            localError = err
        } else {
            localError = nil
            code = ""
            Task { await nj.syncNow(store: store) }
        }
    }
}

/// Embedded AVFoundation QR scanner looking for NutriJournal NJ1- pairing codes.
private struct QrScannerView: UIViewControllerRepresentable {
    let onCode: (String) -> Void

    func makeUIViewController(context: Context) -> ScannerVC {
        let vc = ScannerVC()
        vc.onCode = onCode
        return vc
    }
    func updateUIViewController(_ uiViewController: ScannerVC, context: Context) {}

    final class ScannerVC: UIViewController, AVCaptureMetadataOutputObjectsDelegate {
        var onCode: ((String) -> Void)?
        private let session = AVCaptureSession()
        private var preview: AVCaptureVideoPreviewLayer?

        override func viewDidLoad() {
            super.viewDidLoad()
            view.backgroundColor = .black
            guard let device = AVCaptureDevice.default(for: .video),
                  let input = try? AVCaptureDeviceInput(device: device),
                  session.canAddInput(input) else { return }
            session.addInput(input)
            let output = AVCaptureMetadataOutput()
            guard session.canAddOutput(output) else { return }
            session.addOutput(output)
            output.setMetadataObjectsDelegate(self, queue: .main)
            output.metadataObjectTypes = [.qr]
            let layer = AVCaptureVideoPreviewLayer(session: session)
            layer.videoGravity = .resizeAspectFill
            layer.frame = view.bounds
            view.layer.addSublayer(layer)
            preview = layer
            DispatchQueue.global(qos: .userInitiated).async { [weak self] in
                self?.session.startRunning()
            }
        }

        override func viewDidLayoutSubviews() {
            super.viewDidLayoutSubviews()
            preview?.frame = view.bounds
        }

        override func viewWillDisappear(_ animated: Bool) {
            super.viewWillDisappear(animated)
            if session.isRunning { session.stopRunning() }
        }

        func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput metadataObjects: [AVMetadataObject], from connection: AVCaptureConnection) {
            for obj in metadataObjects {
                if let readable = obj as? AVMetadataMachineReadableCodeObject, let str = readable.stringValue {
                    onCode?(str)
                }
            }
        }
    }
}
