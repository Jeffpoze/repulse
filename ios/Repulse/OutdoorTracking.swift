import CoreLocation
import CoreMotion
import MapKit
import RepulseCore
import SwiftUI
import UserNotifications

@MainActor
final class OutdoorTracking: NSObject, ObservableObject, CLLocationManagerDelegate {
    struct Point: Codable, Equatable {
        let latitude: Double
        let longitude: Double
        var epochMs: Int64?
        var accuracyM: Float?
        var altitudeM: Double?

        var coordinate: CLLocationCoordinate2D {
            CLLocationCoordinate2D(latitude: latitude, longitude: longitude)
        }

        func toCLLocation() -> CLLocation {
            let date = epochMs.map { Date(timeIntervalSince1970: Double($0) / 1000) } ?? Date()
            return CLLocation(
                coordinate: coordinate,
                altitude: altitudeM ?? 0,
                horizontalAccuracy: Double(accuracyM ?? 5),
                verticalAccuracy: altitudeM != nil ? 5 : -1,
                timestamp: date
            )
        }
    }

    struct Route: Codable, Equatable {
        var segments: [[Point]] = []
        var meters: Double = 0
        var steps: Int = 0

        var allPoints: [Point] { segments.flatMap { $0 } }

        func toRouteInputs() -> [RoutePointInput] {
            var fallbackMs: Int64 = Int64(Date.now.timeIntervalSince1970 * 1000) - Int64(allPoints.count * 2000)
            return allPoints.map { p in
                let ts = p.epochMs ?? { fallbackMs += 2000; return fallbackMs }()
                return RoutePointInput(
                    epochMs: ts,
                    latitude: p.latitude,
                    longitude: p.longitude,
                    accuracyM: p.accuracyM ?? 5,
                    altitudeM: p.altitudeM ?? -9999
                )
            }
        }

        /// Computes 1-km milestone coordinates along the recorded trail for Strava-style map pins.
        func kilometerMarkers() -> [(km: Int, coordinate: CLLocationCoordinate2D)] {
            var markers: [(Int, CLLocationCoordinate2D)] = []
            var total = 0.0
            var nextKm = 1
            for seg in segments where seg.count >= 2 {
                for i in 1..<seg.count {
                    let a = CLLocation(latitude: seg[i - 1].latitude, longitude: seg[i - 1].longitude)
                    let b = CLLocation(latitude: seg[i].latitude, longitude: seg[i].longitude)
                    let d = b.distance(from: a)
                    guard d > 0 else { continue }
                    while total + d >= Double(nextKm) * 1000.0 {
                        let frac = (Double(nextKm) * 1000.0 - total) / d
                        let lat = seg[i - 1].latitude + (seg[i].latitude - seg[i - 1].latitude) * frac
                        let lon = seg[i - 1].longitude + (seg[i].longitude - seg[i - 1].longitude) * frac
                        markers.append((nextKm, CLLocationCoordinate2D(latitude: lat, longitude: lon)))
                        nextKm += 1
                    }
                    total += d
                }
            }
            return markers
        }

        /// Computes a padded bounding region so the full trail frames cleanly on Apple Maps.
        func boundingRegion() -> MKCoordinateRegion? {
            let pts = allPoints
            guard !pts.isEmpty else { return nil }
            let lats = pts.map(\.latitude)
            let lons = pts.map(\.longitude)
            guard let minLat = lats.min(), let maxLat = lats.max(),
                  let minLon = lons.min(), let maxLon = lons.max() else { return nil }
            let center = CLLocationCoordinate2D(latitude: (minLat + maxLat) / 2, longitude: (minLon + maxLon) / 2)
            let span = MKCoordinateSpan(
                latitudeDelta: max(0.003, (maxLat - minLat) * 1.45),
                longitudeDelta: max(0.003, (maxLon - minLon) * 1.45)
            )
            return MKCoordinateRegion(center: center, span: span)
        }
    }

