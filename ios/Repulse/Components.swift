import RepulseCore
import SwiftUI

// Exact SwiftUI port of Android's Design.kt, Motion.kt, Badges.kt, and Common.kt building blocks.

/// Green-tinted card gradient (surfaceContainerHigh -> surfaceContainer).
let cardGradient = LinearGradient(colors: [Palette.cardHigh, Palette.card], startPoint: .top, endPoint: .bottom)

/// Press scale effect matching Android's Modifier.pressable (0.965x spring).
struct PressableButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.965 : 1.0)
            .animation(.spring(response: 0.25, dampingFraction: 0.65), value: configuration.isPressed)
    }
}

struct PlayButton: View {
    let description: String
    var enabled = true
    var size: CGFloat = 60
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            GlyphIcon(glyph: .play, color: enabled ? Palette.onPrimary : Palette.muted, size: size * 0.46)
                .frame(width: size, height: size)
                .background(enabled ? Palette.mint : Palette.cardHighest, in: Circle())
        }
        .buttonStyle(PressableButtonStyle())
        .disabled(!enabled)
        .accessibilityLabel(description)
    }
}

struct CircleButton: View {
    let glyph: Glyph
    let description: String
    var size: CGFloat = 60
    var tint: Color = Palette.mint
    var background: Color = Palette.cardHighest
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            GlyphIcon(glyph: glyph, color: tint, size: size * 0.42)
                .frame(width: size, height: size)
                .background(background, in: Circle())
        }
        .buttonStyle(PressableButtonStyle())
        .accessibilityLabel(description)
    }
}

/// Pulsing 10pt live indicator (Android's LiveDot).
struct LiveDot: View {
    var color: Color = Palette.mint
    @State private var pulse = false
    var body: some View {
        Circle()
            .fill(color)
            .frame(width: 10, height: 10)
            .opacity(pulse ? 1.0 : 0.35)
            .onAppear {
                withAnimation(.easeInOut(duration: 0.9).repeatForever(autoreverses: true)) {
                    pulse = true
                }
            }
    }
}

/// A rounded option inside an activity card; selected ones glow mint.
struct OptionTile: View {
    let label: String
    var detail: String?
    let selected: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Text(label).font(.subheadline.weight(.semibold)).foregroundStyle(selected ? Palette.mint : Palette.muted).lineLimit(1)
                if let detail { Text(detail).font(.caption).foregroundStyle(Palette.muted).lineLimit(1) }
            }
            .frame(maxWidth: .infinity, minHeight: 64)
            .padding(.horizontal, 12)
            .background(selected ? Palette.mintDeep : Palette.cardHigh, in: RoundedRectangle(cornerRadius: 20))
        }
        .buttonStyle(PressableButtonStyle())
        .animation(.easeInOut(duration: 0.22), value: selected)
        .accessibilityLabel(label + (detail.map { ", \($0)" } ?? "") + (selected ? ", selected" : ""))
    }
}

/// Quick action tile on Summary -> More (Android's ActionTile).
struct ActionTile: View {
    let title: String
    let subtitle: String
    var enabled = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(enabled ? Palette.text : Palette.muted).lineLimit(1)
                Text(subtitle).font(.caption).foregroundStyle(Palette.muted).lineLimit(2)
            }
            .frame(maxWidth: .infinity, minHeight: 76, alignment: .leading)
            .padding(14)
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 18))
            .overlay(RoundedRectangle(cornerRadius: 18).stroke(Palette.outlineVariant, lineWidth: 1))
        }
        .buttonStyle(PressableButtonStyle())
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.55)
    }
}

/// Live state on the card of the running workout.
struct LiveCard {
    let elapsed: String
    let paused: Bool
    let detail: String?
    let onPauseResume: () -> Void
    let onEnd: () -> Void
    let onOpen: () -> Void
}

