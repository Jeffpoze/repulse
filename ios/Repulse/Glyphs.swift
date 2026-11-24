import SwiftUI

/// REPULSE's own activity and tab glyphs, the same drawings as on Android: thick rounded strokes on
/// a 24-unit grid.
enum Glyph { case walk, run, cycle, pushUp, wallPushUp, machine, custom, summary, workout, progress, play, pause, close, chevronUp, heart, plus, back, minus, star, flame, bolt, calendar, trophy, check }

struct GlyphIcon: View {
    let glyph: Glyph
    var color: Color = Palette.mint
    var size: CGFloat = 24

    var body: some View {
        Canvas { ctx, sz in
            let u = min(sz.width, sz.height) / 24
            draw(glyph, in: &ctx, u: u)
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private func draw(_ g: Glyph, in ctx: inout GraphicsContext, u: CGFloat) {
        let stroke = StrokeStyle(lineWidth: 2.4 * u, lineCap: .round, lineJoin: .round)
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * u, y: y * u) }
        func line(_ pts: (CGFloat, CGFloat)...) {
            var path = Path()
            path.move(to: p(pts[0].0, pts[0].1))
            for pt in pts.dropFirst() { path.addLine(to: p(pt.0, pt.1)) }
            ctx.stroke(path, with: .color(color), style: stroke)
        }
        func head(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat = 2.2) {
            ctx.fill(Path(ellipseIn: CGRect(x: (x - r) * u, y: (y - r) * u, width: 2 * r * u, height: 2 * r * u)), with: .color(color))
        }
        func ring(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat) {
            ctx.stroke(Path(ellipseIn: CGRect(x: (x - r) * u, y: (y - r) * u, width: 2 * r * u, height: 2 * r * u)), with: .color(color), style: stroke)
        }
        switch g {
        case .walk:
            head(13, 3.6); line((12.6, 7.5), (11.2, 14)); line((12.4, 9), (15.5, 12), (17.5, 12.4)); line((12.2, 8.6), (8.8, 11.6))
            line((11.2, 14), (14.4, 17.6), (14.2, 21.5)); line((11.2, 14), (9.6, 18), (6.8, 21.4))
        case .run, .workout:
            head(15, 3.6); line((14, 7.6), (11.4, 13.4)); line((13.6, 8.6), (17.6, 11), (20, 9.4)); line((13.4, 8.4), (9.2, 9.2), (7, 12))
            line((11.4, 13.4), (15.4, 16.2), (13.8, 21.4)); line((11.4, 13.4), (8.6, 17.4), (4.4, 17.8))
        case .cycle:
            ring(6, 16.4, 4.4); ring(18, 16.4, 4.4); head(15.6, 4)
            line((6, 16.4), (10.4, 10.2), (14.6, 10.4), (18, 16.4)); line((10.4, 10.2), (13, 7.4), (16.6, 9.4))
        case .pushUp:
            head(19.4, 9.6, 2); line((17.2, 11.2), (3.4, 15.6)); line((15.6, 11.8), (15.4, 18)); line((2.4, 20), (21.6, 20))
        case .wallPushUp:
            line((20.5, 2.5), (20.5, 21.5)); head(14.6, 5.4, 2); line((13.6, 8), (8.4, 20.8)); line((13.2, 9.4), (17.6, 11), (20.2, 9.6)); line((2.6, 21.5), (20.5, 21.5))
        case .machine:
            line((5, 21), (5, 3), (18, 3)); line((18, 3), (18, 7))
            var rod = Path(); rod.move(to: p(3, 20)); rod.addQuadCurve(to: p(6.6, 4.6), control: p(1, 11))
            ctx.stroke(rod, with: .color(color), style: stroke)
            line((9, 15), (17, 15)); line((13, 15), (13, 21)); line((2, 21), (22, 21))
        case .custom:
            line((4, 9), (4, 15)); line((7, 7), (7, 17)); line((7, 12), (17, 12)); line((17, 7), (17, 17)); line((20, 9), (20, 15))
        case .summary:
            ring(12, 12, 9.6); ring(12, 12, 5.8); head(12, 12, 2)
        case .progress:
            line((5, 20), (5, 13)); line((12, 20), (12, 6)); line((19, 20), (19, 10))
        case .play:
            var tri = Path(); tri.move(to: p(8, 5)); tri.addLine(to: p(19.5, 12)); tri.addLine(to: p(8, 19)); tri.closeSubpath()
            ctx.fill(tri, with: .color(color)); ctx.stroke(tri, with: .color(color), style: StrokeStyle(lineWidth: 2 * u, lineJoin: .round))
        case .pause:
            ctx.fill(Path(roundedRect: CGRect(x: 6.5 * u, y: 5 * u, width: 3.8 * u, height: 14 * u), cornerRadius: 1.2 * u), with: .color(color))
            ctx.fill(Path(roundedRect: CGRect(x: 13.7 * u, y: 5 * u, width: 3.8 * u, height: 14 * u), cornerRadius: 1.2 * u), with: .color(color))
        case .close: line((6, 6), (18, 18)); line((18, 6), (6, 18))
        case .chevronUp: line((6, 15), (12, 9), (18, 15))
        case .back: line((15, 5), (8, 12), (15, 19))
        case .plus: line((12, 5), (12, 19)); line((5, 12), (19, 12))
        case .minus: line((5, 12), (19, 12))
        case .check: line((5, 12.5), (10, 17.5), (19, 7))
        case .star: line((12, 4), (14.4, 9.5), (20, 9.8), (15.6, 13.6), (17, 19.5), (12, 16.3), (7, 19.5), (8.4, 13.6), (4, 9.8), (9.6, 9.5), (12, 4))
        case .flame: line((12, 20), (7.5, 16), (8, 11), (11, 7.5), (12, 4), (14, 9), (16.5, 11), (16.5, 16), (12, 20))
        case .bolt: line((13.5, 4), (7, 13), (12, 13), (10.5, 20), (17, 11), (12, 11), (13.5, 4))
        case .calendar:
            line((5, 7), (19, 7), (19, 19), (5, 19), (5, 7)); line((5, 11), (19, 11)); line((9, 4.5), (9, 8.5)); line((15, 4.5), (15, 8.5))
        case .trophy:
            line((8, 5), (16, 5), (16, 10), (12, 14), (8, 10), (8, 5)); line((12, 14), (12, 18)); line((8.5, 19), (15.5, 19))
            line((8, 7), (5, 7), (5, 9), (8, 11)); line((16, 7), (19, 7), (19, 9), (16, 11))
        case .heart:
            var h = Path()
            h.move(to: p(12, 20))
            h.addCurve(to: p(6.5, 5.6), control1: p(3, 14), control2: p(2, 8))
            h.addCurve(to: p(12, 7.6), control1: p(9, 4.4), control2: p(11, 5.6))
            h.addCurve(to: p(17.5, 5.6), control1: p(13, 5.6), control2: p(15, 4.4))
            h.addCurve(to: p(12, 20), control1: p(22, 8), control2: p(21, 14))
            h.closeSubpath()
            ctx.fill(h, with: .color(color))
        }
    }
}