    @Published private(set) var liveRoute = Route()
    @Published private(set) var permission: CLAuthorizationStatus = .notDetermined
    @Published private(set) var saveFailed = false
    @Published private(set) var lastFixDate: Date?
    @Published private(set) var lastFixCoordinate: CLLocationCoordinate2D?
    @Published private(set) var liveSteps: Int = 0

    var onRouteUpdated: (() -> Void)?

    private let manager = CLLocationManager()
    private let pedometer = CMPedometer()
    private var sessionId: String?
    private var tracking = false
    private var isWalk = false
    private var last: CLLocation?
    private var maxSpeed = 3.5
    private var outliers = 0
    private var accumulatedSteps = 0
    private var segmentSteps = 0
    private var pedometerActive = false

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        manager.distanceFilter = 3
        manager.activityType = .fitness
        manager.pausesLocationUpdatesAutomatically = false
        permission = manager.authorizationStatus
    }

    var gpsStatusLabel: String {
        if !tracking && sessionId != nil { return "Paused" }
        if permission == .denied || permission == .restricted { return "Location off" }
        if let d = lastFixDate, abs(d.timeIntervalSinceNow) <= 30 { return "GPS connected" }
        return "Acquiring GPS"
    }

    var shareLocationURL: URL? {
        guard let d = lastFixDate, abs(d.timeIntervalSinceNow) <= 30, let c = lastFixCoordinate else { return nil }
        return URL(string: String(format: "https://www.google.com/maps/search/?api=1&query=%.6f%%2C%.6f", c.latitude, c.longitude))
    }

    func maxSpeed(for cardKind: String) -> Double {
        switch cardKind {
        case "walk": 3.5
        case "run": 9.0
        case "cycle": 25.0
        default: 25.0
        }
    }

    func update(_ workout: LiveState?) {
        let speed: Double
        switch workout?.cardKind {
        case "walk": speed = 3.5
        case "run": speed = 9.0
        case "cycle": speed = 25.0
        default:
            stop()
            sessionId = nil
            liveRoute = Route()
            liveSteps = 0
            accumulatedSteps = 0
            segmentSteps = 0
            return
        }
        guard let workout else { return }
        isWalk = workout.cardKind == "walk"
        if sessionId != workout.sessionId {
            stop()
            saveFailed = false
            sessionId = workout.sessionId
            liveRoute = route(for: workout.sessionId) ?? Route()
            accumulatedSteps = liveRoute.steps
            segmentSteps = 0
            liveSteps = accumulatedSteps
        }
        maxSpeed = speed
        let shouldTrack = !workout.paused
        if shouldTrack != tracking {
            tracking = shouldTrack
            if tracking {
                startIfAuthorized()
                startPedometerIfWalk()
            } else {
                pauseTracking()
            }
        }
    }

    func requestPermission() {
        if permission == .notDetermined {
            manager.requestWhenInUseAuthorization()
        } else if permission == .authorizedWhenInUse {
            manager.requestAlwaysAuthorization()
        }
    }

    private func startIfAuthorized() {
        guard tracking, permission == .authorizedWhenInUse || permission == .authorizedAlways else { return }
        manager.pausesLocationUpdatesAutomatically = false
        manager.allowsBackgroundLocationUpdates = true
        manager.showsBackgroundLocationIndicator = true
        manager.startUpdatingLocation()
    }

    private func startPedometerIfWalk() {
        guard tracking, isWalk, CMPedometer.isStepCountingAvailable(), !pedometerActive else { return }
        pedometerActive = true
        segmentSteps = 0
        pedometer.startUpdates(from: .now) { [weak self] data, _ in
            guard let steps = data?.numberOfSteps.intValue else { return }
            Task { @MainActor [weak self] in
                guard let self, self.tracking else { return }
                self.segmentSteps = steps
                self.liveSteps = self.accumulatedSteps + steps
                self.liveRoute.steps = self.liveSteps
            }
        }
    }

    private func pauseTracking() {
        manager.stopUpdatingLocation()
        if pedometerActive {
            pedometer.stopUpdates()
            pedometerActive = false
            accumulatedSteps += segmentSteps
            segmentSteps = 0
            liveSteps = accumulatedSteps
        }
        last = nil
        outliers = 0
    }

    private func stop() {
        tracking = false
        pauseTracking()
        manager.allowsBackgroundLocationUpdates = false
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        permission = manager.authorizationStatus
        if permission == .authorizedWhenInUse && tracking {
            manager.requestAlwaysAuthorization()
        }
        startIfAuthorized()
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard tracking, let id = sessionId else { return }
        var route = liveRoute
        var changed = false
        for fix in locations {
            guard (0...25).contains(fix.horizontalAccuracy), abs(fix.timestamp.timeIntervalSinceNow) <= 15,
                  CLLocationCoordinate2DIsValid(fix.coordinate) else { continue }
            lastFixDate = fix.timestamp
            lastFixCoordinate = fix.coordinate
            let alt: Double? = fix.verticalAccuracy >= 0 && fix.verticalAccuracy <= 30 ? fix.altitude : nil
            let point = Point(
                latitude: fix.coordinate.latitude,
                longitude: fix.coordinate.longitude,
                epochMs: Int64(fix.timestamp.timeIntervalSince1970 * 1000),
                accuracyM: Float(fix.horizontalAccuracy),
                altitudeM: alt
            )
            if let previous = last, fix.timestamp.timeIntervalSince(previous.timestamp) <= 30 {
                let seconds = fix.timestamp.timeIntervalSince(previous.timestamp)
                guard seconds > 0 else { continue }
                let distance = fix.distance(from: previous)
                if distance / seconds > maxSpeed {
                    outliers += 1
                    guard outliers >= 3 else { continue }
                    route.segments.append([point])
                } else {
                    outliers = 0
                    guard distance >= max(3.5, min(previous.horizontalAccuracy, fix.horizontalAccuracy) / 2) else { continue }
                    route.meters += distance
                    route.segments[route.segments.count - 1].append(point)
                }
            } else {
                route.segments.append([point])
            }
            outliers = 0
            last = fix
            changed = true
        }
        guard changed else { return }
        route.steps = liveSteps
        liveRoute = route
        saveRoute(route, for: id)
        onRouteUpdated?()
    }

    func saveRoute(_ route: Route, for id: String) {
        do {
            let url = routeURL(id)
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try JSONEncoder().encode(route).write(to: url, options: .atomic)
            saveFailed = false
        } catch {
            saveFailed = true
        }
    }

    func deleteRoute(for id: String) {
        try? FileManager.default.removeItem(at: routeURL(id))
    }

    func route(for id: String) -> Route? {
        try? savedRoute(for: id)
    }

    func savedRoute(for id: String) throws -> Route? {
        if id == sessionId, !liveRoute.segments.isEmpty { return liveRoute }
        do {
            let data = try Data(contentsOf: routeURL(id))
            return try JSONDecoder().decode(Route.self, from: data)
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile {
            return nil
        }
    }

    private func routeURL(_ id: String) -> URL {
        let name = Data(id.utf8).map { String(format: "%02x", $0) }.joined()
        return URL.documentsDirectory.appending(path: "WorkoutRoutes").appending(path: name + ".json")
    }
}