/// A big activity card: glyph, title, play button and options underneath (Android's ActivityCard).
struct ActivityCard<Content: View>: View {
    let glyph: Glyph
    let title: String
    var subtitle: String?
    var playEnabled = true
    var live: LiveCard?
    let onPlay: () -> Void
    @ViewBuilder var content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 10) {
                    GlyphIcon(glyph: glyph, color: Palette.mint, size: 44)
                    Text(title).font(.title2.bold()).foregroundStyle(Palette.text)
                    if let live {
                        HStack(spacing: 8) {
                            if !live.paused { LiveDot() }
                            Text(live.paused ? "PAUSED" : "LIVE").font(.caption2.weight(.bold)).foregroundStyle(Palette.mint)
                            Text(live.elapsed).font(.number(22)).foregroundStyle(Palette.mint)
                        }
                        if let d = live.detail { Text(d).font(.subheadline).foregroundStyle(Palette.muted) }
                    } else if let subtitle {
                        Text(subtitle).font(.subheadline).foregroundStyle(Palette.muted)
                    }
                }
                Spacer()
                if let live {
                    VStack(spacing: 10) {
                        CircleButton(glyph: live.paused ? .play : .pause, description: live.paused ? "Resume \(title)" : "Pause \(title)", size: 56, tint: Palette.mint, action: live.onPauseResume)
                        CircleButton(glyph: .close, description: "End \(title)", size: 56, tint: Palette.coral, action: live.onEnd)
                    }
                } else {
                    PlayButton(description: "Start \(title)", enabled: playEnabled, action: onPlay)
                }
            }
            if let live {
                Text("Tap to open the live workout").font(.caption).foregroundStyle(Palette.muted)
                    .contentShape(Rectangle()).onTapGesture(perform: live.onOpen)
            } else {
                content()
            }
        }
        .padding(20)
        .background(live != nil ? AnyShapeStyle(LinearGradient(colors: [Palette.mintDeep, Palette.card], startPoint: .top, endPoint: .bottom)) : AnyShapeStyle(cardGradient), in: RoundedRectangle(cornerRadius: 30))
        .overlay(RoundedRectangle(cornerRadius: 30).stroke(live != nil ? Palette.mint.opacity(0.6) : .clear, lineWidth: 1.5))
        .contentShape(RoundedRectangle(cornerRadius: 30))
        .onTapGesture { live?.onOpen() }
    }
}

extension ActivityCard where Content == EmptyView {
    init(glyph: Glyph, title: String, subtitle: String?, playEnabled: Bool = true, live: LiveCard? = nil, onPlay: @escaping () -> Void) {
        self.init(glyph: glyph, title: title, subtitle: subtitle, playEnabled: playEnabled, live: live, onPlay: onPlay) { EmptyView() }
    }
}

/// − value + with a label, as in Android's CardStepper.
struct CardStepper: View {
    let label: String
    @Binding var value: Int
    let range: ClosedRange<Int>
    var step = 1
    var format: (Int) -> String = { "\($0)" }
    var big = false

    var body: some View {
        HStack(spacing: 0) {
            round("minus", "Less \(label)") { value = max(range.lowerBound, value - step) }
            Spacer(minLength: 4)
            VStack(spacing: 0) {
                Text(format(value)).font(.number(big ? 28 : 22)).foregroundStyle(Palette.mint).lineLimit(1).minimumScaleFactor(0.6)
                Text(label).font(.caption).foregroundStyle(Palette.muted).lineLimit(1)
            }
            Spacer(minLength: 4)
            round("plus", "More \(label)") { value = min(range.upperBound, value + step) }
        }
        .padding(8)
        .background(Palette.mintDeep.opacity(0.55), in: RoundedRectangle(cornerRadius: 20))
        .sensoryFeedback(.selection, trigger: value)
    }

    private func round(_ symbol: String, _ a11y: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.headline).foregroundStyle(Palette.text)
                .frame(width: big ? 52 : 40, height: big ? 52 : 40)
                .background(Palette.cardHighest.opacity(0.85), in: Circle())
        }
        .buttonStyle(PressableButtonStyle())
        .accessibilityLabel(a11y)
    }
}

