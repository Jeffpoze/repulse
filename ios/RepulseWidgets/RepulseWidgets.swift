import ActivityKit
import AppIntents
import SwiftUI
import WidgetKit

@main
struct RepulseWidgetBundle: WidgetBundle {
    var body: some Widget {
        WorkoutLiveActivity()
    }
}

private let mint = Color(red: 0x55 / 255, green: 0xE6 / 255, blue: 0xB1 / 255)
private let lime = Color(red: 0xB8 / 255, green: 0xF4 / 255, blue: 0x3A / 255)
private let amber = Color(red: 0xFF / 255, green: 0x9F / 255, blue: 0x1C / 255)
private let coral = Color(red: 0xFF / 255, green: 0x5A / 255, blue: 0x5F / 255)
private let liveURL = URL(string: "repulse://live")!

private func activitySymbol(for kind: String, resting: Bool, paused: Bool) -> String {
    if paused { return "pause.fill" }
    if resting { return "timer" }
    switch kind {
    case "walk": return "figure.walk"
    case "run": return "figure.run"
    case "cycle": return "bicycle"
    case "bowflex": return "figure.strengthtraining.traditional"
    default: return "dumbbell.fill"
    }
}

/// Live timer on the Lock Screen and Dynamic Island; system Text(timerInterval:) ticks on its own
/// even while the phone is locked or another app is open, and restEnd > .now prevents stale rest UI.
struct WorkoutLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: WorkoutActivityAttributes.self) { context in
            let s = context.state
            let isResting = !s.paused && (s.restEnd.map { $0 > .now } ?? false)
            let accent = s.paused ? amber : (isResting ? amber : mint)