/// Walk detection reminders (iOS equivalent of Android's WalkPrompts.kt using CMMotionActivityManager).
@MainActor
final class WalkReminders: ObservableObject {
    @Published private(set) var enabled: Bool {
        didSet { UserDefaults.standard.set(enabled, forKey: "repulse.walkReminders") }
    }
    @Published private(set) var status: String = ""
    private let activityManager = CMMotionActivityManager()
    private var lastPromptDate: Date = .distantPast

    init() {
        enabled = UserDefaults.standard.bool(forKey: "repulse.walkReminders")
        if enabled { startMonitoring() }
    }

    func toggle() {
        if enabled {
            activityManager.stopActivityUpdates()
            enabled = false
            status = ""
        } else {
            guard CMMotionActivityManager.isActivityAvailable() else {
                status = "Motion activity isn't available on this device."
                return
            }
            enabled = true
            startMonitoring()
        }
    }

    private func startMonitoring() {
        guard CMMotionActivityManager.isActivityAvailable() else { return }
        activityManager.startActivityUpdates(to: .main) { [weak self] activity in
            guard let self, let activity, activity.walking, activity.confidence != .low else { return }
            let now = Date.now
            guard now.timeIntervalSince(self.lastPromptDate) >= 900 else { return }
            Task { @MainActor in
                guard WorkoutStore.shared.live == nil && WorkoutStore.shared.mirroredWatch == nil else { return }
                self.lastPromptDate = now
                let content = UNMutableNotificationContent()
                content.title = "Out for a walk?"
                content.body = "Open REPULSE to track your distance, pace and route."
                content.sound = .default
                let req = UNNotificationRequest(identifier: "repulse.walkPrompt", content: content, trigger: nil)
                try? await UNUserNotificationCenter.current().add(req)
            }
        }
    }
}