/// Number with − / + on the workout screens (Android's NumberStepper).
struct NumberStepper: View {
    let label: String
    @Binding var value: Int
    var step = 1
    var min = 0
    var max = 99999
    var body: some View {
        HStack {
            Text(label).font(.subheadline).foregroundStyle(Palette.muted)
            Spacer()
            Button { value = Swift.max(min, value - step) } label: { stepIcon("minus") }.accessibilityLabel("Less \(label)")
            Text(value > 0 || min == 0 ? "\(value)" : "—").font(.number(26)).foregroundStyle(Palette.text).frame(minWidth: 56)
            Button { value = Swift.min(max, value + step) } label: { stepIcon("plus") }.accessibilityLabel("More \(label)")
        }
        .sensoryFeedback(.selection, trigger: value)
    }
    private func stepIcon(_ s: String) -> some View {
        Image(systemName: s).font(.headline).foregroundStyle(Palette.mint).frame(width: 48, height: 48).background(Palette.cardHighest, in: Circle())
    }
}

/// Stat tile matching Android's Design.kt StatTile (medium 18pt, cardHigh surface).
struct StatTile: View {
    let value: String
    var unit: String = ""
    let label: String
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(value).font(.number(28)).foregroundStyle(Palette.text).lineLimit(1).minimumScaleFactor(0.6)
                if !unit.isEmpty { Text(unit).font(.caption.weight(.semibold)).foregroundStyle(Palette.muted) }
            }
            Text(label).font(.caption).foregroundStyle(Palette.muted).lineLimit(1).minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 18))
        .accessibilityElement(children: .combine)
    }
}

struct Panel<Content: View>: View {
    var highlight = false
    @ViewBuilder var content: () -> Content
    var body: some View {
        VStack(alignment: .leading, spacing: 10, content: content)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(18)
            .background(
                highlight
                    ? AnyShapeStyle(LinearGradient(colors: [Palette.mintDeep, Palette.card], startPoint: .topLeading, endPoint: .bottomTrailing))
                    : AnyShapeStyle(Palette.card),
                in: RoundedRectangle(cornerRadius: 24)
            )
            .overlay(RoundedRectangle(cornerRadius: 24).stroke(highlight ? Palette.mint.opacity(0.55) : Palette.outlineVariant, lineWidth: 1))
    }
}

struct Hint: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).font(.footnote).foregroundStyle(Palette.muted).fixedSize(horizontal: false, vertical: true) }
}

struct SectionTitle: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).font(.headline).foregroundStyle(Palette.text).accessibilityAddTraits(.isHeader) }
}

struct Eyebrow: View {
    let text: String
    var accent = false
    init(_ text: String, accent: Bool = false) { self.text = text; self.accent = accent }
    var body: some View {
        Text(text.uppercased())
            .font(.system(size: 11, weight: .semibold))
            .kerning(1.4)
            .foregroundStyle(accent ? Palette.mint : Palette.muted)
            .accessibilityAddTraits(.isHeader)
    }
}

struct Tag: View {
    let text: String
    var accent = false
    var body: some View {
        Text(text).font(.caption.weight(.semibold))
            .foregroundStyle(accent ? Palette.onPrimaryContainer : Palette.muted)
            .padding(.horizontal, 10).padding(.vertical, 4)
            .background(accent ? Palette.mintDeep : Palette.cardHighest, in: Capsule())
    }
}

/// Android's FilterChip: outlined, with a check when selected.
struct Chip: View {
    let label: String
    let selected: Bool
    var check = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if selected && check { Image(systemName: "checkmark").font(.caption.bold()) }
                Text(label).font(.subheadline.weight(selected ? .semibold : .regular)).lineLimit(1)
            }
            .foregroundStyle(selected ? Palette.text : Palette.muted)
            .padding(.horizontal, 11).frame(minHeight: 36)
            .background(selected ? Palette.cardHighest : .clear, in: RoundedRectangle(cornerRadius: 10))
            .overlay(RoundedRectangle(cornerRadius: 10).stroke(selected ? .clear : Palette.line, lineWidth: 1))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// Wrapping row of chips (Android's FlowRow).
struct FlowLayout: Layout {
    var spacing: CGFloat = 8
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 360
        var x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0
        for v in subviews {
            let s = v.sizeThatFits(.unspecified)
            if x + s.width > width, x > 0 { x = 0; y += row + spacing; row = 0 }
            x += s.width + spacing; row = max(row, s.height)
        }
        return CGSize(width: width, height: y + row)
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, row: CGFloat = 0
        for v in subviews {
            let s = v.sizeThatFits(.unspecified)
            if x + s.width > bounds.maxX, x > bounds.minX { x = bounds.minX; y += row + spacing; row = 0 }
            v.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(s))
            x += s.width + spacing; row = max(row, s.height)
        }
    }
}

