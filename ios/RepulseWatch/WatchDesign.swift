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
                    .frame(width: 76, height: 42)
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
                    .font(.system(size: 10, weight: .bold))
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
    /// The figure moves while the workout runs (walking, push-ups, pedalling), like Workout's.
    var animated = false
    @Environment(\.isLuminanceReduced) private var aod

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30, paused: !animated || aod)) { ctx in
            let t = ctx.date.timeIntervalSinceReferenceDate
            WatchGlyphIcon(glyph: glyph, color: color, size: 22, phase: animated && !aod ? (t / Self.period(glyph)).truncatingRemainder(dividingBy: 1) : 0)
        }
        .frame(width: 34, height: 34)
        .background(color.opacity(0.22), in: Circle())
    }

    /// Seconds per movement: a walking stride, a running stride, a push-up, a pedal turn…
    static func period(_ g: WatchGlyph) -> Double {
        switch g {
        case .walk: 1.1
        case .run: 0.6
        case .cycle: 0.8
        case .pushUp, .wallPushUp: 1.6
        case .machine: 1.8
        default: 1.4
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
    /// 0…1 through one movement cycle (walking stride, push-up, pedal turn). 0 is the still pose.
    var phase: Double = 0

    var body: some View {
        Canvas { ctx, s in
            let u = min(s.width, s.height) / 24
            let stroke = StrokeStyle(lineWidth: 2.4 * u, lineCap: .round, lineJoin: .round)
            func line(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat) {
                var p = Path(); p.move(to: CGPoint(x: x1 * u, y: y1 * u)); p.addLine(to: CGPoint(x: x2 * u, y: y2 * u))
                ctx.stroke(p, with: .color(color), style: stroke)
            }
            func head(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat = 2.2) {
                ctx.fill(Path(ellipseIn: CGRect(x: (x - r) * u, y: (y - r) * u, width: 2 * r * u, height: 2 * r * u)), with: .color(color))
            }
            /// A short line behind the figure that slides back and fades into a dot each step.
            func streak(hipY: CGFloat, offset: Double = 0) {
                let p = CGFloat((phase * 2 + offset).truncatingRemainder(dividingBy: 1))
                let x = 8.5 - 5 * p, len = 3.5 * (1 - p)
                var path = Path(); path.move(to: CGPoint(x: (x - len) * u, y: hipY * u)); path.addLine(to: CGPoint(x: x * u, y: hipY * u))
                ctx.stroke(path, with: .color(color.opacity(Double(1 - p))), style: StrokeStyle(lineWidth: 1.8 * u, lineCap: .round))
            }
            // swing: -1…1 back and forth; dip: 0 (up) … 1 (down) … 0.
            // Standing still, the walker and runner show a mid-stride pose (legs together reads as an "i").
            let pose = phase == 0 && (glyph == .walk || glyph == .run) ? 0.25 : phase
            let swing = CGFloat(sin(pose * 2 * .pi))
            let dip = CGFloat((1 - cos(pose * 2 * .pi)) / 2)
            // The walker and runner face left so the motion streak trails behind them on the right.
            if glyph == .walk || glyph == .run {
                ctx.translateBy(x: s.width, y: 0)
                ctx.scaleBy(x: -1, y: 1)
            }
            switch glyph {
            case .walk:
                // Like Workout's walker: legs scissor from together to a full stride (twice per
                // cycle), arms swing opposite, a slight bob, and a motion streak behind the hips.
                let step = CGFloat(abs(sin(pose * 2 * .pi)))
                let bob = 0.6 * step
                let bold = StrokeStyle(lineWidth: 3 * u, lineCap: .round, lineJoin: .round)
                func thick(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat) {
                    var p = Path(); p.move(to: CGPoint(x: x1 * u, y: y1 * u)); p.addLine(to: CGPoint(x: x2 * u, y: y2 * u))
                    ctx.stroke(p, with: .color(color), style: bold)
                }
                head(13.5, 4.3 - bob, 2.4)
                thick(13, 8.5 - bob, 12, 13.8 - bob)
                thick(12.8, 10 - bob, 12.8 + 3.2 * swing, 13 - bob); thick(12.8, 10 - bob, 12.8 - 3.2 * swing, 13 - bob)
                thick(12, 13.8 - bob, 12 + 3.6 * swing, 20); thick(12, 13.8 - bob, 12 - 3.6 * swing, 20)
                if phase != 0 { streak(hipY: 13 - bob) }
            case .run:
                let bob = 0.8 * abs(swing)
                if phase != 0 { streak(hipY: 12.5 - bob); streak(hipY: 9.5 - bob, offset: 0.5) }
                head(15, 4.5 - bob); line(13.5, 8.5 - bob, 10.5, 13.5 - bob)
                line(13, 10 - bob, 13 + 4 * swing, 11.5 - bob); line(13, 10 - bob, 13 - 4 * swing, 9.5 - bob)
                let kneeA = CGPoint(x: 10.5 + 4.5 * swing, y: 16.5), kneeB = CGPoint(x: 10.5 - 4.5 * swing, y: 16.5)
                line(10.5, 13.5 - bob, kneeA.x, kneeA.y); line(kneeA.x, kneeA.y, kneeA.x - 2, 20.5)
                line(10.5, 13.5 - bob, kneeB.x, kneeB.y); line(kneeB.x, kneeB.y, kneeB.x - 2, 20.5)
            case .cycle:
                func w(_ cx: CGFloat) { ctx.stroke(Path(ellipseIn: CGRect(x: (cx - 3.6) * u, y: 12.9 * u, width: 7.2 * u, height: 7.2 * u)), with: .color(color), style: stroke) }
                w(6.5); w(17.5); line(6.5, 16.5, 11.5, 10); line(11.5, 10, 15.5, 10); line(15.5, 10, 17.5, 16.5); line(11.5, 10, 13, 16.5)
                if phase != 0 {
                    // Pedals turning around the crank.
                    let a = phase * 2 * .pi
                    let dx = CGFloat(cos(a)) * 2.6, dy = CGFloat(sin(a)) * 2.6
                    line(13 - dx, 16.5 - dy, 13 + dx, 16.5 + dy)
                }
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
                let d = -3 * dip
                line(4, 12 + d, 20, 12 + d); line(6.5, 8.5 + d, 6.5, 15.5 + d); line(17.5, 8.5 + d, 17.5, 15.5 + d); line(4.5, 9.5 + d, 4.5, 14.5 + d); line(19.5, 9.5 + d, 19.5, 14.5 + d)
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
