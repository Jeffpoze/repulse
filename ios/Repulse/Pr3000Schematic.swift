import RepulseCore
import SwiftUI

/// The PR3000 drawn as on Android: tap a station to choose it, tap a rod cap to toggle the rod.
/// Selected parts move in a gentle tempo while you train.
struct Pr3000Schematic: View {
    var selected: String?           // Pr3000Station name
    var floorSeated = false
    var moving = false
    var leftRods: [RodInfo] = []
    var rightRods: [RodInfo] = []
    var selectedRods: Set<String> = []
    var onToggleRod: ((String) -> Void)?
    var onSelect: ((String) -> Void)?
    var onRods: (() -> Void)?
    var controls = true
    var stations: [NamedItem] = []

    private static let areas: [(String, CGRect)] = [
        ("UPPER_PULLEYS", CGRect(x: 0.17, y: 0.04, width: 0.66, height: 0.21)),
        ("CHEST", CGRect(x: 0.38, y: 0.33, width: 0.24, height: 0.11)),
        ("SEAT", CGRect(x: 0.38, y: 0.44, width: 0.24, height: 0.21)),
        ("LEG_ATTACHMENT", CGRect(x: 0.38, y: 0.65, width: 0.24, height: 0.18)),
        ("LOW_PULLEYS", CGRect(x: 0.13, y: 0.81, width: 0.74, height: 0.13)),
    ]