/// Circular progress ring (Android's ProgressRing).
struct ProgressRing: View {
    let fraction: Double
    var size: CGFloat = 120
    var stroke: CGFloat = 12
    var color: Color = Palette.mint
    var body: some View {
        ZStack {
            Circle().stroke(Palette.cardHighest, lineWidth: stroke)
            Circle()
                .trim(from: 0, to: min(1, max(0, fraction)))
                .rotation(.degrees(-90))
                .stroke(color, style: StrokeStyle(lineWidth: stroke, lineCap: .round))
                .animation(.easeOut(duration: 0.9), value: fraction)
        }
        .frame(width: size, height: size)
    }
}

/// Concentric activity rings matching Android's ActivityRings (132pt, 16pt stroke, 4pt gap).
struct ActivityRings: View {
    let fractions: [Double]
    let colors: [Color]
    var size: CGFloat = 132
    var stroke: CGFloat = 16

    var body: some View {
        ZStack {
            ForEach(Array(fractions.enumerated()), id: \.offset) { idx, frac in
                let inset = CGFloat(idx) * (stroke + 4)
                let color = colors[idx % colors.count]
                let clamped = max(0, frac)
                Circle()
                    .stroke(color.opacity(0.18), lineWidth: stroke)
                    .padding(inset)
                Circle()
                    .trim(from: 0, to: min(1, clamped))
                    .rotation(.degrees(-90))
                    .stroke(color, style: StrokeStyle(lineWidth: stroke, lineCap: .round))
                    .padding(inset)
                    .animation(.easeOut(duration: 0.9), value: clamped)
                if clamped > 1 {
                    Circle()
                        .trim(from: 0, to: min(1, clamped - 1))
                        .rotation(.degrees(-90))
                        .stroke(color.opacity(0.75), style: StrokeStyle(lineWidth: stroke, lineCap: .round))
                        .padding(inset)
                }
            }
        }
        .frame(width: size, height: size)
    }
}

struct RingStat: View {
    let label: String
    let value: String
    var unit: String = ""
    let color: Color
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(label).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.text)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(value).font(.number(26)).foregroundStyle(color)
                if !unit.isEmpty {
                    Text(unit.uppercased()).font(.system(size: 13, weight: .bold)).foregroundStyle(color)
                }
            }
        }
    }
}

/// Mon–Sun week strip matching Android's WeekStrip (30pt dots, 2pt mint border on today).
struct WeekStrip: View {
    let trained: Set<Int> // 1=Mon .. 7=Sun
    let today: Int        // 1=Mon .. 7=Sun
    private let labels = ["M", "T", "W", "T", "F", "S", "S"]

    var body: some View {
        HStack {
            ForEach(1...7, id: \.self) { dow in
                let done = trained.contains(dow)
                let isToday = dow == today
                VStack(spacing: 6) {
                    ZStack {
                        Circle()
                            .fill(done ? Palette.mint : Palette.cardHighest)
                            .frame(width: 30, height: 30)
                        if isToday {
                            Circle().stroke(Palette.mint, lineWidth: 2).frame(width: 30, height: 30)
                        }
                        if done {
                            Text("✓").font(.caption.bold()).foregroundStyle(Palette.onPrimary)
                        }
                    }
                    Text(labels[dow - 1])
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(isToday ? Palette.mint : Palette.muted)
                }
                if dow < 7 { Spacer(minLength: 4) }
            }
        }
    }
}