            VStack(spacing: 10) {
                HStack(spacing: 14) {
                    Controls(state: s, isResting: isResting)
                    VStack(alignment: .trailing, spacing: 2) {
                        HStack(spacing: 5) {
                            if s.fromWatch {
                                Image(systemName: "applewatch")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(.secondary)
                            }
                            Text(s.paused ? "Paused" : isResting ? "Rest" : context.attributes.title)
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(accent)
                                .lineLimit(1)
                        }
                        LiveTime(state: s, size: 42, restColor: amber, activeColor: .white)
                        HStack(spacing: 8) {
                            if let hr = s.heartRate {
                                HStack(spacing: 3) {
                                    Image(systemName: "heart.fill").font(.caption2)
                                    Text("\(hr)").font(.caption.weight(.semibold).monospacedDigit())
                                }
                                .foregroundStyle(coral)
                            }
                            if let dist = s.distanceText, !dist.isEmpty {
                                Text(dist)
                                    .font(.caption.weight(.semibold).monospacedDigit())
                                    .foregroundStyle(mint)
                            }
                            if !s.setLabel.isEmpty {
                                Text(s.setLabel)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .trailing)
                }

                if isResting, let end = s.restEnd, s.restTotalSec > 0 {
                    let start = end.addingTimeInterval(-Double(s.restTotalSec))
                    ProgressView(timerInterval: start...end, countsDown: true) {
                        EmptyView()
                    } currentValueLabel: {
                        EmptyView()
                    }
                    .tint(amber)
                    .frame(height: 4)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .activityBackgroundTint(.black)
            .activitySystemActionForegroundColor(.white)
            .widgetURL(liveURL)
        } dynamicIsland: { context in
            let s = context.state
            let isResting = !s.paused && (s.restEnd.map { $0 > .now } ?? false)
            let accent = s.paused ? amber : (isResting ? amber : mint)

            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    HStack(spacing: 6) {
                        Image(systemName: activitySymbol(for: s.cardKind, resting: isResting, paused: s.paused))
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(accent)
                        Text(isResting ? "Rest" : context.attributes.title)
                            .font(.headline)
                            .foregroundStyle(accent)
                            .lineLimit(1)
                    }
                }
                DynamicIslandExpandedRegion(.trailing) {
                    LiveTime(state: s, size: 22, restColor: amber, activeColor: .white)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(spacing: 8) {
                        HStack(spacing: 10) {
                            Controls(state: s, isResting: isResting)
                            Spacer()
                            VStack(alignment: .trailing, spacing: 2) {
                                if let hr = s.heartRate {
                                    HStack(spacing: 3) {
                                        Image(systemName: "heart.fill").font(.caption2)
                                        Text("\(hr) bpm").font(.caption.weight(.semibold).monospacedDigit())
                                    }
                                    .foregroundStyle(coral)
                                }
                                if let dist = s.distanceText, !dist.isEmpty {
                                    Text(dist)
                                        .font(.caption.weight(.semibold).monospacedDigit())
                                        .foregroundStyle(mint)
                                } else if !s.setLabel.isEmpty {
                                    Text(s.setLabel)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .lineLimit(1)
                                }
                                if s.fromWatch {
                                    Label("Apple Watch", systemImage: "applewatch")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }
                        if isResting, let end = s.restEnd, s.restTotalSec > 0 {
                            let start = end.addingTimeInterval(-Double(s.restTotalSec))
                            ProgressView(timerInterval: start...end, countsDown: true) {
                                EmptyView()
                            } currentValueLabel: {
                                EmptyView()
                            }
                            .tint(amber)
                            .frame(height: 3)
                        }
                    }
                    .padding(.top, 4)
                }
            } compactLeading: {
                CompactRingIcon(state: s, isResting: isResting, accent: accent)
            } compactTrailing: {
                CompactLiveTime(state: s, restColor: amber, activeColor: mint)
            } minimal: {
                CompactRingIcon(state: s, isResting: isResting, accent: accent)
            }
            .keylineTint(accent)
            .widgetURL(liveURL)
        }
    }
}

private struct CompactRingIcon: View {
    let state: WorkoutActivityAttributes.ContentState
    let isResting: Bool
    let accent: Color

    var body: some View {
        ZStack {
            if isResting, let end = state.restEnd, state.restTotalSec > 0 {
                let start = end.addingTimeInterval(-Double(state.restTotalSec))
                ProgressView(timerInterval: start...end, countsDown: true) {
                    EmptyView()
                } currentValueLabel: {
                    EmptyView()
                }
                .progressViewStyle(.circular)
                .tint(amber)
                .frame(width: 22, height: 22)
            } else {
                Circle()
                    .stroke(accent.opacity(0.32), lineWidth: 2.2)
                    .frame(width: 22, height: 22)
                Circle()
                    .trim(from: 0, to: state.paused ? 0.35 : 0.78)
                    .stroke(accent, style: StrokeStyle(lineWidth: 2.2, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                    .frame(width: 22, height: 22)
                Image(systemName: activitySymbol(for: state.cardKind, resting: isResting, paused: state.paused))
                    .font(.system(size: 9, weight: .bold))
                    .foregroundStyle(accent)
            }
        }
    }
}

private struct CompactLiveTime: View {
    let state: WorkoutActivityAttributes.ContentState
    let restColor: Color
    let activeColor: Color

    var body: some View {
        Group {
            if state.paused {
                Text(state.pausedElapsed)
                    .foregroundStyle(amber)
            } else if let end = state.restEnd, end > .now {
                Text(timerInterval: .now...end, countsDown: true)
                    .foregroundStyle(restColor)
            } else {
                Text(timerInterval: state.timerStart...Date.distantFuture, countsDown: false)
                    .foregroundStyle(activeColor)
            }
        }
        .font(.system(size: 14, weight: .bold, design: .rounded).monospacedDigit())
        .monospacedDigit()
        .frame(maxWidth: 58, alignment: .trailing)
    }
}

private struct Controls: View {
    let state: WorkoutActivityAttributes.ContentState
    let isResting: Bool

    var body: some View {
        HStack(spacing: 10) {
            ControlButton(
                action: state.paused ? WorkoutAction.resume : WorkoutAction.pause,
                symbol: state.paused ? "play.fill" : "pause.fill",
                label: state.paused ? "Resume workout" : "Pause workout",
                fg: amber,
                bg: amber.opacity(0.24)
            )
            if isResting {
                ControlButton(
                    action: WorkoutAction.skipRest,
                    symbol: "forward.end.fill",
                    label: "Skip rest",
                    fg: lime,
                    bg: lime.opacity(0.22)
                )
            }
            ControlButton(
                action: WorkoutAction.end,
                symbol: "xmark",
                label: "End workout",
                fg: .white,
                bg: Color.white.opacity(0.18)
            )
        }
    }
}

private struct ControlButton: View {
    let action: String
    let symbol: String
    let label: String
    let fg: Color
    let bg: Color

    var body: some View {
        Button(intent: WorkoutActionIntent(action)) {
            Image(systemName: symbol)
                .font(.system(size: 18, weight: .bold))
                .foregroundStyle(fg)
                .frame(width: 46, height: 46)
                .background(bg, in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

private struct LiveTime: View {
    let state: WorkoutActivityAttributes.ContentState
    let size: CGFloat
    let restColor: Color
    let activeColor: Color

    var body: some View {
        if state.paused {
            Text(state.pausedElapsed)
                .font(.system(size: size, weight: .semibold, design: .rounded).monospacedDigit())
                .foregroundStyle(amber)
                .multilineTextAlignment(.trailing)
        } else if let end = state.restEnd, end > .now {
            Text(timerInterval: .now...end, countsDown: true)
                .font(.system(size: size, weight: .semibold, design: .rounded).monospacedDigit())
                .foregroundStyle(restColor)
                .multilineTextAlignment(.trailing)
        } else {
            Text(timerInterval: state.timerStart...Date.distantFuture, countsDown: false)
                .font(.system(size: size, weight: .semibold, design: .rounded).monospacedDigit())
                .foregroundStyle(activeColor)
                .multilineTextAlignment(.trailing)
        }
    }
}
