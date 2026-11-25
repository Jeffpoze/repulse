import SwiftUI

/// Exact watchOS port of Android Wear OS's WearDesign.kt + Glyphs.kt, tuned for Apple Watch Ultra 2's 49mm OLED display.
enum WatchPalette {
    static let black = Color.black
    static let card = Color(red: 0x12 / 255, green: 0x1C / 255, blue: 0x16 / 255)
    static let cardHigh = Color(red: 0x1B / 255, green: 0x28 / 255, blue: 0x20 / 255)
    static let mint = Color(red: 0x55 / 255, green: 0xE6 / 255, blue: 0xB1 / 255)
    static let mintDeep = Color(red: 0x0D / 255, green: 0x33 / 255, blue: 0x25 / 255)
    static let lime = Color(red: 0xB8 / 255, green: 0xF4 / 255, blue: 0x3A / 255)
    static let muted = Color(red: 0xA3 / 255, green: 0xAB / 255, blue: 0xB2 / 255)
    static let coral = Color(red: 1, green: 0x77 / 255, blue: 0x7A / 255)
    static let text = Color(red: 0xF2 / 255, green: 0xF4 / 255, blue: 0xF5 / 255)
    /// Apple Workout's elapsed-time yellow.
    static let timer = Color(red: 1, green: 0xE0 / 255, blue: 0x0A / 255)
    static let red = Color(red: 1, green: 0x45 / 255, blue: 0x3A / 255)
    static let blue = Color(red: 0x4F / 255, green: 0xB8 / 255, blue: 1)
    /// Workout's calorie pink, distance blue and pace cyan.
    static let pink = Color(red: 0xFA / 255, green: 0x3C / 255, blue: 0x6E / 255)
    static let distance = Color(red: 0x3F / 255, green: 0xA9 / 255, blue: 0xF5 / 255)
    static let pace = Color(red: 0x64 / 255, green: 0xE0 / 255, blue: 0xE6 / 255)
}

/// Workout's elapsed time with hundredths (0:12.34, 1:02:03.45), running smoothly between ticks.
struct WorkoutTimer: View {
    /// When the active time started counting (now - elapsed), epoch ms.
    let startEpochMs: Int64
    let paused: Bool
    let pausedText: String
    var size: CGFloat = 30
    @Environment(\.isLuminanceReduced) private var aod

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30, paused: paused || aod)) { ctx in
            let ms = max(0, Int64(ctx.date.timeIntervalSince1970 * 1000) - startEpochMs)
            Text(paused ? pausedText : (aod ? Self.text(ms, hundredths: false) : Self.text(ms, hundredths: true)))
                .font(.watchNumber(size))
                .foregroundStyle(paused ? WatchPalette.muted : WatchPalette.timer)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
        }
    }

    static func text(_ ms: Int64, hundredths: Bool) -> String {
        let total = ms / 1000
        let h = total / 3600, m = (total / 60) % 60, sec = total % 60, cs = (ms / 10) % 100
        let main = h > 0 ? String(format: "%d:%02d:%02d", h, m, sec) : String(format: "%02d:%02d", m, sec)
        return hundredths ? main + String(format: ".%02d", cs) : main
    }
}

/// A heart that beats at the measured rate (still when there's no reading).
struct BeatingHeart: View {
    let bpm: Int?
    var size: CGFloat = 16
    @State private var beat = false

    var body: some View {
        Image(systemName: "heart.fill")
            .font(.system(size: size, weight: .bold))
            .foregroundStyle(WatchPalette.red)
            .scaleEffect(beat ? 1.18 : 0.92)
            .animation(bpm.map { .easeInOut(duration: 30.0 / Double(max(40, min($0, 200)))).repeatForever(autoreverses: true) }, value: beat)
            .onAppear { if bpm != nil { beat = true } }
            .onChange(of: bpm != nil) { _, has in beat = has }
            .accessibilityHidden(true)
    }
}

// MARK: - Workout-app style building blocks (watchOS 27 Workout look, REPULSE colors)