/// 2-column muscle coverage bars matching Android's MuscleCoverage.
struct MuscleCoverageView: View {
    let muscles: [SummaryMuscle]
    var body: some View {
        let maxSets = max(1, Int(muscles.map(\.sets).max() ?? 1))
        LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
            ForEach(muscles, id: \.name) { m in
                let count = Int(m.sets)
                let frac = count == 0 ? 0.0 : min(1.0, max(0.08, Double(count) / Double(maxSets)))
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text(m.name).font(.subheadline).foregroundStyle(Palette.text).lineLimit(1)
                        Spacer()
                        Text(count == 0 ? "—" : "\(count)")
                            .font(.subheadline.weight(.bold).monospacedDigit())
                            .foregroundStyle(count > 0 ? Palette.mint : Palette.muted)
                    }
                    GeometryReader { geo in
                        ZStack(alignment: .leading) {
                            RoundedRectangle(cornerRadius: 2).fill(Palette.cardHighest)
                            if count > 0 {
                                RoundedRectangle(cornerRadius: 2)
                                    .fill(Palette.mint.opacity(0.35 + 0.65 * frac))
                                    .frame(width: geo.size.width * frac)
                            }
                        }
                    }
                    .frame(height: 4)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 12))
            }
        }
    }
}

/// Recent workout row matching Android's RecentWorkoutRow (52pt icon circle, 28pt number + MIN/SETS, date).
struct RecentWorkoutRow: View {
    let workout: HistoryItem
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                GlyphIcon(glyph: glyphForTitle(workout.title), color: Palette.mint, size: 28)
                    .frame(width: 52, height: 52)
                    .background(Palette.mintDeep, in: Circle())
                VStack(alignment: .leading, spacing: 4) {
                    Text(workout.title).font(.headline).foregroundStyle(Palette.text).lineLimit(1)
                    HStack(alignment: .firstTextBaseline) {
                        if workout.sets == 0 {
                            let mins = max(1, Int(workout.activeSeconds / 60))
                            Text("\(mins)").font(.number(28)).foregroundStyle(Palette.mint)
                            Text("MIN").font(.system(size: 13, weight: .bold)).foregroundStyle(Palette.mint)
                        } else {
                            Text("\(workout.sets)").font(.number(28)).foregroundStyle(Palette.mint)
                            Text("SETS").font(.system(size: 13, weight: .bold)).foregroundStyle(Palette.mint)
                        }
                        Spacer()
                        Text(workout.date, format: .dateTime.weekday(.abbreviated).day().month(.abbreviated))
                            .font(.caption.weight(.medium))
                            .foregroundStyle(Palette.muted)
                    }
                }
            }
            .padding(16)
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 24))
            .overlay(RoundedRectangle(cornerRadius: 24).stroke(Palette.outlineVariant, lineWidth: 1))
        }
        .buttonStyle(PressableButtonStyle())
    }
}

func glyphForTitle(_ title: String) -> Glyph {
    let lower = title.lowercased()
    if lower.contains("walk") { return .walk }
    if lower.contains("run") { return .run }
    if lower.contains("cycl") { return .cycle }
    if lower.contains("wall") { return .wallPushUp }
    if lower.contains("push") { return .pushUp }
    if lower.contains("bowflex") || lower.contains("pr3000") { return .machine }
    return .custom
}

/// Android's BurnRuler: 0..20 cal/min tick-marked track with mint fill and white knob.
struct BurnRuler: View {
    let rate: Double
    let measured: Bool

    var body: some View {
        Panel {
            HStack(alignment: .firstTextBaseline) {
                Text("Burn rate").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.muted)
                Spacer()
                if rate >= 0 {
                    Text(String(format: "%.1f", rate)).font(.number(28)).foregroundStyle(Palette.text)
                    Text(measured ? "cal/min" : "cal/min · est.").font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
                } else {
                    Text("—").font(.number(28)).foregroundStyle(Palette.muted)
                    Text("cal/min").font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
                }
            }
            let fraction = rate > 0 ? min(1.0, max(0.0, rate / 20.0)) : 0.0
            GeometryReader { geo in
                let w = geo.size.width
                ZStack(alignment: .leading) {
                    Capsule().fill(Palette.cardHighest).frame(height: 10)
                    if fraction > 0 {
                        Capsule().fill(Palette.mint).frame(width: max(10, w * fraction), height: 10)
                        Circle().fill(Color.white).frame(width: 14, height: 14)
                            .offset(x: min(w - 14, max(0, w * fraction - 7)))
                    }
                }
            }
            .frame(height: 14)

            HStack(alignment: .top, spacing: 0) {
                ForEach(0...20, id: \.self) { tick in
                    VStack(spacing: 3) {
                        Rectangle()
                            .fill(tick % 5 == 0 ? Palette.muted : Palette.line)
                            .frame(width: tick % 5 == 0 ? 1.5 : 1, height: tick % 5 == 0 ? 8 : 4)
                        if tick % 5 == 0 {
                            Text("\(tick)").font(.caption2.monospacedDigit()).foregroundStyle(Palette.muted)
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .accessibilityHidden(true)
        }
    }
}

/// Android's SheetAction pill inside the expandable TimerPill.
struct SheetAction: View {
    let label: String
    let glyph: Glyph
    var destructive = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 10) {
                GlyphIcon(glyph: glyph, color: destructive ? Palette.coral : Palette.text, size: 22)
                Text(label).font(.headline).foregroundStyle(destructive ? Palette.coral : Palette.text)
            }
            .frame(maxWidth: .infinity, minHeight: 60)
            .background(destructive ? Palette.coral.opacity(0.16) : Palette.cardHighest, in: RoundedRectangle(cornerRadius: 30))
        }
        .buttonStyle(PressableButtonStyle())
    }
}

