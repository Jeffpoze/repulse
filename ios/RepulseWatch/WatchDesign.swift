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
                    .font(.system(size: 20, weight: .bold))
                    .foregroundStyle(enabled ? tint : WatchPalette.muted)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .background((enabled ? tint : WatchPalette.muted).opacity(0.24), in: Capsule())
                Text(label).font(.system(size: 12, weight: .medium)).foregroundStyle(enabled ? WatchPalette.text : WatchPalette.muted).lineLimit(1)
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
                    .foregroundStyle(color == WatchPalette.text ? WatchPalette.text : color)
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
    var body: some View {
        WatchGlyphIcon(glyph: glyph, color: color, size: 20)
            .frame(width: 34, height: 34)
            .background(color.opacity(0.22), in: Circle())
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
            switch glyph {
            case .walk:
                head(13, 4.5); line(12.5, 8.5, 11, 14); line(12, 10, 15.5, 12.5); line(12, 10, 8.5, 12)
                line(11, 14, 14, 19.5); line(11, 14, 8, 19.5)
            case .run:
                head(15, 4.5); line(13.5, 8.5, 10.5, 13.5); line(13, 10, 17, 11.5); line(13, 10, 8.5, 9)
                line(10.5, 13.5, 15, 16.5); line(15, 16.5, 13, 20.5); line(10.5, 13.5, 6.5, 16.5)
            case .cycle:
                func w(_ cx: CGFloat) { ctx.stroke(Path(ellipseIn: CGRect(x: (cx - 3.6) * u, y: 12.9 * u, width: 7.2 * u, height: 7.2 * u)), with: .color(color), style: stroke) }
                w(6.5); w(17.5); line(6.5, 16.5, 11.5, 10); line(11.5, 10, 15.5, 10); line(15.5, 10, 17.5, 16.5); line(11.5, 10, 13, 16.5)
            case .pushUp:
                head(18.5, 11.5, 2.0); line(4, 17, 16, 12.5); line(15.5, 13, 15.5, 18.5); line(3, 18.5, 21, 18.5)
            case .wallPushUp:
                line(19, 4, 19, 20); head(13, 6.5, 2.0); line(12.5, 9.5, 7, 19.5); line(12, 11, 18, 10.5)
            case .machine:
                line(6, 4, 6, 20); line(6, 4, 15, 4); line(15, 4, 15, 7); line(11, 14, 18, 14); line(14.5, 14, 14.5, 20); line(4, 20, 20, 20)
                var rod = Path(); rod.move(to: CGPoint(x: 6 * u, y: 20 * u)); rod.addQuadCurve(to: CGPoint(x: 10.5 * u, y: 5.5 * u), control: CGPoint(x: 6 * u, y: 10 * u))
                ctx.stroke(rod, with: .color(color), style: stroke)
            case .custom:
                line(4, 12, 20, 12); line(6.5, 8.5, 6.5, 15.5); line(17.5, 8.5, 17.5, 15.5); line(4.5, 9.5, 4.5, 14.5); line(19.5, 9.5, 19.5, 14.5)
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
