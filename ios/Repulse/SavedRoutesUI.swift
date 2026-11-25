import AudioToolbox
import CoreLocation
import RepulseCore
import SwiftUI
import UIKit
import UserNotifications

/// Saved routes (Strava-style), the same as Android: save a walk as a route, follow it on the next
/// one with an off-route buzz, and see your times every time you complete it. The maths is shared
/// (core/fitness SavedRoutes); this keeps the list on the phone and runs the follower.
@MainActor
final class SavedRouteLibrary: ObservableObject {
    @Published private(set) var routes: [SavedRoute] = []
    /// The route you chose to follow on your next (or current) outdoor workout.
    @Published private(set) var following: SavedRoute?
    /// Progress on `following` during the workout.
    @Published private(set) var follow: FollowState?

    private var follower: RouteFollower?
    private var followSession: String?
    /// Per route: each session's effort (nil when it didn't complete the route).
    private var efforts: [String: [String: RouteEffort?]] = [:]
    private let alertId = "repulse.route"

    private static var fileURL: URL { URL.documentsDirectory.appending(path: "saved-routes.json") }

    init() {
        let text = try? String(contentsOf: Self.fileURL, encoding: .utf8)
        routes = SavedRoutes.shared.fromJson(text: text)
        if let id = UserDefaults.standard.string(forKey: "repulse.followRoute") {
            following = routes.first { $0.id == id }
        }
    }

    private func store(_ list: [SavedRoute]) {
        try? SavedRoutes.shared.toJson(routes: list).write(to: Self.fileURL, atomically: true, encoding: .utf8)
        routes = list
    }

    /// Saves a finished outdoor workout as a route. Returns nil when it's too short.
    func save(_ app: RepulseApp, sessionId: String, cardKind: String, name: String, track: OutdoorTracking.Route) -> SavedRoute? {
        guard let r = app.makeSavedRoute(
            id: UUID().uuidString, name: name, cardKind: cardKind, sessionId: sessionId,
            points: track.toRouteInputs(), nowMs: Int64(Date.now.timeIntervalSince1970 * 1000)
        ) else { return nil }
        store(routes + [r])
        return r
    }

    func rename(_ id: String, _ name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        store(routes.map { r in
            r.id == id ? SavedRoute(id: r.id, name: trimmed, activity: r.activity, createdAtMs: r.createdAtMs, sourceSessionId: r.sourceSessionId, points: r.points) : r
        })
        if following?.id == id { following = routes.first { $0.id == id } }
    }

    /// Saved routes deleted on this phone (sent to your other phones so they delete them too).
    var deletedIds: Set<String> { Set(UserDefaults.standard.stringArray(forKey: "repulse.deletedRoutes") ?? []) }

    func exportJson() -> String { SavedRoutes.shared.toJson(routes: routes) }

    /// Adds another phone's saved routes: new ones are added, ones deleted on either phone are
    /// removed. A route both phones have keeps this phone's name.
    func mergeRemote(_ json: String, deletedThere: [String]) {
        let gone = deletedIds.union(deletedThere)
        UserDefaults.standard.set(Array(gone), forKey: "repulse.deletedRoutes")
        let known = Set(routes.map(\.id))
        let merged = routes.filter { !gone.contains($0.id) } + SavedRoutes.shared.fromJson(text: json).filter { !known.contains($0.id) && !gone.contains($0.id) }
        if merged.map(\.id) != routes.map(\.id) {
            store(merged)
            if let f = following, gone.contains(f.id) { choose(nil) }
        }
    }

    func delete(_ id: String) {
        UserDefaults.standard.set(Array(deletedIds.union([id])), forKey: "repulse.deletedRoutes")
        store(routes.filter { $0.id != id })
        efforts[id] = nil
        if following?.id == id { choose(nil) }
    }

    /// Picks the route to follow (nil = none). Kept until the workout ends.
    func choose(_ route: SavedRoute?) {
        UserDefaults.standard.set(route?.id, forKey: "repulse.followRoute")
        following = route
        follower = nil
        followSession = nil
        follow = nil
        // The watch follows it too, with its own GPS.
        WorkoutStore.shared.watch.publish(WorkoutStore.shared.live)
    }

    /// Called for every GPS fix of the active outdoor workout (iPhone GPS or the watch's, mirrored).
    func onFix(sessionId: String, latitude: Double, longitude: Double, accuracyM: Double) {
        guard let route = following else { return }
        if followSession != sessionId || follower == nil {
            follower = RouteFollower(route: route)
            followSession = sessionId
        }
        guard let st = follower?.update(p: LatLon(latitude: latitude, longitude: longitude, altitudeM: nil), accuracyM: accuracyM) else { return }
        let wasFinished = follow?.finished == true
        follow = st
        if st.justWentOff {
            buzz(3)
            notify("Off route", String(format: "You're %.0f m from %@.", st.distanceFromRouteM, route.name))
        } else if st.justCameBack {
            buzz(1)
        } else if st.finished && !wasFinished {
            buzz(2)
            notify("Route complete 🎉", "You finished \(route.name).")
        }
    }