/// Android's floating expandable TimerPill for the live workout screen.
struct TimerPill<SheetContent: View>: View {
    let timerStart: Date
    let paused: Bool
    let pausedText: String
    @Binding var expanded: Bool
    let onPauseResume: () -> Void
    @ViewBuilder var sheetContent: () -> SheetContent

    var body: some View {
        VStack(spacing: 10) {
            Capsule()
                .fill(Palette.muted.opacity(0.5))
                .frame(width: 44, height: 5)
                .padding(.top, 2)
                .onTapGesture { withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) { expanded.toggle() } }

            HStack(spacing: 10) {
                CircleButton(
                    glyph: paused ? .play : .pause,
                    description: paused ? "Resume workout" : "Pause workout",
                    size: 60,
                    tint: Palette.mint,
                    action: onPauseResume
                )
                Spacer(minLength: 4)
                StopwatchText(timerStart: timerStart, paused: paused, pausedText: pausedText)
                Spacer(minLength: 4)
                CircleButton(
                    glyph: expanded ? .close : .chevronUp,
                    description: expanded ? "Close workout actions" : "More workout actions",
                    size: 60,
                    tint: Palette.text
                ) {
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) { expanded.toggle() }
                }
            }

            if expanded {
                VStack(spacing: 10) {
                    sheetContent()
                }
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .padding(10)
        .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 34))
        .shadow(color: .black.opacity(0.55), radius: 18, y: 6)
        .padding(.horizontal, 12)
        .padding(.bottom, 8)
    }
}

/// Frame-accurate stopwatch matching Android's StopwatchText (H:MM:SS or MM:SS.cc).
struct StopwatchText: View {
    let timerStart: Date
    let paused: Bool
    let pausedText: String

    var body: some View {
        if paused {
            Text(pausedText)
                .font(.number(34))
                .foregroundStyle(Palette.muted)
        } else {
            TimelineView(.periodic(from: .now, by: 0.05)) { context in
                let ms = max(0, Int(context.date.timeIntervalSince(timerStart) * 1000))
                Text(formatStopwatch(ms))
                    .font(.number(34))
                    .foregroundStyle(Palette.mint)
            }
        }
    }

    private func formatStopwatch(_ ms: Int) -> String {
        let totalSec = ms / 1000
        let h = totalSec / 3600
        let m = (totalSec % 3600) / 60
        let s = totalSec % 60
        if h > 0 { return String(format: "%d:%02d:%02d", h, m, s) }
        let cc = (ms % 1000) / 10
        return String(format: "%02d:%02d.%02d", m, s, cc)
    }
}

// MARK: - Badges (Android Badges.kt parity)

struct HexShape: Shape {
    func path(in rect: CGRect) -> Path {
        let cx = rect.midX, cy = rect.midY
        let r = min(rect.width, rect.height) / 2
        var path = Path()
        for i in 0..<6 {
            let angle = (-90.0 + Double(i) * 60.0) * .pi / 180.0
            let pt = CGPoint(x: cx + r * CGFloat(cos(angle)), y: cy + r * CGFloat(sin(angle)))
            if i == 0 { path.move(to: pt) } else { path.addLine(to: pt) }
        }
        path.closeSubpath()
        return path
    }
}