/// A small frosted round button for the corners of a workout card.
struct CornerButton: View {
    let symbol: String
    let label: String
    var tint: Color = WatchPalette.text
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(tint)
                .frame(width: 34, height: 34)
                .background(.white.opacity(0.14), in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

/// A tinted pill button with a label underneath (Workout's End / Pause / Segment controls).
struct PillAction: View {
    let symbol: String
    let label: String
    let tint: Color
    var enabled = true
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: symbol)
                    .font(.system(size: 21, weight: .semibold))
                    .foregroundStyle(enabled ? tint : WatchPalette.muted)
                    .frame(width: 80, height: 46)
                    .background((enabled ? tint : WatchPalette.muted).opacity(enabled ? 0.26 : 0.16), in: Capsule())
                Text(label).font(.system(size: 13, weight: .medium)).foregroundStyle(enabled ? WatchPalette.text : WatchPalette.muted).lineLimit(1)
            }
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(label)
    }
}

/// A big number with a small two-line uppercase label beside it, like Workout's metrics.
struct MetricRow: View {
    let value: String
    var label: String = ""
    var color: Color = WatchPalette.text
    var size: CGFloat = 30
    var symbol: String? = nil

    var body: some View {
        HStack(alignment: .center, spacing: 4) {
            Text(value).font(.watchNumber(size)).foregroundStyle(color).lineLimit(1).minimumScaleFactor(0.6)
            if let symbol {
                Image(systemName: symbol).font(.system(size: size * 0.55, weight: .bold)).foregroundStyle(color)
            }
            if !label.isEmpty {
                Text(label.uppercased())
                    .font(.system(size: 11, weight: .bold))
                    .foregroundStyle(WatchPalette.text)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
        }
        .accessibilityElement(children: .combine)
    }
}

/// The workout's icon in a small tinted circle (top-left of Workout's live views).
struct WorkoutBadge: View {
    let glyph: WatchGlyph
    let color: Color
    /// The figure moves while the workout runs (walking, running, cycling, pressing), like Workout's.
    var animated = false
    @Environment(\.isLuminanceReduced) private var aod

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30, paused: !animated || aod)) { ctx in
            let t = ctx.date.timeIntervalSinceReferenceDate
            let raw = (t / Self.period(glyph)).truncatingRemainder(dividingBy: 1)
            let p = raw == 0 ? 0.0001 : raw
            WatchGlyphIcon(glyph: glyph, color: color, size: 25, phase: animated && !aod ? p : 0)
        }
        .frame(width: 36, height: 36)
        .background(color.opacity(0.20), in: Circle())
    }

    /// Seconds per movement: a walking stride, a running stride, a pedal turn, a press rep…
    static func period(_ g: WatchGlyph) -> Double {
        switch g {
        case .walk: 1.05
        case .run: 0.68
        case .cycle: 0.85
        case .pushUp, .wallPushUp: 1.55
        case .machine: 1.75
        default: 1.35
        }
    }
}

extension Font {
    static func watchNumber(_ size: CGFloat) -> Font {
        .system(size: size, weight: .black, design: .rounded).monospacedDigit()
    }
}

enum WatchGlyph {
    case walk, run, cycle, pushUp, wallPushUp, machine, custom, play, pause, close, heart, plus, check, next
}

struct WatchGlyphIcon: View {
    let glyph: WatchGlyph
    var color: Color = WatchPalette.mint
    var size: CGFloat = 24
    /// 0…1 through one movement cycle (walking stride, running stride, pedal turn, press). 0 is the still pose.
    var phase: Double = 0

