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
    /// Every good GPS fix of the active workout (for following a saved route).
    var onFix: ((String, Point) -> Void)?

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
            onFix?(id, point)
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

/// Interactive Strava-style route map: your trail, the saved route you're following, Start/Finish
/// and km pins, a live position dot, Map / Satellite, and an OpenStreetMap trails layer.
struct StravaRouteMap: View {
    let route: OutdoorTracking.Route
    var liveCoordinate: CLLocationCoordinate2D? = nil
    var showKmPins: Bool = true
    var followUser: Bool = false
    var height: CGFloat = 280
    var planned: SavedRoute? = nil
    var onExpand: (() -> Void)? = nil

    @State private var theme: RouteMapTheme = .standard
    @State private var recenter = 0
    @AppStorage("repulse.trails") private var trails = true

    private var allPoints: [OutdoorTracking.Point] { route.allPoints }

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ZStack(alignment: .topTrailing) {
                TrailMapView(
                    segments: route.segments.map { $0.map(\.coordinate) },
                    planned: planned?.points.map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) } ?? [],
                    kmPins: showKmPins ? route.kilometerMarkers().map { ($0.km, $0.coordinate) } : [],
                    live: liveCoordinate ?? (followUser ? allPoints.last?.coordinate : nil),
                    follow: followUser,
                    trails: trails,
                    satellite: theme == .hybrid,
                    recenter: recenter
                )
                .frame(height: height)
                .clipShape(RoundedRectangle(cornerRadius: 20))
                .overlay(RoundedRectangle(cornerRadius: 20).stroke(Palette.outlineVariant, lineWidth: 1))

                VStack(spacing: 8) {
                    mapButton(theme == .standard ? "globe.americas.fill" : "map.fill", .white, "Switch map style") {
                        theme = (theme == .standard) ? .hybrid : .standard
                    }
                    mapButton("figure.hiking", trails ? Palette.mint : .white, trails ? "Hide trails" : "Show trails") {
                        trails.toggle()
                    }
                    mapButton(followUser ? "location.fill" : "scope", Palette.mint, "Recenter map") { recenter += 1 }
                    if let onExpand {
                        mapButton("arrow.up.left.and.arrow.down.right", .white, "Expand map", action: onExpand)
                    }
                }
                .padding(10)
            }
            if trails {
                Text(TrailMapView.credit)
                    .font(.caption2)
                    .foregroundStyle(Palette.muted)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
        }
    }

    private func mapButton(_ symbol: String, _ color: Color, _ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.system(size: 14, weight: .bold))
                .foregroundStyle(color)
                .frame(width: 36, height: 36)
                .background(.black.opacity(0.72), in: Circle())
                .overlay(Circle().stroke(Color.white.opacity(0.2), lineWidth: 1))
        }
        .accessibilityLabel(label)
    }
}

/// MKMapView, because SwiftUI's Map can't show a tile layer (the Waymarked Trails hiking routes).
struct TrailMapView: UIViewRepresentable {
    static let tiles = "https://tile.waymarkedtrails.org/hiking/{z}/{x}/{y}.png"
    static let credit = "Trails © waymarkedtrails.org · map data © OpenStreetMap contributors"

    let segments: [[CLLocationCoordinate2D]]
    let planned: [CLLocationCoordinate2D]
    let kmPins: [(Int, CLLocationCoordinate2D)]
    let live: CLLocationCoordinate2D?
    let follow: Bool
    let trails: Bool
    let satellite: Bool
    let recenter: Int

    func makeCoordinator() -> Coordinator { Coordinator() }

    /// Tells the coordinator when the map gets its size, so the first camera move can wait for it.
    final class SizedMapView: MKMapView {
        var onLayout: (() -> Void)?
        override func layoutSubviews() {
            super.layoutSubviews()
            onLayout?()
        }
    }

    func makeUIView(context: Context) -> MKMapView {
        let map = SizedMapView()
        map.onLayout = { [weak coordinator = context.coordinator] in coordinator?.runPendingPlacement() }
        map.delegate = context.coordinator
        map.showsCompass = true
        map.showsScale = true
        map.pointOfInterestFilter = .excludingAll
        return map
    }

