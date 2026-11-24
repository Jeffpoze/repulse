import RepulseCore
import SwiftUI

/// Finished workouts on this iPhone, newest first.
struct HistoryView: View {
    @EnvironmentObject var store: WorkoutStore

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Progress").font(.largeTitle.bold()).foregroundStyle(Palette.text).padding(.top, 8)
                Text("WORKOUTS").font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
                if store.history.isEmpty {
                    Text("No workouts yet. Start one from the Workout tab.").foregroundStyle(Palette.muted)
                        .frame(maxWidth: .infinity).padding(30).background(Palette.card, in: RoundedRectangle(cornerRadius: 22))
                }
                ForEach(store.history, id: \.id) { w in
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(w.title).font(.headline).foregroundStyle(Palette.text)
                            HStack(alignment: .firstTextBaseline, spacing: 4) {
                                Text("\(w.sets)").font(.number(26)).foregroundStyle(Palette.text)
                                Text("SETS · \(w.reps) reps · \(w.durationText)").font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
                            }
                        }
                        Spacer()
                        Text(Date(timeIntervalSince1970: Double(w.startedAtEpochMs) / 1000), format: .dateTime.weekday(.abbreviated).day().month(.abbreviated))
                            .font(.subheadline).foregroundStyle(Palette.muted)
                    }
                    .padding(16)
                    .background(Palette.card, in: RoundedRectangle(cornerRadius: 22))
                }
            }
            .padding(.horizontal, 20)
            .padding(.bottom, 40)
        }
        .background(Palette.background)
    }
}
