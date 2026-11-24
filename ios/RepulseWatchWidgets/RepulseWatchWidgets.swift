import SwiftUI
import WidgetKit

/// Apple Watch Ultra 2 Modular Ultra Complications:
/// Weekly workout ring, active minutes, streak flame, and one-tap launch into REPULSE.
@main
struct RepulseWatchWidgetBundle: WidgetBundle {
    var body: some Widget {
        RepulseWeeklyComplication()
    }
}

struct RepulseComplicationEntry: TimelineEntry {
    let date: Date
    let weekWorkouts: Int
    let weekMinutes: Int
    let streak: Int
}

struct RepulseComplicationProvider: TimelineProvider {
    func placeholder(in context: Context) -> RepulseComplicationEntry {
        RepulseComplicationEntry(date: .now, weekWorkouts: 3, weekMinutes: 110, streak: 4)
    }

    func getSnapshot(in context: Context, completion: @escaping (RepulseComplicationEntry) -> Void) {
        completion(loadEntry())
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<RepulseComplicationEntry>) -> Void) {
        let entry = loadEntry()
        let next = Calendar.current.date(byAdding: .minute, value: 30, to: .now) ?? .now.addingTimeInterval(1800)
        completion(Timeline(entries: [entry], policy: .after(next)))
    }

    private func loadEntry() -> RepulseComplicationEntry {
        let ud = UserDefaults.standard
        return RepulseComplicationEntry(
            date: .now,
            weekWorkouts: ud.integer(forKey: "repulse.complication.weekWorkouts"),
            weekMinutes: ud.integer(forKey: "repulse.complication.weekMinutes"),
            streak: ud.integer(forKey: "repulse.complication.streak")
        )
    }
}

struct RepulseWeeklyComplication: Widget {
    let kind = "RepulseWeeklyComplication"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: RepulseComplicationProvider()) { entry in
            RepulseComplicationView(entry: entry)
                .containerBackground(.black, for: .widget)
        }
        .configurationDisplayName("REPULSE Activity")
        .description("Weekly workout ring, active minutes, and streak for Modular Ultra.")
        .supportedFamilies([.accessoryCircular, .accessoryCorner, .accessoryRectangular, .accessoryInline])
    }
}

private let complicationMint = Color(red: 0x55 / 255, green: 0xE6 / 255, blue: 0xB1 / 255)
private let complicationLime = Color(red: 0xB8 / 255, green: 0xF4 / 255, blue: 0x3A / 255)

private struct RepulseComplicationView: View {
    @Environment(\.widgetFamily) private var family
    let entry: RepulseComplicationEntry

    var body: some View {
        let frac = min(1.0, Double(entry.weekWorkouts) / 4.0)
        switch family {
        case .accessoryCircular:
            Gauge(value: frac) {
                Text("REP").font(.system(size: 9, weight: .black))
            } currentValueLabel: {
                Text("\(entry.weekWorkouts)/4").font(.system(size: 13, weight: .black, design: .rounded))
            }
            .gaugeStyle(.accessoryCircular)
            .tint(complicationMint)

        case .accessoryCorner:
            Text("\(entry.weekWorkouts)/4")
                .font(.system(size: 16, weight: .black, design: .rounded))
                .foregroundStyle(complicationMint)
                .widgetCurvesContent()
                .widgetLabel {
                    Gauge(value: frac) { Text("REPULSE") }
                        .gaugeStyle(.accessoryLinearCapacity)
                        .tint(complicationLime)
                }

        case .accessoryRectangular:
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("REPULSE").font(.system(size: 11, weight: .black)).foregroundStyle(complicationMint)
                    Text("\(entry.weekWorkouts)/4 workouts").font(.system(size: 13, weight: .bold))
                    Text("\(entry.weekMinutes)/150 min" + (entry.streak > 0 ? " · \(entry.streak)w" : ""))
                        .font(.system(size: 11)).foregroundStyle(complicationLime)
                }
                Spacer(minLength: 0)
            }

        default:
            Text("REPULSE \(entry.weekWorkouts)/4 · \(entry.weekMinutes)m")
        }
    }
}