struct HexBadgeView: View {
    let badge: BadgeItem
    var size: CGFloat = 62

    var body: some View {
        let (light, dark) = colors(for: badge.color, unlocked: badge.unlocked)
        ZStack {
            HexShape()
                .fill(LinearGradient(colors: [light, dark], startPoint: .top, endPoint: .bottom))
            HexShape()
                .scale(0.84)
                .stroke(Color.white.opacity(badge.unlocked ? 0.35 : 0.15), lineWidth: max(1.5, size * 0.03))
            if badge.unlocked {
                GlyphIcon(glyph: glyph(for: badge.icon), color: .white, size: size * 0.42)
            } else {
                Text("?").font(.number(size * 0.36)).foregroundStyle(Color.white.opacity(0.55))
            }
        }
        .frame(width: size, height: size)
    }

    private func colors(for name: String, unlocked: Bool) -> (Color, Color) {
        guard unlocked else {
            return (Color(red: 0x6E/255, green: 0x73/255, blue: 0x78/255), Color(red: 0x3A/255, green: 0x3E/255, blue: 0x42/255))
        }
        switch name {
        case "GOLD": return (Color(red: 0xFF/255, green: 0xD3/255, blue: 0x6B/255), Color(red: 0xC9/255, green: 0x8A/255, blue: 0x12/255))
        case "ORANGE": return (Color(red: 0xFF/255, green: 0x9A/255, blue: 0x4D/255), Color(red: 0xE2/255, green: 0x57/255, blue: 0x1B/255))
        case "PINK": return (Color(red: 0xFF/255, green: 0x6F/255, blue: 0x91/255), Color(red: 0xD6/255, green: 0x2A/255, blue: 0x5B/255))
        case "GREEN": return (Color(red: 0x8B/255, green: 0xE3/255, blue: 0x6B/255), Color(red: 0x3F/255, green: 0xA3/255, blue: 0x3A/255))
        case "BLUE": return (Color(red: 0x6B/255, green: 0xB6/255, blue: 0xFF/255), Color(red: 0x2F/255, green: 0x6F/255, blue: 0xE0/255))
        case "PURPLE": return (Color(red: 0xB8/255, green: 0x8C/255, blue: 0xFF/255), Color(red: 0x74/255, green: 0x46/255, blue: 0xD6/255))
        default: return (Color(red: 0x7F/255, green: 0xF0/255, blue: 0xC8/255), Color(red: 0x1F/255, green: 0xAE/255, blue: 0x82/255))
        }
    }

    private func glyph(for icon: String) -> Glyph {
        switch icon {
        case "STAR": .star
        case "FLAME": .flame
        case "BOLT": .bolt
        case "CALENDAR": .calendar
        case "TROPHY": .trophy
        case "HEART": .heart
        case "MACHINE": .machine
        case "WALK": .walk
        default: .check
        }
    }
}

struct BadgeRowView: View {
    let badges: [BadgeItem]
    let onTap: (BadgeItem) -> Void
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(alignment: .top, spacing: 10) {
                ForEach(badges, id: \.id) { b in
                    Button { onTap(b) } label: {
                        VStack(spacing: 6) {
                            HexBadgeView(badge: b, size: 72)
                            Text(b.title).font(.caption.weight(.semibold)).foregroundStyle(Palette.text)
                                .multilineTextAlignment(.center).lineLimit(2)
                            if b.latestEpochMs > 0 {
                                Text(Date(timeIntervalSince1970: Double(b.latestEpochMs) / 1000), format: .dateTime.day().month(.abbreviated))
                                    .font(.caption2).foregroundStyle(Palette.muted)
                            }
                        }
                        .frame(width: 96)
                    }
                    .buttonStyle(PressableButtonStyle())
                }
            }
        }
    }
}