// MARK: - Strava-Style MapKit Components

private enum RouteMapTheme: String, CaseIterable {
    case standard = "Map"
    case hybrid = "Satellite"

    var mapStyle: MapStyle {
        switch self {
        case .standard: .standard(elevation: .realistic, emphasis: .muted)
        case .hybrid: .hybrid(elevation: .realistic)
        }
    }
}

/// Interactive Strava-style route map with glowing polyline, Start/Finish pins, km split pins,
/// live pulsing position dot, and Standard / Satellite toggle.
struct StravaRouteMap: View {
    let route: OutdoorTracking.Route
    var liveCoordinate: CLLocationCoordinate2D? = nil
    var showKmPins: Bool = true
    var followUser: Bool = false
    var height: CGFloat = 280
    var onExpand: (() -> Void)? = nil

    @State private var theme: RouteMapTheme = .standard
    @State private var camera: MapCameraPosition = .automatic

    private var allPoints: [OutdoorTracking.Point] { route.allPoints }
    private var kmMarkers: [(km: Int, coordinate: CLLocationCoordinate2D)] {
        showKmPins ? route.kilometerMarkers() : []
    }

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Map(position: $camera) {
                if followUser {
                    UserAnnotation()
                }
                // Dark outer glow + bright REPULSE mint trail polyline (Strava-style readability on maps & satellite)
                ForEach(Array(route.segments.enumerated()), id: \.offset) { _, segment in
                    if segment.count > 1 {
                        let coords = segment.map(\.coordinate)
                        MapPolyline(coordinates: coords)
                            .stroke(.black.opacity(0.65), style: StrokeStyle(lineWidth: 9, lineCap: .round, lineJoin: .round))
                        MapPolyline(coordinates: coords)
                            .stroke(Palette.mint, style: StrokeStyle(lineWidth: 5, lineCap: .round, lineJoin: .round))
                    }
                }
                // Start pin
                if let first = allPoints.first {
                    Annotation("Start", coordinate: first.coordinate) {
                        ZStack {
                            Circle().fill(.white).frame(width: 18, height: 18)
                            Circle().fill(Palette.mint).frame(width: 12, height: 12)
                        }
                        .shadow(color: .black.opacity(0.5), radius: 3)
                    }
                }
                // Kilometer milestone pins
                ForEach(kmMarkers, id: \.km) { marker in
                    Annotation("\(marker.km) km", coordinate: marker.coordinate) {
                        Text("\(marker.km)")
                            .font(.system(size: 10, weight: .black, design: .rounded))
                            .foregroundStyle(.black)
                            .frame(width: 22, height: 22)
                            .background(.white, in: Circle())
                            .overlay(Circle().stroke(Palette.mint, lineWidth: 2))
                            .shadow(color: .black.opacity(0.45), radius: 2)
                    }
                }
                // Live position beacon OR Finish flag
                if let liveCoord = liveCoordinate ?? (followUser ? allPoints.last?.coordinate : nil) {
                    Annotation("Now", coordinate: liveCoord) {
                        ZStack {
                            Circle().fill(Palette.mint.opacity(0.28)).frame(width: 30, height: 30)
                            Circle().fill(.white).frame(width: 16, height: 16)
                            Circle().fill(Palette.mint).frame(width: 10, height: 10)
                        }
                    }
                } else if allPoints.count >= 2, let last = allPoints.last {
                    Annotation("Finish", coordinate: last.coordinate) {
                        Image(systemName: "flag.checkered")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: 26, height: 26)
                            .background(Palette.coral, in: Circle())
                            .overlay(Circle().stroke(.white, lineWidth: 2))
                            .shadow(color: .black.opacity(0.5), radius: 3)
                    }
                }
            }
            .mapStyle(theme.mapStyle)
            .mapControls {
                MapCompass()
                MapScaleView()
            }
            .frame(height: height)
            .clipShape(RoundedRectangle(cornerRadius: 20))
            .overlay(RoundedRectangle(cornerRadius: 20).stroke(Palette.outlineVariant, lineWidth: 1))
            .onAppear { resetCamera() }
            .onChange(of: allPoints.count) { _, _ in
                if followUser { recenterLive() }
            }

            // Floating Map / Satellite + Recenter + Expand controls
            VStack(spacing: 8) {
                Button {
                    theme = (theme == .standard) ? .hybrid : .standard
                } label: {
                    Image(systemName: theme == .standard ? "globe.americas.fill" : "map.fill")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(.white)
                        .frame(width: 36, height: 36)
                        .background(.black.opacity(0.72), in: Circle())
                        .overlay(Circle().stroke(Color.white.opacity(0.2), lineWidth: 1))
                }
                .accessibilityLabel("Switch map style")

                Button {
                    if followUser { recenterLive() } else { resetCamera() }
                } label: {
                    Image(systemName: followUser ? "location.fill" : "scope")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(Palette.mint)
                        .frame(width: 36, height: 36)
                        .background(.black.opacity(0.72), in: Circle())
                        .overlay(Circle().stroke(Color.white.opacity(0.2), lineWidth: 1))
                }
                .accessibilityLabel("Recenter map")

                if let onExpand {
                    Button(action: onExpand) {
                        Image(systemName: "arrow.up.left.and.arrow.down.right")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: 36, height: 36)
                            .background(.black.opacity(0.72), in: Circle())
                            .overlay(Circle().stroke(Color.white.opacity(0.2), lineWidth: 1))
                    }
                    .accessibilityLabel("Expand map")
                }
            }
            .padding(10)
        }
    }

    private func resetCamera() {
        if followUser {
            recenterLive()
        } else if let region = route.boundingRegion() {
            camera = .region(region)
        } else {
            camera = .automatic
        }
    }

    private func recenterLive() {
        if let c = liveCoordinate ?? allPoints.last?.coordinate {
            camera = .region(MKCoordinateRegion(center: c, span: MKCoordinateSpan(latitudeDelta: 0.005, longitudeDelta: 0.005)))
        } else {
            camera = .userLocation(fallback: .automatic)
        }
    }
}