    var body: some View {
        Canvas { ctx, s in
            let u = min(s.width, s.height) / 24
            let stroke = StrokeStyle(lineWidth: 2.3 * u, lineCap: .round, lineJoin: .round)
            let limbStroke = StrokeStyle(lineWidth: 2.25 * u, lineCap: .round, lineJoin: .round)
            let armStroke = StrokeStyle(lineWidth: 1.95 * u, lineCap: .round, lineJoin: .round)
            let torsoStroke = StrokeStyle(lineWidth: 3.7 * u, lineCap: .round, lineJoin: .round)

            func seg(_ a: CGPoint, _ b: CGPoint, style: StrokeStyle = stroke, tint: Color? = nil) {
                var p = Path()
                p.move(to: CGPoint(x: a.x * u, y: a.y * u))
                p.addLine(to: CGPoint(x: b.x * u, y: b.y * u))
                ctx.stroke(p, with: .color(tint ?? color), style: style)
            }
            func line(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat) {
                seg(CGPoint(x: x1, y: y1), CGPoint(x: x2, y: y2))
            }
            func head(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat = 2.15) {
                ctx.fill(Path(ellipseIn: CGRect(x: (x - r) * u, y: (y - r) * u, width: 2 * r * u, height: 2 * r * u)), with: .color(color))
            }
            /// Step point along a bone where 0 deg points straight down (+y) and +deg swings right (+x).
            func bone(from origin: CGPoint, length: CGFloat, deg: CGFloat) -> CGPoint {
                let rad = deg * .pi / 180
                return CGPoint(x: origin.x + length * sin(rad), y: origin.y + length * cos(rad))
            }
            /// Exact 2-bone analytical IK bending the knee forward (+x) and upward (-y) for cycling.
            func solveKnee(hip: CGPoint, pedal: CGPoint, thigh: CGFloat, shin: CGFloat) -> CGPoint {
                let dx = pedal.x - hip.x
                let dy = pedal.y - hip.y
                let dist = min(max(hypot(dx, dy), abs(thigh - shin) + 0.05), thigh + shin - 0.05)
                let cosA = max(-1, min(1, (thigh * thigh + dist * dist - shin * shin) / (2 * thigh * dist)))
                let angle = atan2(dy, dx) - acos(cosA)
                return CGPoint(x: hip.x + thigh * cos(angle), y: hip.y + thigh * sin(angle))
            }
            /// Apple Workout's trailing horizontal speed dash on the left that slides back and shrinks to a dot.
            func motionDash(y: CGFloat, startX: CGFloat = 7.6, travel: CGFloat = 3.8, maxLen: CGFloat = 3.0, offset: Double = 0) {
                let p = CGFloat((phase * 2 + offset).truncatingRemainder(dividingBy: 1))
                let rightX = startX - travel * p
                let len = max(0.35, maxLen * (1 - p * 0.88))
                let alpha = Double(max(0.15, 1 - p * 0.85))
                seg(
                    CGPoint(x: rightX - len, y: y),
                    CGPoint(x: rightX, y: y),
                    style: StrokeStyle(lineWidth: 1.75 * u, lineCap: .round),
                    tint: color.opacity(alpha)
                )
            }

            let dip = CGFloat((1 - cos(phase * 2 * .pi)) / 2)

            switch glyph {
            case .walk:
                // Exact Apple Watch Outdoor Walk silhouette: facing RIGHT, bold capsule torso,
                // articulated 2-segment arms & legs with knee/elbow bend, subtle bob, and trailing left speed dash.
                let pose = phase == 0 ? 0.23 : phase
                let theta = pose * 2 * .pi
                let bob = CGFloat(0.55 * abs(sin(theta)))
                let shoulder = CGPoint(x: 12.6, y: 8.3 - bob)
                let hip = CGPoint(x: 11.9, y: 13.2 - bob)

                func drawWalkLeg(angle: Double, tint: Color) {
                    let s = CGFloat(sin(angle)), c = CGFloat(cos(angle))
                    let thighDeg = 27 * s
                    let kneeBend = 26 * max(0, c) + 10 * max(0, -s)
                    let knee = bone(from: hip, length: 4.1, deg: thighDeg)
                    let ankle = bone(from: knee, length: 4.1, deg: thighDeg - kneeBend)
                    seg(hip, knee, style: limbStroke, tint: tint)
                    seg(knee, ankle, style: limbStroke, tint: tint)
                }
                func drawWalkArm(angle: Double, tint: Color) {
                    let s = CGFloat(sin(angle))
                    let upperDeg = 28 * s
                    let elbowBend = 18 + 20 * max(0, s)
                    let elbow = bone(from: shoulder, length: 2.75, deg: upperDeg)
                    let hand = bone(from: elbow, length: 2.55, deg: upperDeg + elbowBend)
                    seg(shoulder, elbow, style: armStroke, tint: tint)
                    seg(elbow, hand, style: armStroke, tint: tint)
                }

                if phase != 0 { motionDash(y: 14.3 - bob * 0.4) }
                // Back limbs (subtly dimmed for clean silhouette separation when crossing)
                drawWalkArm(angle: theta, tint: color.opacity(0.68))
                drawWalkLeg(angle: theta + .pi, tint: color.opacity(0.68))
                // Head & chunky torso
                head(13.2, 4.4 - bob, 2.15)
                seg(shoulder, hip, style: torsoStroke)
                // Front limbs
                drawWalkLeg(angle: theta, tint: color)
                drawWalkArm(angle: theta + .pi, tint: color)

            case .run:
                // Apple Watch Outdoor Run: dynamic forward lean, high-knee stride, 90° pumping arms, dual speed dashes.
                let pose = phase == 0 ? 0.24 : phase
                let theta = pose * 2 * .pi
                let bob = CGFloat(1.1 * pow(abs(sin(theta)), 1.4))
                let shoulder = CGPoint(x: 13.5, y: 8.2 - bob)
                let hip = CGPoint(x: 11.1, y: 13.0 - bob)

                func drawRunLeg(angle: Double, tint: Color) {
                    let s = CGFloat(sin(angle)), c = CGFloat(cos(angle))
                    let thighDeg = 46 * s + 8
                    let kneeBend = 12 + 56 * max(0, c) + 28 * max(0, -s)
                    let knee = bone(from: hip, length: 4.2, deg: thighDeg)
                    let ankle = bone(from: knee, length: 4.0, deg: thighDeg - kneeBend)
                    seg(hip, knee, style: limbStroke, tint: tint)
                    seg(knee, ankle, style: limbStroke, tint: tint)
                }
                func drawRunArm(angle: Double, tint: Color) {
                    let s = CGFloat(sin(angle))
                    let upperDeg = 44 * s - 6
                    let elbowBend = 74 + 20 * max(0, s)
                    let elbow = bone(from: shoulder, length: 2.8, deg: upperDeg)
                    let hand = bone(from: elbow, length: 2.6, deg: upperDeg + elbowBend)
                    seg(shoulder, elbow, style: armStroke, tint: tint)
                    seg(elbow, hand, style: armStroke, tint: tint)
                }

                if phase != 0 {
                    motionDash(y: 13.8 - bob * 0.4, startX: 7.4, travel: 4.2, maxLen: 3.4, offset: 0)
                    motionDash(y: 9.4 - bob * 0.4, startX: 8.4, travel: 4.0, maxLen: 2.8, offset: 0.5)
                }
                drawRunArm(angle: theta, tint: color.opacity(0.65))
                drawRunLeg(angle: theta + .pi, tint: color.opacity(0.65))
                head(14.5, 4.4 - bob, 2.1)
                seg(shoulder, hip, style: torsoStroke)
                drawRunLeg(angle: theta, tint: color)
                drawRunArm(angle: theta + .pi, tint: color)

            case .cycle:
                // Apple Watch Outdoor Cycle: rider leaning over handlebars with real 2-bone IK pedaling legs & spinning wheels.
                let pose = phase == 0 ? 0.12 : phase
                let crankAngle = CGFloat(pose * 2 * .pi)
                let wheelAngle = CGFloat(pose * 4 * .pi)
                let rearHub = CGPoint(x: 6.2, y: 16.9)
                let frontHub = CGPoint(x: 17.8, y: 16.9)
                let crank = CGPoint(x: 11.4, y: 16.9)
                let wheelR: CGFloat = 3.55
                let bikeStroke = StrokeStyle(lineWidth: 1.75 * u, lineCap: .round, lineJoin: .round)
                let spokeStroke = StrokeStyle(lineWidth: 1.05 * u, lineCap: .round)

                func drawWheel(center: CGPoint) {
                    ctx.stroke(
                        Path(ellipseIn: CGRect(x: (center.x - wheelR) * u, y: (center.y - wheelR) * u, width: 2 * wheelR * u, height: 2 * wheelR * u)),
                        with: .color(color),
                        style: bikeStroke
                    )
                    let spokeR = wheelR - 0.55
                    for i in 0..<2 {
                        let a = wheelAngle + CGFloat(i) * .pi / 2
                        let dx = cos(a) * spokeR, dy = sin(a) * spokeR
                        seg(
                            CGPoint(x: center.x - dx, y: center.y - dy),
                            CGPoint(x: center.x + dx, y: center.y + dy),
                            style: spokeStroke,
                            tint: color.opacity(0.45)
                        )
                    }
                }

                if phase != 0 {
                    motionDash(y: 12.8, startX: 5.0, travel: 2.8, maxLen: 2.5, offset: 0)
                }

                // Wheels & sleek frame
                drawWheel(center: rearHub)
                drawWheel(center: frontHub)
                let stem = CGPoint(x: 15.6, y: 11.0)
                let bar = CGPoint(x: 17.4, y: 10.7)
                let hip = CGPoint(x: 9.6, y: 11.1)
                let shoulder = CGPoint(x: 13.7, y: 8.1)
                seg(rearHub, crank, style: bikeStroke, tint: color.opacity(0.65))
                seg(frontHub, stem, style: bikeStroke, tint: color.opacity(0.8))
                seg(stem, bar, style: bikeStroke, tint: color.opacity(0.9))

                // Pedals + 2-bone IK legs
                let crankR: CGFloat = 2.25
                let pFront = CGPoint(x: crank.x + cos(crankAngle) * crankR, y: crank.y + sin(crankAngle) * crankR)
                let pBack = CGPoint(x: crank.x - cos(crankAngle) * crankR, y: crank.y - sin(crankAngle) * crankR)

                let backKnee = solveKnee(hip: hip, pedal: pBack, thigh: 4.35, shin: 4.35)
                seg(hip, backKnee, style: armStroke, tint: color.opacity(0.55))
                seg(backKnee, pBack, style: armStroke, tint: color.opacity(0.55))

                // Cyclist torso, head & arms gripping bars
                head(15.2, 5.1, 2.0)
                seg(hip, shoulder, style: StrokeStyle(lineWidth: 3.3 * u, lineCap: .round))
                let elbow = CGPoint(x: 15.0, y: 10.1)
                seg(shoulder, elbow, style: armStroke)
                seg(elbow, bar, style: armStroke)

                // Front pedaling leg & crank arm
                let frontKnee = solveKnee(hip: hip, pedal: pFront, thigh: 4.35, shin: 4.35)
                seg(hip, frontKnee, style: limbStroke, tint: color)
                seg(frontKnee, pFront, style: limbStroke, tint: color)
                seg(crank, pFront, style: spokeStroke, tint: color.opacity(0.75))

            case .pushUp:
                let d = 3 * dip
                head(18.5, 11.5 + d, 2.0); line(4, 17, 16, 12.5 + d); line(15.5, 13 + d, 15.5, 18.5); line(3, 18.5, 21, 18.5)
            case .wallPushUp:
                let d = 2.5 * dip
                line(19, 4, 19, 20); head(13 + d, 6.5, 2.0); line(12.5 + d, 9.5, 7, 19.5); line(12 + d, 11, 18, 10.5)
            case .machine:
                // The Power Rod bends as you pull.
                line(6, 4, 6, 20); line(6, 4, 15, 4); line(15, 4, 15, 7); line(11, 14, 18, 14); line(14.5, 14, 14.5, 20); line(4, 20, 20, 20)
                var rod = Path(); rod.move(to: CGPoint(x: 6 * u, y: 20 * u))
                rod.addQuadCurve(to: CGPoint(x: (10.5 + 2.5 * dip) * u, y: (5.5 + 2 * dip) * u), control: CGPoint(x: (6 + 4 * dip) * u, y: 10 * u))
                ctx.stroke(rod, with: .color(color), style: stroke)
            case .custom:
                // Empty / Functional Workout: articulated athlete pressing a barbell smoothly overhead.
                let pose = phase == 0 ? 0.38 : phase
                let lift = CGFloat((1 - cos(pose * 2 * .pi)) / 2)
                let kneeDip = 0.85 * (1 - lift)
                let headY = 6.8 + kneeDip * 0.55
                let shoulderY = 10.1 + kneeDip * 0.65
                let hipY = 14.4 + kneeDip * 0.85
                let handY = 9.4 + kneeDip * 0.5 - 5.9 * lift
                let handDX = 4.6 - 0.5 * lift
                let elbowX = 5.4 - 1.5 * lift
                let elbowY = 12.1 + kneeDip * 0.5 - 5.5 * lift

                // Planted athletic stance with slight knee drive
                let lHip = CGPoint(x: 10.9, y: hipY)
                let rHip = CGPoint(x: 13.1, y: hipY)
                let lKnee = CGPoint(x: 9.7 - 0.3 * kneeDip, y: 17.5 + kneeDip * 0.35)
                let rKnee = CGPoint(x: 14.3 + 0.3 * kneeDip, y: 17.5 + kneeDip * 0.35)
                seg(lHip, lKnee, style: limbStroke); seg(lKnee, CGPoint(x: 9.4, y: 20.6), style: limbStroke)
                seg(rHip, rKnee, style: limbStroke); seg(rKnee, CGPoint(x: 14.6, y: 20.6), style: limbStroke)

                // Head & torso
                head(12.0, headY, 1.95)
                seg(CGPoint(x: 12.0, y: shoulderY), CGPoint(x: 12.0, y: hipY), style: torsoStroke)

                // Articulated pressing arms
                let lShoulder = CGPoint(x: 9.9, y: shoulderY + 0.3)
                let rShoulder = CGPoint(x: 14.1, y: shoulderY + 0.3)
                let lElbow = CGPoint(x: 12.0 - elbowX, y: elbowY)
                let rElbow = CGPoint(x: 12.0 + elbowX, y: elbowY)
                let lHand = CGPoint(x: 12.0 - handDX, y: handY)
                let rHand = CGPoint(x: 12.0 + handDX, y: handY)
                seg(lShoulder, lElbow, style: armStroke); seg(lElbow, lHand, style: armStroke)
                seg(rShoulder, rElbow, style: armStroke); seg(rElbow, rHand, style: armStroke)

                // Barbell & twin plates moving with hands
                let barStroke = StrokeStyle(lineWidth: 1.65 * u, lineCap: .round)
                let plateStroke = StrokeStyle(lineWidth: 2.1 * u, lineCap: .round)
                seg(CGPoint(x: 4.2, y: handY), CGPoint(x: 19.8, y: handY), style: barStroke)
                seg(CGPoint(x: 5.5, y: handY - 2.1), CGPoint(x: 5.5, y: handY + 2.1), style: plateStroke)
                seg(CGPoint(x: 18.5, y: handY - 2.1), CGPoint(x: 18.5, y: handY + 2.1), style: plateStroke)

                // Subtle peak-rep burst ticks above plates at overhead lockout
                if phase != 0 && lift > 0.78 {
                    let alpha = Double((lift - 0.78) / 0.22) * 0.85
                    let tick = StrokeStyle(lineWidth: 1.3 * u, lineCap: .round)
                    seg(CGPoint(x: 5.5, y: handY - 3.6), CGPoint(x: 5.5, y: handY - 4.4), style: tick, tint: color.opacity(alpha))
                    seg(CGPoint(x: 18.5, y: handY - 3.6), CGPoint(x: 18.5, y: handY - 4.4), style: tick, tint: color.opacity(alpha))
                }
            case .play:
                var p = Path(); p.move(to: CGPoint(x: 7 * u, y: 5 * u)); p.addLine(to: CGPoint(x: 19 * u, y: 12 * u)); p.addLine(to: CGPoint(x: 7 * u, y: 19 * u)); p.closeSubpath()
                ctx.fill(p, with: .color(color))
            case .pause:
                ctx.fill(Path(roundedRect: CGRect(x: 6.5 * u, y: 5.5 * u, width: 3.8 * u, height: 13 * u), cornerRadius: 1.4 * u), with: .color(color))
                ctx.fill(Path(roundedRect: CGRect(x: 13.7 * u, y: 5.5 * u, width: 3.8 * u, height: 13 * u), cornerRadius: 1.4 * u), with: .color(color))
            case .close:
                line(6, 6, 18, 18); line(18, 6, 6, 18)
            case .heart:
                var p = Path(); p.move(to: CGPoint(x: 12 * u, y: 20 * u))
                p.addCurve(to: CGPoint(x: 3 * u, y: 9.5 * u), control1: CGPoint(x: 4 * u, y: 14.5 * u), control2: CGPoint(x: 3 * u, y: 11 * u))
                p.addCurve(to: CGPoint(x: 12 * u, y: 7.5 * u), control1: CGPoint(x: 3 * u, y: 5.5 * u), control2: CGPoint(x: 8.5 * u, y: 4 * u))
                p.addCurve(to: CGPoint(x: 21 * u, y: 9.5 * u), control1: CGPoint(x: 15.5 * u, y: 4 * u), control2: CGPoint(x: 21 * u, y: 5.5 * u))
                p.addCurve(to: CGPoint(x: 12 * u, y: 20 * u), control1: CGPoint(x: 21 * u, y: 11 * u), control2: CGPoint(x: 20 * u, y: 14.5 * u))
                p.closeSubpath(); ctx.fill(p, with: .color(color))
            case .plus:
                line(12, 5, 12, 19); line(5, 12, 19, 12)
            case .check:
                line(5, 12.5, 10, 17.5); line(10, 17.5, 19, 7)
            case .next:
                line(6, 6, 14, 12); line(14, 12, 6, 18); line(17, 6, 17, 18)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

struct WatchActivityCard: View {
    let glyph: WatchGlyph
    let title: String
    let subtitle: String
    var highlighted = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 10) {
                WatchGlyphIcon(glyph: glyph, color: WatchPalette.mint, size: 26)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.system(size: 14, weight: .bold)).foregroundStyle(WatchPalette.text).lineLimit(1).minimumScaleFactor(0.75)
                    Text(subtitle).font(.system(size: 11)).foregroundStyle(WatchPalette.muted).lineLimit(1).minimumScaleFactor(0.8)
                }
                Spacer(minLength: 4)
                WatchGlyphIcon(glyph: .play, color: .black, size: 13)
                    .frame(width: 28, height: 28)
                    .background(WatchPalette.lime, in: Circle())
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .frame(minHeight: 58)
            .background(highlighted ? WatchPalette.mintDeep : WatchPalette.card, in: RoundedRectangle(cornerRadius: 24))
            .overlay(RoundedRectangle(cornerRadius: 24).stroke(highlighted ? WatchPalette.mint.opacity(0.55) : Color.clear, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }
}

struct WatchRoundAction: View {
    let glyph: WatchGlyph
    let label: String
    var tint: Color = WatchPalette.text
    var fill: Color = WatchPalette.cardHigh
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 4) {
                WatchGlyphIcon(glyph: glyph, color: tint, size: 24)
                    .frame(width: 54, height: 54)
                    .background(fill, in: Circle())
                Text(label).font(.system(size: 12, weight: .semibold)).foregroundStyle(WatchPalette.text)
            }
        }
        .buttonStyle(.plain)
    }
}