struct BadgeDetailSheet: View {
    let badge: BadgeItem
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        VStack(spacing: 14) {
            HexBadgeView(badge: badge, size: 140).padding(.top, 24)
            if badge.unlocked {
                let date = Date(timeIntervalSince1970: Double(badge.latestEpochMs) / 1000)
                let note = badge.times > 1 ? "Earned \(badge.times)× · latest \(date.formatted(date: .abbreviated, time: .omitted))" : "Earned \(date.formatted(date: .abbreviated, time: .omitted))"
                Tag(text: note, accent: true)
            } else {
                Tag(text: "Locked")
            }
            Text(badge.title).font(.title2.bold()).foregroundStyle(Palette.text)
            Text(badge.description_).font(.body).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
            if !badge.progress.isEmpty {
                Hint(badge.progress)
            }
            Spacer(minLength: 8)
            Button("Close") { dismiss() }.buttonStyle(FilledButton())
        }
        .padding(24)
        .presentationDetents([.height(420)])
        .presentationBackground(Palette.card)
    }
}

/// Android's CelebrationDialog modal when finishing a workout earns new badges.
struct CelebrationOverlay: View {
    let badges: [BadgeItem]
    let records: [String]
    let onDismiss: () -> Void

    var body: some View {
        ZStack {
            Color.black.opacity(0.75).ignoresSafeArea().onTapGesture(perform: onDismiss)
            VStack(spacing: 16) {
                Text(badges.count > 1 ? "\(badges.count) new achievements!" : badges.count == 1 ? "New achievement!" : "New personal best!")
                    .font(.title2.bold()).foregroundStyle(Palette.text)
                if badges.count == 1, let only = badges.first {
                    HexBadgeView(badge: only, size: 130)
                    Text(only.title).font(.headline).foregroundStyle(Palette.mint)
                    Text(only.description_).font(.subheadline).foregroundStyle(Palette.muted).multilineTextAlignment(.center)
                } else if badges.count > 1 {
                    BadgeRowView(badges: badges) { _ in }
                }
                ForEach(records, id: \.self) { rec in
                    Tag(text: rec, accent: true)
                }
                Button("Nice!", action: onDismiss).buttonStyle(FilledButton())
            }
            .padding(24)
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 28))
            .overlay(RoundedRectangle(cornerRadius: 28).stroke(Palette.mint.opacity(0.5), lineWidth: 1))
            .padding(24)
        }
    }
}

/// "Ready -> 3 -> 2 -> 1" with a ring that sweeps closed. Tap to skip; the corner button cancels.
struct ReadyCountdown: View {
    let title: String
    let glyph: Glyph
    let onDone: () -> Void
    let onCancel: () -> Void
    @State private var label = "Ready"
    @State private var ring: CGFloat = 0
    @State private var finished = false

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color.black.ignoresSafeArea()
            VStack(spacing: 20) {
                ZStack {
                    Circle().stroke(Palette.mint.opacity(0.18), lineWidth: 20)
                    Circle().trim(from: 0, to: ring).rotation(.degrees(-90))
                        .stroke(AngularGradient(colors: [Palette.mint, Palette.lime, Palette.mint], center: .center), style: StrokeStyle(lineWidth: 20, lineCap: .round))
                    Text(label).font(.number(label == "Ready" ? 44 : 110)).foregroundStyle(Palette.text).id(label)
                        .transition(.scale(scale: 1.4).combined(with: .opacity))
                }
                .frame(width: 260, height: 260)
                Text(title).font(.title2.bold()).foregroundStyle(Palette.text)
                Text("Tap to skip").font(.subheadline).foregroundStyle(Palette.muted)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            Button(action: onCancel) {
                GlyphIcon(glyph: glyph, color: Palette.mint, size: 28).frame(width: 52, height: 52).background(Palette.mintDeep, in: Circle())
            }
            .padding(20)
            .accessibilityLabel("Cancel \(title)")
        }
        .contentShape(Rectangle())
        .onTapGesture { finish() }
        .task {
            withAnimation(.linear(duration: 3.2)) { ring = 1 }
            try? await Task.sleep(for: .milliseconds(800))
            for n in [3, 2, 1] {
                if finished { return }
                withAnimation(.easeOut(duration: 0.2)) { label = "\(n)" }
                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                try? await Task.sleep(for: .milliseconds(800))
            }
            UIImpactFeedbackGenerator(style: .heavy).impactOccurred()
            finish()
        }
    }

    private func finish() { if !finished { finished = true; onDone() } }
}