    /// The workout ended: stop following (the route stays saved).
    func workoutEnded() {
        if following != nil { choose(nil) }
    }

    /// Your efforts on `route` across every finished outdoor workout on this phone.
    func bests(_ route: SavedRoute, store: WorkoutStore) -> RouteBests {
        var cache = efforts[route.id] ?? [:]
        for w in store.history where ["walk", "run", "cycle"].contains(w.cardKind) && cache[w.id] == nil {
            guard let track = store.outdoor.route(for: w.id), track.allPoints.count >= 2 else { cache[w.id] = .some(nil); continue }
            cache[w.id] = .some(store.app.routeEffort(route: route, sessionId: w.id, points: track.toRouteInputs()))
        }
        efforts[route.id] = cache
        return RouteBests(efforts: cache.values.compactMap { $0 })
    }

    /// The saved routes a workout completed, each with its bests.
    func completed(by sessionId: String, store: WorkoutStore) -> [(SavedRoute, RouteBests)] {
        routes.compactMap { r in
            let b = bests(r, store: store)
            return b.efforts.contains { $0.sessionId == sessionId } ? (r, b) : nil
        }
    }

    /// Strong vibration: works with the phone in a pocket, unlike light haptics.
    private func buzz(_ times: Int) {
        for i in 0..<times {
            DispatchQueue.main.asyncAfter(deadline: .now() + Double(i) * 0.6) {
                AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
            }
        }
    }

    private func notify(_ title: String, _ body: String) {
        guard UIApplication.shared.applicationState != .active else { return }
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: alertId, content: content, trigger: nil))
    }
}

func routeKm(_ m: Double) -> String { String(format: "%.2f km", m / 1000) }

func routeTime(_ seconds: Int64) -> String {
    let s = Int(seconds)
    return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
}

private func activityTitle(_ activity: String) -> String {
    switch activity { case "RUN": "Outdoor run"; case "CYCLE": "Outdoor cycle"; default: "Outdoor walk" }
}

/// During an outdoor workout: how you're doing on the route you're following.
struct FollowBanner: View {
    @ObservedObject var lib: SavedRouteLibrary
    var body: some View {
        if let route = lib.following {
            let st = lib.follow
            let off = st?.offRoute == true
            let text: String = {
                guard let st else { return "Following \(route.name) · head to the start" }
                if st.finished { return "Route complete! 🎉" }
                if st.offRoute { return String(format: "Off route · %.0f m away", st.distanceFromRouteM) }
                return "On route · \(routeKm(st.remainingM)) to go · \(st.percent)%"
            }()
            HStack(spacing: 8) {
                Image(systemName: off ? "exclamationmark.triangle.fill" : st?.finished == true ? "flag.checkered" : "point.topleft.down.to.point.bottomright.curvepath.fill")
                Text(text).font(.subheadline.weight(.semibold))
                Spacer(minLength: 0)
            }
            .foregroundStyle(off ? Color.black : Palette.text)
            .padding(.horizontal, 12).padding(.vertical, 10)
            .background(off ? Palette.gold : Palette.cardHighest, in: RoundedRectangle(cornerRadius: 12))
            .accessibilityElement(children: .combine)
        }
    }
}

/// On the outdoor workout cards: pick a saved route to follow (or none), and open the list.
struct FollowRoutePicker: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var lib: SavedRouteLibrary
    let activity: String
    var body: some View {
        let mine = lib.routes.filter { $0.activity == activity }
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                Chip(label: "No route", selected: lib.following == nil || lib.following?.activity != activity) { lib.choose(nil) }
                ForEach(mine, id: \.id) { r in
                    Chip(label: "\(r.name) · \(routeKm(r.meters))", selected: lib.following?.id == r.id) { lib.choose(r) }
                }
                Button(lib.routes.isEmpty ? "Routes" : "All routes") { store.screen = .savedRoutes }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Palette.mint)
                    .padding(.horizontal, 8)
            }
        }
    }
}

/// On a finished outdoor workout: "Save as route", and each saved route it completed with the time.
struct WorkoutRouteSection: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var lib: SavedRouteLibrary
    let sessionId: String
    let cardKind: String
    let title: String
    let track: OutdoorTracking.Route
    @State private var asking = false
    @State private var name = ""
    @State private var error: String?

    var body: some View {
        let results = lib.completed(by: sessionId, store: store)
        ForEach(results, id: \.0.id) { route, bests in
            if let mine = bests.efforts.first(where: { $0.sessionId == sessionId }) {
                let rank = bests.rankOf(e: mine)
                let tail = bests.efforts.count == 1 ? " · first time"
                    : rank == 1 ? " · 🏆 best time on this route"
                    : " · #\(rank) of \(bests.efforts.count) · \(routeTime(bests.behindBest(e: mine))) behind your best"
                VStack(alignment: .leading, spacing: 2) {
                    Text(route.name).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
                    Text(routeTime(mine.seconds) + tail).font(.body.bold()).foregroundStyle(Palette.mint)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(Palette.mintDeep, in: RoundedRectangle(cornerRadius: 14))
                .onTapGesture { store.screen = .savedRoute(route.id) }
            }
        }
        if let saved = lib.routes.first(where: { $0.sourceSessionId == sessionId }) {
            Button("Saved as “\(saved.name)”") { store.screen = .savedRoute(saved.id) }
                .buttonStyle(OutlineButton())
        } else {
            Button("Save as route") {
                name = title.replacingOccurrences(of: "Outdoor ", with: "").capitalized + " route"
                error = nil
                asking = true
            }
            .buttonStyle(FilledButton())
            .alert("Save as route", isPresented: $asking) {
                TextField("Name", text: $name)
                Button("Save") {
                    if lib.save(store.app, sessionId: sessionId, cardKind: cardKind, name: name, track: track) == nil {
                        error = "This route is too short to save (it needs at least 200 m of GPS)."
                    }
                }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("Follow it on another walk, and REPULSE times you every time you complete it.")
            }
            if let error { Hint(error) }
        }
    }
}