    private func rodCap(_ left: Bool, _ index: Int, _ count: Int) -> CGFloat {
        let offset = 0.13 + 0.27 * CGFloat(index) / CGFloat(max(count - 1, 1))
        return left ? offset : 1 - offset
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            TimelineView(.animation(paused: !moving)) { timeline in
                let t = timeline.date.timeIntervalSinceReferenceDate
                let phase = moving ? CGFloat((sin(t * .pi / 1.8 - .pi / 2) + 1) / 2) : 0
                Canvas { ctx, size in draw(&ctx, size, travel: phase) }
            }
            .aspectRatio(1.12, contentMode: .fit)
            .contentShape(Rectangle())
            .gesture(SpatialTapGesture().onEnded { tap(at: $0.location) })
            .background(GeometryReader { g in Color.clear.preference(key: SizeKey.self, value: g.size) })
            .onPreferenceChange(SizeKey.self) { canvasSize = $0 }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("PR3000 machine" + (selected.map { s in ", \(stations.first { $0.key == s }?.title ?? s) selected" } ?? ""))

            if controls {
                FlowLayout(spacing: 8) {
                    ForEach(stations, id: \.key) { s in
                        Chip(label: s.title, selected: s.key == selected) { onSelect?(s.key) }
                    }
                    if let onRods { Button("Rod banks", action: onRods).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.mint).frame(minHeight: 36) }
                }
            }
        }
        .padding(12)
        .background(Palette.card, in: RoundedRectangle(cornerRadius: 20))
    }

    @State private var canvasSize: CGSize = .zero
    private struct SizeKey: PreferenceKey { static var defaultValue: CGSize = .zero; static func reduce(value: inout CGSize, nextValue: () -> CGSize) { value = nextValue() } }

    private func tap(at point: CGPoint) {
        guard canvasSize.width > 0 else { return }
        let n = CGPoint(x: point.x / canvasSize.width, y: point.y / canvasSize.height)
        let left = n.x < 0.5
        let bank = left ? leftRods : rightRods
        if let onToggleRod, (0.25...0.39).contains(n.y), !bank.isEmpty {
            let closest = bank.indices.min { abs(rodCap(left, $0, bank.count) - n.x) < abs(rodCap(left, $1, bank.count) - n.x) }!
            if abs(rodCap(left, closest, bank.count) - n.x) <= 0.043 { onToggleRod(bank[closest].id); return }
        }
        if let station = Self.areas.first(where: { $0.1.contains(n) })?.0 { onSelect?(station) }
    }

    private func draw(_ ctx: inout GraphicsContext, _ size: CGSize, travel: CGFloat) {
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * size.width, y: y * size.height) }
        func color(_ station: String) -> Color { station == selected ? Palette.mint : Palette.muted }
        let trim = Color(red: 0x4A / 255, green: 0x5C / 255, blue: 0x52 / 255)
        let scrim = Color.black.opacity(0.32)
        func beam(_ a: CGPoint, _ b: CGPoint, _ c: Color, _ w: CGFloat) {
            var shadow = Path(); shadow.move(to: CGPoint(x: a.x + 0.009 * size.width, y: a.y + 0.013 * size.height)); shadow.addLine(to: CGPoint(x: b.x + 0.009 * size.width, y: b.y + 0.013 * size.height))
            ctx.stroke(shadow, with: .color(scrim), style: StrokeStyle(lineWidth: w, lineCap: .round))
            var path = Path(); path.move(to: a); path.addLine(to: b)
            ctx.stroke(path, with: .color(c), style: StrokeStyle(lineWidth: w, lineCap: .round))
            ctx.stroke(path, with: .color(Color.black.opacity(0.35)), style: StrokeStyle(lineWidth: w / 3, lineCap: .round))
        }
        func pad(_ a: CGPoint, _ b: CGPoint, _ c: CGPoint, _ d: CGPoint, _ col: Color) {
            var shape = Path(); shape.move(to: a); shape.addLine(to: b); shape.addLine(to: c); shape.addLine(to: d); shape.closeSubpath()
            ctx.fill(shape.offsetBy(dx: 0.014 * size.width, dy: 0.023 * size.height), with: .color(scrim))
            ctx.fill(shape, with: .linearGradient(Gradient(colors: [col, col.opacity(0.58)]), startPoint: a, endPoint: c))
        }
        func dot(_ c: CGPoint, _ r: CGFloat, _ col: Color) { ctx.fill(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: 2 * r, height: 2 * r)), with: .color(col)) }
        func seg(_ a: CGPoint, _ b: CGPoint, _ col: Color, _ w: CGFloat = 2) { var path = Path(); path.move(to: a); path.addLine(to: b); ctx.stroke(path, with: .color(col), lineWidth: w) }

        let upper = color("UPPER_PULLEYS"), chest = color("CHEST"), seat = color("SEAT"), leg = color("LEG_ATTACHMENT"), low = color("LOW_PULLEYS")
        let tower = Color(red: 0xC7 / 255, green: 0x35 / 255, blue: 0x3A / 255)
        seg(p(0.08, 0.94), p(0.92, 0.94), Palette.cardHighest, 1)
        pad(p(0.13, 0.86), p(0.87, 0.86), p(0.76, 0.92), p(0.24, 0.92), trim)
        beam(p(0.50, 0.10), p(0.50, 0.87), tower, 15)
        beam(p(0.19, 0.11), p(0.81, 0.11), upper, 9)

        for (left, bank) in [(true, leftRods), (false, rightRods)] {
            let dir: CGFloat = left ? -1 : 1
            for (i, rod) in bank.enumerated() {
                let on = selectedRods.contains(rod.id)
                let base = p(0.50 + dir * (0.075 + 0.013 * CGFloat(bank.count - 1 - i)), 0.77)
                let capX = rodCap(left, i, bank.count)
                let flex = on ? travel * 0.028 * dir : 0
                let cap = p(capX + flex, 0.30 + (on ? travel * 0.025 : 0))
                let bend = p((capX + 0.50) / 2 + flex, 0.55)
                var path = Path(); path.move(to: base); path.addQuadCurve(to: cap, control: bend)
                let col = on ? Palette.mint : trim
                ctx.stroke(path, with: .color(col), lineWidth: 2.5)
                dot(cap, 4, col)
                ctx.draw(Text("\(rod.nominalLb)").font(.system(size: 10)).foregroundStyle(col), at: p(capX, 0.265))
            }
            let x = 0.50 + dir * 0.29
            let wheel = p(x, 0.15)
            let grip = p(x, 0.22 + (selected == "UPPER_PULLEYS" ? travel * 0.08 : 0))
            dot(wheel, 6, upper)
            seg(wheel, grip, upper)
            beam(CGPoint(x: grip.x - 0.018 * size.width, y: grip.y), CGPoint(x: grip.x + 0.018 * size.width, y: grip.y), upper, 3)
            let lower = p(0.50 + dir * 0.22, 0.85)
            dot(lower, 6, low)
            if floorSeated {
                let handle = p(0.50 + dir * 0.18, 0.89 + travel * 0.035)
                seg(lower, handle, low); dot(handle, 4, low)
            }
        }
        beam(p(0.40, 0.39), p(0.60, 0.39), chest, 8)
        let chestTravel = selected == "CHEST" ? travel * 0.075 : 0
        for dir: CGFloat in [-1, 1] {
            let handle = p(0.50 + dir * 0.10, 0.42 + chestTravel)
            seg(CGPoint(x: handle.x, y: 0.39 * size.height), handle, chest); dot(handle, 4, chest)
        }
        pad(p(0.43, 0.43), p(0.57, 0.43), p(0.58, 0.60), p(0.42, 0.60), seat)
        pad(p(0.43, 0.62), p(0.57, 0.62), p(0.60, 0.67), p(0.40, 0.67), seat)
        let roller = 0.81 - (selected == "LEG_ATTACHMENT" ? travel * 0.095 : 0)
        beam(p(0.50, 0.68), p(0.50, roller), leg, 6)
        beam(p(0.42, roller), p(0.58, roller), leg, 10)
        if floorSeated { seg(p(0.35, 0.94), p(0.65, 0.94), Palette.mint, 4) }
    }
}