struct WatchSetDots: View {
    let done: Int
    let target: Int
    var body: some View {
        let count = min(8, target)
        HStack(spacing: 4) {
            ForEach(0..<count, id: \.self) { i in
                let isDone = i < done
                let isCurrent = i == done
                Text("\(i + 1)")
                    .font(.system(size: 10, weight: .bold).monospacedDigit())
                    .foregroundStyle(isDone ? .black : (isCurrent ? WatchPalette.lime : WatchPalette.muted))
                    .frame(width: 18, height: 18)
                    .background(isDone ? WatchPalette.lime : (isCurrent ? WatchPalette.cardHigh : WatchPalette.card), in: Circle())
            }
        }
    }
}

/// Full-face edge progress ring (Android WearDesign.kt EdgeRing).
struct EdgeRing: View {
    let fraction: Double
    var color: Color = WatchPalette.lime
    var lineWidth: CGFloat = 6

    var body: some View {
        ZStack {
            Circle().stroke(color.opacity(0.16), lineWidth: lineWidth)
            Circle()
                .trim(from: 0, to: min(1, max(0, fraction)))
                .rotation(.degrees(-90))
                .stroke(color, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                .animation(.easeOut(duration: 0.35), value: fraction)
        }
        .padding(lineWidth / 2)
        .allowsHitTesting(false)
    }
}

/// Heart rate zone helper for Apple Watch Ultra 2 (Zones 1–5 based on standard 190 bpm reference).
struct HeartRateZone {
    let number: Int
    let label: String
    let color: Color