/// Every saved route with its best time; tap one for its map and times.
struct SavedRoutesScreen: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var lib: SavedRouteLibrary
    var body: some View {
        ScreenScaffold(title: "Routes") {
            if lib.routes.isEmpty {
                Hint("No saved routes yet. After an outdoor walk, run or ride, open it in Progress and tap “Save as route”. Then pick it before your next one to follow it on the map.")
            }
            ForEach(lib.routes.sorted { $0.createdAtMs > $1.createdAtMs }, id: \.id) { r in
                let best = lib.bests(r, store: store)
                Button { store.screen = .savedRoute(r.id) } label: {
                    Panel {
                        Text(r.name).font(.headline).foregroundStyle(Palette.text)
                        Text("\(activityTitle(r.activity)) · \(routeKm(r.meters))" + (r.isLoop ? " · loop" : "")
                             + (best.best.map { " · best \(routeTime($0.seconds)) (\(best.efforts.count)×)" } ?? ""))
                            .font(.subheadline).foregroundStyle(Palette.muted)
                    }
                }
                .buttonStyle(.plain)
            }
        }
    }
}

/// One route: its map, your times on it, and a button to go do it now.
struct SavedRouteScreen: View {
    @EnvironmentObject var store: WorkoutStore
    @ObservedObject var lib: SavedRouteLibrary
    let id: String
    @State private var renaming = false
    @State private var deleting = false
    @State private var name = ""

    var body: some View {
        if let route = lib.routes.first(where: { $0.id == id }) {
            let bests = lib.bests(route, store: store)
            let kind = route.activity.lowercased()
            ScreenScaffold(title: route.name, onBack: { store.screen = .savedRoutes }) {
                Panel {
                    Text("\(activityTitle(route.activity)) · \(routeKm(route.meters))" + (route.isLoop ? " · loop" : ""))
                        .foregroundStyle(Palette.text)
                    StravaRouteMap(route: OutdoorTracking.Route(), showKmPins: false, height: 300, planned: route)
                    Button(activityTitle(route.activity).replacingOccurrences(of: "Outdoor ", with: "Start ") + " on this route") {
                        lib.choose(route)
                        store.startAfterCountdown(activityTitle(route.activity), kind == "run" ? .run : kind == "cycle" ? .cycle : .walk) {
                            store.startOutdoor(kind)
                        }
                    }
                    .buttonStyle(FilledButton())
                    .disabled(store.live != nil)
                }
                Panel {
                    Eyebrow("Your times", accent: true)
                    if bests.efforts.isEmpty {
                        Hint("No completed efforts yet. Walk the whole route, start to finish, and your time shows up here.")
                    }
                    ForEach(Array(bests.ranked.enumerated()), id: \.element.sessionId) { i, e in
                        Button { store.screen = .session(e.sessionId) } label: {
                            HStack {
                                Text(i == 0 ? "🏆" : "#\(i + 1)").frame(width: 36, alignment: .leading)
                                Text(Date(timeIntervalSince1970: Double(e.startedAtMs) / 1000).formatted(date: .abbreviated, time: .omitted))
                                Spacer()
                                Text(routeTime(e.seconds)).bold()
                            }
                            .foregroundStyle(Palette.text)
                            .padding(.vertical, 6)
                        }
                        .buttonStyle(.plain)
                    }
                }
                HStack(spacing: 8) {
                    Button("Rename") { name = route.name; renaming = true }.buttonStyle(OutlineButton())
                    Button("Delete route") { deleting = true }.buttonStyle(OutlineButton())
                }
            }
            .alert("Rename route", isPresented: $renaming) {
                TextField("Name", text: $name)
                Button("Save") { lib.rename(route.id, name) }
                Button("Cancel", role: .cancel) {}
            }
            .confirmationDialog("Delete “\(route.name)”?", isPresented: $deleting, titleVisibility: .visible) {
                Button("Delete route", role: .destructive) { lib.delete(route.id); store.screen = .savedRoutes }
            } message: {
                Text("The route is removed. Your workouts and their GPS trails stay.")
            }
        } else {
            ScreenScaffold(title: "Route", onBack: { store.screen = .savedRoutes }) {
                Hint("This route was deleted.")
            }
        }
    }
}