    func updateUIView(_ map: MKMapView, context: Context) {
        let c = context.coordinator
        map.mapType = satellite ? .hybrid : .standard

        // The trails layer is added once (re-adding it on every fix makes it flicker).
        if trails, c.tiles == nil {
            let tiles = MKTileOverlay(urlTemplate: Self.tiles)
            tiles.canReplaceMapContent = false
            tiles.maximumZ = 18
            map.insertOverlay(tiles, at: 0, level: .aboveRoads)
            c.tiles = tiles
        } else if !trails, let tiles = c.tiles {
            map.removeOverlay(tiles)
            c.tiles = nil
        }
        let shape = "\(segments.map(\.count))|\(planned.count)|\(planned.first?.latitude ?? 0)"
        if shape != c.shape {
            c.shape = shape
            map.removeOverlays(map.overlays.filter { $0 is Line })
            if planned.count > 1 {
                map.addOverlay(Line(planned, .plannedEdge), level: .aboveRoads)
                map.addOverlay(Line(planned, .planned), level: .aboveRoads)
            }
            for seg in segments where seg.count > 1 {
                map.addOverlay(Line(seg, .trackEdge), level: .aboveRoads)
                map.addOverlay(Line(seg, .track), level: .aboveRoads)
            }
        }

        var pins: [Pin] = []
        if let first = segments.first(where: { !$0.isEmpty })?.first { pins.append(Pin(first, .start)) }
        for (km, at) in kmPins { pins.append(Pin(at, .km(km))) }
        if let live { pins.append(Pin(live, .now)) }
        else if let last = segments.last(where: { !$0.isEmpty })?.last, segments.joined().count >= 2 { pins.append(Pin(last, .finish)) }
        let pinKey = pins.map(\.key).joined(separator: ";")
        if pinKey != c.pinKey {
            c.pinKey = pinKey
            map.removeAnnotations(map.annotations)
            map.addAnnotations(pins)
        }

        let all = Array(segments.joined()) + planned
        if map.bounds.width < 1 || map.bounds.height < 1 {
            // Not laid out yet: a camera move now would land in the wrong place.
            c.pending = { [weak map] in if let map { self.updateUIView(map, context: context) } }
            c.lastLive = live
            return
        }
        if c.recenter != recenter || !c.placed {
            let first = !c.placed
            c.recenter = recenter
            c.placed = true
            c.userMoved = false
            if follow, let live {
                map.setRegion(MKCoordinateRegion(center: live, latitudinalMeters: 400, longitudinalMeters: 400), animated: !first)
            } else if follow, all.isEmpty {
                map.setUserTrackingMode(.follow, animated: false)
            } else if !all.isEmpty {
                fit(map, all, animated: !first)
            } else {
                c.placed = false
            }
        } else if follow, let live, !c.userMoved,
                  c.lastLive.map({ $0.latitude != live.latitude || $0.longitude != live.longitude }) ?? true {
            map.setCenter(live, animated: true)
        }
        c.lastLive = live
    }

    private func fit(_ map: MKMapView, _ coords: [CLLocationCoordinate2D], animated: Bool) {
        var rect = MKMapRect.null
        for p in coords {
            let mp = MKMapPoint(p)
            rect = rect.union(MKMapRect(x: mp.x, y: mp.y, width: 1, height: 1))
        }
        let minSide = 300 * MKMapPointsPerMeterAtLatitude(coords[0].latitude)
        if rect.width < minSide { rect = rect.insetBy(dx: (rect.width - minSide) / 2, dy: 0) }
        if rect.height < minSide { rect = rect.insetBy(dx: 0, dy: (rect.height - minSide) / 2) }
        map.setVisibleMapRect(rect, edgePadding: UIEdgeInsets(top: 36, left: 28, bottom: 36, right: 60), animated: animated)
    }

    enum Style { case track, trackEdge, planned, plannedEdge }

    final class Line: MKPolyline {
        var style: Style = .track
        convenience init(_ coords: [CLLocationCoordinate2D], _ style: Style) {
            self.init(coordinates: coords, count: coords.count)
            self.style = style
        }
    }

    enum PinKind { case start, km(Int), now, finish }

    final class Pin: NSObject, MKAnnotation {
        let coordinate: CLLocationCoordinate2D
        let kind: PinKind
        init(_ c: CLLocationCoordinate2D, _ kind: PinKind) { coordinate = c; self.kind = kind }
        var key: String { "\(kind)@\(coordinate.latitude),\(coordinate.longitude)" }
    }

    final class Coordinator: NSObject, MKMapViewDelegate {
        var shape = ""
        var pinKey = ""
        var tiles: MKTileOverlay?
        var pending: (() -> Void)?

