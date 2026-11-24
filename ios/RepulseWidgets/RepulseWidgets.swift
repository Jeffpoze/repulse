import ActivityKit
import AppIntents
import SwiftUI
import WidgetKit

@main
struct RepulseWidgets: WidgetBundle {
    var body: some Widget { WorkoutLiveActivity() }
}

private let mint = Color(red: 0x55 / 255, green: 0xE6 / 255, blue: 0xB1 / 255)
private let lime = Color(red: 0xB8 / 255, green: 0xF4 / 255, blue: 0x3A / 255)
private let coral = Color(red: 1, green: 0x77 / 255, blue: 0x7A / 255)

/// The big running time, or the rest counting down, as the system draws it (it ticks on its own).
private struct LiveTime: View {
    let state: WorkoutActivityAttributes.ContentState
    var size: CGFloat
    var body: some View {
        if let end = state.restEnd, !state.paused, end > .now {
            Text(timerInterval: Date.now...end, countsDown: true)
                .font(.system(size: size, weight: .bold, design: .rounded)).monospacedDigit().foregroundStyle(lime)
        } else if state.paused {
            Text(state.pausedElapsed).font(.system(size: size, weight: .bold, design: .rounded)).monospacedDigit().foregroundStyle(.gray)
        } else {
            Text(timerInterval: state.timerStart...Date.distantFuture, countsDown: false)
                .font(.system(size: size, weight: .bold, design: .rounded)).monospacedDigit().foregroundStyle(.white)
        }
    }
}

private struct ControlButton: View {
    let symbol: String
    let action: String
    var tint: Color = .white
    var body: some View {
        Button(intent: WorkoutActionIntent(action)) {
            Image(systemName: symbol).font(.system(size: 20, weight: .bold)).foregroundStyle(tint)
                .frame(width: 48, height: 48).background(tint.opacity(0.2), in: Circle())
        }.buttonStyle(.plain)
    }
}

private struct Controls: View {
    let state: WorkoutActivityAttributes.ContentState
    var body: some View {
        HStack(spacing: 10) {
            ControlButton(symbol: state.paused ? "play.fill" : "pause.fill", action: state.paused ? WorkoutAction.resume : WorkoutAction.pause, tint: .orange)
            if state.restEnd != nil && !state.paused {
                ControlButton(symbol: "forward.end.fill", action: WorkoutAction.skipRest, tint: lime)
            }
            ControlButton(symbol: "xmark", action: WorkoutAction.end)
        }
    }
}

struct WorkoutLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: WorkoutActivityAttributes.self) { context in
            // Lock screen: controls on the left, the big timer on the right (like the Clock app's timer).
            HStack(alignment: .center) {
                Controls(state: context.state)
                Spacer()
                VStack(alignment: .trailing, spacing: 0) {
                    Text(context.state.restEnd != nil && !context.state.paused ? "Rest" : context.state.paused ? "Paused" : context.attributes.title)
                        .font(.caption).foregroundStyle(mint)
                    LiveTime(state: context.state, size: 44)
                    Text(context.state.setLabel + (context.state.heartRate.map { "  ♥ \($0)" } ?? ""))
                        .font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                }
            }
            .padding(16)
            .activityBackgroundTint(.black)
            .activitySystemActionForegroundColor(mint)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Label(context.attributes.title, systemImage: "figure.strengthtraining.traditional")
                        .font(.caption).foregroundStyle(mint).lineLimit(1)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    LiveTime(state: context.state, size: 28)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    HStack {
                        Text(context.state.setLabel).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                        Spacer()
                        Controls(state: context.state)
                    }
                }
            } compactLeading: {
                Image(systemName: context.state.restEnd != nil ? "hourglass" : "figure.strengthtraining.traditional")
                    .foregroundStyle(context.state.restEnd != nil ? lime : mint)
            } compactTrailing: {
                LiveTime(state: context.state, size: 15).frame(maxWidth: 56)
            } minimal: {
                Image(systemName: "timer").foregroundStyle(mint)
            }
            .keylineTint(mint)
        }
    }
}