/// Full-screen interactive Strava-style trail map sheet.
struct FullScreenRouteMapSheet: View {
    let title: String
    let route: OutdoorTracking.Route
    var liveCoordinate: CLLocationCoordinate2D? = nil
    var followUser: Bool = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            GeometryReader { geo in
                StravaRouteMap(
                    route: route,
                    liveCoordinate: liveCoordinate,
                    showKmPins: true,
                    followUser: followUser,
                    height: geo.size.height
                )
                .ignoresSafeArea(edges: .bottom)
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }.foregroundStyle(Palette.mint)
                }
            }
            .background(Palette.background)
        }
    }
}

/// Session detail route map + Strava-style pace split bars + moving time, pace, climb, and GPX export.
struct OutdoorRouteDetailCard: View {
    let title: String
    let cardKind: String
    let route: OutdoorTracking.Route
    @EnvironmentObject var store: WorkoutStore
    @State private var expandedMap = false

    var body: some View {
        let inputs = route.toRouteInputs()
        let maxSpd = store.outdoor.maxSpeed(for: cardKind)
        let summary = store.app.routeSummary(points: inputs, maxMetersPerSecond: maxSpd)

        Panel {
            HStack {
                Eyebrow("GPS Trail & Map", accent: true)
                Spacer()
                if route.meters > 0 {
                    Text(String(format: "%.2f km", route.meters / 1000))
                        .font(.caption.weight(.bold).monospacedDigit())
                        .foregroundStyle(Palette.mint)
                }
            }
            if route.allPoints.count >= 2 {
                StravaRouteMap(route: route, showKmPins: true, followUser: false, height: 270) {
                    expandedMap = true
                }
                .accessibilityLabel("GPS workout route map")
            }
            HStack(spacing: 8) {
                StatTile(value: summary.movingTimeText, label: "Moving time")
                StatTile(value: summary.movingPaceText, unit: "/km", label: "Moving pace")
                if summary.elevationGainM >= 0 {
                    StatTile(value: "\(summary.elevationGainM)", unit: "m", label: "Climb")
                }
            }
            if !summary.splits.isEmpty {
                Eyebrow("Kilometer splits")
                let secValues = summary.splits.map { parsePaceSeconds($0.paceText) }
                let fastest = secValues.filter { $0 > 0 }.min() ?? 1
                VStack(spacing: 8) {
                    ForEach(summary.splits, id: \.index) { split in
                        let sec = parsePaceSeconds(split.paceText)
                        let isBest = sec > 0 && abs(sec - fastest) < 0.5 && summary.splits.count > 1
                        let ratio = sec > 0 ? max(0.28, min(1.0, fastest / sec)) : 0.5
                        HStack(spacing: 10) {
                            Text(split.label)
                                .font(.caption.weight(.bold).monospacedDigit())
                                .foregroundStyle(Palette.muted)
                                .frame(width: 44, alignment: .leading)
                            GeometryReader { geo in
                                RoundedRectangle(cornerRadius: 6)
                                    .fill(isBest ? Palette.lime : Palette.mint.opacity(0.75))
                                    .frame(width: max(24, geo.size.width * ratio), height: 14)
                                    .frame(maxHeight: .infinity, alignment: .center)
                            }
                            .frame(height: 18)
                            Text(split.paceText)
                                .font(.caption.weight(.bold).monospacedDigit())
                                .foregroundStyle(isBest ? Palette.lime : Palette.text)
                                .frame(width: 72, alignment: .trailing)
                        }
                    }
                }
                .padding(.vertical, 4)
            }
            if route.allPoints.count >= 2 {
                let gpx = store.app.exportRouteGpx(name: title, points: inputs)
                ShareLink(item: GpxDocument(text: gpx, filename: "repulse-\(Int(Date.now.timeIntervalSince1970)).gpx"), preview: SharePreview("\(title).gpx")) {
                    Label("Export GPX", systemImage: "square.and.arrow.up")
                }
                .buttonStyle(OutlineButton())
            }
        }
        .sheet(isPresented: $expandedMap) {
            FullScreenRouteMapSheet(title: title, route: route, followUser: false)
        }
    }
}