    static func forBpm(_ bpm: Int) -> HeartRateZone {
        switch bpm {
        case ..<115: return HeartRateZone(number: 1, label: "Z1 Warmup", color: Color(red: 0x6B/255, green: 0xB6/255, blue: 1))
        case 115..<133: return HeartRateZone(number: 2, label: "Z2 Fat Burn", color: WatchPalette.mint)
        case 133..<152: return HeartRateZone(number: 3, label: "Z3 Aerobic", color: WatchPalette.lime)
        case 152..<171: return HeartRateZone(number: 4, label: "Z4 Threshold", color: Color.orange)
        default: return HeartRateZone(number: 5, label: "Z5 Max", color: WatchPalette.coral)
        }
    }
}

/// 3-2-1 start countdown with Mint->Lime sweeping ring (WearDesign.kt WatchCountdown).
struct WatchStartCountdown: View {
    let title: String
    let onDone: () -> Void
    @State private var label = "Ready"
    @State private var ring: CGFloat = 0
    @State private var finished = false

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            Circle().stroke(WatchPalette.mint.opacity(0.18), lineWidth: 10).padding(8)
            Circle()
                .trim(from: 0, to: ring)
                .rotation(.degrees(-90))
                .stroke(AngularGradient(colors: [WatchPalette.mint, WatchPalette.lime, WatchPalette.mint], center: .center),
                        style: StrokeStyle(lineWidth: 10, lineCap: .round))
                .padding(8)
            VStack(spacing: 4) {
                Text(label)
                    .font(.watchNumber(label == "Ready" ? 30 : 68))
                    .foregroundStyle(.white)
                    .id(label)
                    .transition(.scale(scale: 1.35).combined(with: .opacity))
                Text(title).font(.caption2).foregroundStyle(WatchPalette.muted).lineLimit(1)
                Text("Tap to skip").font(.system(size: 10)).foregroundStyle(WatchPalette.mint)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { done() }
        .task {
            withAnimation(.linear(duration: 3.0)) { ring = 1 }
            try? await Task.sleep(for: .milliseconds(750))
            for n in [3, 2, 1] {
                if finished { return }
                withAnimation(.easeOut(duration: 0.18)) { label = "\(n)" }
                WKInterfaceDevice.current().play(.click)
                try? await Task.sleep(for: .milliseconds(750))
            }
            WKInterfaceDevice.current().play(.start)
            done()
        }
    }

    private func done() {
        if !finished { finished = true; onDone() }
    }
}

/// Full-screen 5-4-3-2-1 rest countdown overlay (WearLive.kt WatchCountdown).
struct WatchRestOverlay: View {
    let countdown: Int
    let fraction: Double
    var body: some View {
        ZStack {
            Color.black.opacity(0.95).ignoresSafeArea()
            EdgeRing(fraction: fraction, color: WatchPalette.lime, lineWidth: 8)
            VStack(spacing: 2) {
                Text("NEXT SET").font(.system(size: 12, weight: .bold)).kerning(1.2).foregroundStyle(WatchPalette.lime)
                Text("\(countdown)")
                    .font(.watchNumber(92))
                    .foregroundStyle(.white)
                    .id(countdown)
                    .transition(.scale(scale: 1.4).combined(with: .opacity))
            }
        }
        .animation(.easeOut(duration: 0.18), value: countdown)
    }
}