        func runPendingPlacement() {
            guard let run = pending else { return }
            pending = nil
            DispatchQueue.main.async(execute: run)
        }
        var recenter = 0
        var placed = false
        var userMoved = false
        var lastLive: CLLocationCoordinate2D?

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            if let tiles = overlay as? MKTileOverlay { return MKTileOverlayRenderer(tileOverlay: tiles) }
            guard let line = overlay as? Line else { return MKOverlayRenderer(overlay: overlay) }
            let r = MKPolylineRenderer(polyline: line)
            r.lineCap = .round
            r.lineJoin = .round
            switch line.style {
            case .plannedEdge: r.strokeColor = UIColor.black.withAlphaComponent(0.55); r.lineWidth = 9
            case .planned: r.strokeColor = .white; r.lineWidth = 5
            case .trackEdge: r.strokeColor = UIColor.black.withAlphaComponent(0.65); r.lineWidth = 9
            case .track: r.strokeColor = UIColor(Palette.mint); r.lineWidth = 5
            }
            return r
        }

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            guard let pin = annotation as? Pin else { return nil }
            let v = MKAnnotationView(annotation: pin, reuseIdentifier: nil)
            v.image = Self.image(for: pin.kind)
            v.accessibilityLabel = switch pin.kind {
            case .start: "Start"
            case .km(let n): "\(n) km"
            case .now: "You are here"
            case .finish: "Finish"
            }
            return v
        }

        /// The person panned or zoomed: stop pulling the map back to the live dot until Recenter.
        func mapView(_ mapView: MKMapView, regionWillChangeAnimated animated: Bool) {
            let touching = mapView.subviews.first?.gestureRecognizers?.contains { $0.state == .began || $0.state == .changed } ?? false
            if touching { userMoved = true }
        }

        static func image(for kind: PinKind) -> UIImage {
            let mint = UIColor(Palette.mint)
            switch kind {
            case .start:
                return circles(18, [(.white, 18), (mint, 12)])
            case .now:
                return circles(30, [(mint.withAlphaComponent(0.28), 30), (.white, 16), (mint, 10)])
            case .km(let n):
                return UIGraphicsImageRenderer(size: CGSize(width: 24, height: 24)).image { _ in
                    let r = CGRect(x: 1, y: 1, width: 22, height: 22)
                    UIColor.white.setFill(); UIBezierPath(ovalIn: r).fill()
                    mint.setStroke(); let p = UIBezierPath(ovalIn: r); p.lineWidth = 2; p.stroke()
                    let text = "\(n)" as NSString
                    let attrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: 10, weight: .black), .foregroundColor: UIColor.black]
                    let s = text.size(withAttributes: attrs)
                    text.draw(at: CGPoint(x: 12 - s.width / 2, y: 12 - s.height / 2), withAttributes: attrs)
                }
            case .finish:
                return UIGraphicsImageRenderer(size: CGSize(width: 28, height: 28)).image { _ in
                    UIColor.white.setFill(); UIBezierPath(ovalIn: CGRect(x: 0, y: 0, width: 28, height: 28)).fill()
                    UIColor(Palette.coral).setFill(); UIBezierPath(ovalIn: CGRect(x: 2, y: 2, width: 24, height: 24)).fill()
                    let flag = UIImage(systemName: "flag.checkered", withConfiguration: UIImage.SymbolConfiguration(pointSize: 11, weight: .bold))?
                        .withTintColor(.white, renderingMode: .alwaysOriginal)
                    flag?.draw(in: CGRect(x: 7, y: 7, width: 14, height: 14))
                }
            }
        }

        private static func circles(_ size: CGFloat, _ rings: [(UIColor, CGFloat)]) -> UIImage {
            UIGraphicsImageRenderer(size: CGSize(width: size, height: size)).image { _ in
                for (color, d) in rings {
                    color.setFill()
                    UIBezierPath(ovalIn: CGRect(x: (size - d) / 2, y: (size - d) / 2, width: d, height: d)).fill()
                }
            }
        }
    }
}

/// Full-screen interactive Strava-style trail map sheet.
struct FullScreenRouteMapSheet: View {
    let title: String
    let route: OutdoorTracking.Route
    var liveCoordinate: CLLocationCoordinate2D? = nil
    var followUser: Bool = false
    var planned: SavedRoute? = nil
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            GeometryReader { geo in
                StravaRouteMap(
                    route: route,
                    liveCoordinate: liveCoordinate,
                    showKmPins: true,
                    followUser: followUser,
                    height: geo.size.height,
                    planned: planned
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
    @ObservedObject private var routes = WorkoutStore.shared.savedRoutes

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

                FollowBanner(lib: routes)

                StravaRouteMap(
                    route: route,
                    liveCoordinate: overrideRoute != nil ? route.allPoints.last?.coordinate : tracker.lastFixCoordinate,
                    showKmPins: true,
                    followUser: true,
                    height: 280,
                    planned: routes.following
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
                followUser: true,
                planned: routes.following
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