struct GpxDocument: Transferable {
    let text: String
    let filename: String
    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .xml) { doc in
            Data(doc.text.utf8)
        }
        .suggestedFileName { $0.filename }
    }
}

/// Live Strava-style MapKit view used for both iPhone GPS workouts and live mirrored Apple Watch GPS workouts.
struct LiveOutdoorRouteView: View {
    @ObservedObject var tracker: OutdoorTracking
    @EnvironmentObject var store: WorkoutStore
    let cardKind: String
    var overrideRoute: OutdoorTracking.Route? = nil
    var overrideStatus: String? = nil
    var overrideElevationM: Int? = nil

    @State private var expandedMap = false

    var body: some View {
        let route = overrideRoute ?? tracker.liveRoute
        let inputs = route.toRouteInputs()
        let summary = inputs.count >= 2 ? store.app.routeSummary(points: inputs, maxMetersPerSecond: tracker.maxSpeed(for: cardKind)) : nil
        let climb = overrideElevationM ?? Int(summary?.elevationGainM ?? 0)
        let gpsLabel = overrideStatus ?? tracker.gpsStatusLabel
        let gpsOk = gpsLabel.contains("connected") || gpsLabel.contains("Watch GPS")

        VStack(alignment: .leading, spacing: 12) {
            Panel {
                HStack {
                    HStack(spacing: 6) {
                        LiveDot(color: gpsOk ? Palette.mint : Palette.gold)
                        Eyebrow(gpsLabel, accent: gpsOk)
                    }
                    Spacer()
                    if climb > 0 {
                        Text("↑ \(climb) m")
                            .font(.caption.weight(.bold).monospacedDigit())
                            .foregroundStyle(Palette.mint)
                    }
                    if route.meters > 0 {
                        Text(String(format: "%.2f km", route.meters / 1000))
                            .font(.caption.weight(.bold).monospacedDigit())
                            .foregroundStyle(Palette.text)
                    }
                }

                StravaRouteMap(
                    route: route,
                    liveCoordinate: overrideRoute != nil ? route.allPoints.last?.coordinate : tracker.lastFixCoordinate,
                    showKmPins: true,
                    followUser: true,
                    height: 280
                ) {
                    expandedMap = true
                }
                .accessibilityLabel("Live GPS trail map")

                if let summary, route.allPoints.count >= 2 {
                    HStack(spacing: 8) {
                        StatTile(value: summary.movingPaceText, unit: "/km", label: "Moving pace")
                        StatTile(value: summary.movingTimeText, label: "Moving time")
                        StatTile(value: "\(max(0, climb))", unit: "m", label: "Climb")
                    }
                }

                if overrideRoute == nil {
                    if tracker.permission == .notDetermined {
                        Button("Enable GPS & background tracking") { tracker.requestPermission() }
                            .buttonStyle(FilledButton())
                    } else if tracker.permission == .authorizedWhenInUse {
                        Button("Allow Always location for locked-screen GPS") { tracker.requestPermission() }
                            .buttonStyle(OutlineButton())
                    } else if tracker.permission == .denied || tracker.permission == .restricted {
                        Hint("Allow location in Settings to record your GPS trail.")
                    } else if route.segments.isEmpty {
                        Hint("Acquiring GPS signal — your live trail will draw right on the map.")
                    }
                    if let url = tracker.shareLocationURL {
                        ShareLink(item: url) {
                            Label("Share live location", systemImage: "location.fill")
                        }
                        .foregroundStyle(Palette.mint)
                    }
                    if tracker.saveFailed { Hint("The route could not be saved to this phone.") }
                } else if route.allPoints.isEmpty {
                    Hint("Streaming GPS trail from Apple Watch Ultra 2…")
                }
            }
        }
        .sheet(isPresented: $expandedMap) {
            FullScreenRouteMapSheet(
                title: "Live Route",
                route: route,
                liveCoordinate: overrideRoute != nil ? route.allPoints.last?.coordinate : tracker.lastFixCoordinate,
                followUser: true
            )
        }
    }
}

/// Parses formatted pace strings such as `"5:12 /km"` or `"5:12"` into seconds per km for split bars.
private func parsePaceSeconds(_ text: String) -> Double {
    let token = text.split(separator: " ").first.map(String.init) ?? text
    let parts = token.split(separator: ":").compactMap { Double($0) }
    guard parts.count == 2 else { return 0 }
    return parts[0] * 60 + parts[1]
}
