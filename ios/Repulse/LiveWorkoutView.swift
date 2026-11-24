import RepulseCore
import SwiftUI

/// The live workout: heart rate over the running time in a ring; while resting, the rest counts
/// down inside it and the time keeps going. Then the set, the reps for it, and the controls.
struct LiveWorkoutView: View {
    @EnvironmentObject var store: WorkoutStore
    @State private var rating = false
    @State private var confirmEnd = false

    var body: some View {
        if let s = store.live {
            VStack(spacing: 18) {
                HStack {
                    Image(systemName: "figure.strengthtraining.traditional").font(.title2).foregroundStyle(Palette.mint)
                        .frame(width: 52, height: 52).background(Palette.mintDeep, in: Circle())
                    VStack(alignment: .leading) {
                        Text(s.title).font(.headline).foregroundStyle(Palette.text)
                        Text(s.paused ? "Paused" : "In progress").font(.subheadline).foregroundStyle(s.paused ? Palette.muted : Palette.mint)
                    }
                    Spacer()
                }
                TimerRing(state: s)
                Text(s.setLabel).font(.title3.weight(.semibold)).foregroundStyle(Palette.text).multilineTextAlignment(.center)
                if s.restLeftMs > 0 {
                    HStack(spacing: 12) {
                        pill("Skip rest", "forward.end.fill") { store.skipRest() }
                        pill("+15 s", "plus") { store.addRest(15) }
                    }
                } else if s.usesReps {
                    RepsLogger(state: s) { rating = true }
                }
                if let m = store.message {
                    Text(m).font(.subheadline).foregroundStyle(Palette.mint).multilineTextAlignment(.center)
                        .onAppear { DispatchQueue.main.asyncAfter(deadline: .now() + 3) { if store.message == m { store.message = nil } } }
                }
                Spacer(minLength: 0)
                HStack(spacing: 14) {
                    Button { s.paused ? store.resume() : store.pause() } label: {
                        Label(s.paused ? "Resume" : "Pause", systemImage: s.paused ? "play.fill" : "pause.fill")
                            .font(.headline).frame(maxWidth: .infinity).padding(.vertical, 16)
                            .foregroundStyle(.orange).background(Color.orange.opacity(0.18), in: Capsule())
                    }
                    Button { confirmEnd = true } label: {
                        Label("End workout", systemImage: "xmark")
                            .font(.headline).frame(maxWidth: .infinity).padding(.vertical, 16)
                            .foregroundStyle(Palette.text).background(Palette.cardHighest, in: Capsule())
                    }
                }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Palette.background.ignoresSafeArea())
            .sheet(isPresented: $rating) { RateSetSheet().presentationDetents([.height(330)]) }
            .confirmationDialog("End workout?", isPresented: $confirmEnd, titleVisibility: .visible) {
                Button("End workout", role: .destructive) { store.finish() }
            } message: { Text("\(s.setsDone) sets recorded.") }
        }
    }

    private func pill(_ title: String, _ symbol: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label(title, systemImage: symbol).font(.headline).padding(.horizontal, 18).padding(.vertical, 12)
                .foregroundStyle(Palette.lime).background(Palette.lime.opacity(0.16), in: Capsule())
        }
    }
}

/// Ring with heart rate, the running time and, while resting, the rest countdown inside.
struct TimerRing: View {
    let state: LiveState

    var body: some View {
        let resting = state.restLeftMs > 0 && state.restTotalSec > 0
        let fraction = resting ? min(1, Double(state.restLeftMs) / (Double(state.restTotalSec) * 1000)) : 0
        ZStack {
            Circle().trim(from: 0, to: 0.75).rotation(.degrees(135))
                .stroke(Palette.cardHighest, style: StrokeStyle(lineWidth: 16, lineCap: .round))
            Circle().trim(from: 0, to: 0.75 * fraction).rotation(.degrees(135))
                .stroke(Palette.lime, style: StrokeStyle(lineWidth: 16, lineCap: .round))
                .animation(.linear(duration: 0.1), value: fraction)
            VStack(spacing: 2) {
                HStack(spacing: 4) {
                    Image(systemName: "heart.fill").foregroundStyle(Palette.muted)
                    Text("—").font(.number(20)).foregroundStyle(Palette.muted)
                }
                Text(state.clockText).font(.number(52)).foregroundStyle(state.paused ? Palette.muted : Palette.text)
                if resting {
                    Text("REST \(state.restText)").font(.number(20)).foregroundStyle(Palette.lime)
                        .padding(.horizontal, 12).padding(.vertical, 3).background(Palette.lime.opacity(0.18), in: Capsule())
                } else {
                    Text(state.paused ? "Paused" : "\(state.totalReps) reps total").font(.subheadline.weight(.semibold)).foregroundStyle(Palette.mint)
                }
            }
        }
        .frame(width: 250, height: 250)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Time \(state.clockText)" + (resting ? ", rest \(state.restText) left" : ""))
    }
}

/// The reps for this set with − / +, and End set (log fewer if you stopped early).
private struct RepsLogger: View {
    @EnvironmentObject var store: WorkoutStore
    let state: LiveState
    let onLogged: () -> Void

    var body: some View {
        let reps = Int(state.plannedReps)
        VStack(spacing: 12) {
            HStack(spacing: 28) {
                circle("minus") { store.setReps(reps - 1) }.accessibilityLabel("Fewer reps")
                VStack(spacing: 0) {
                    Text("\(reps)").font(.number(64)).foregroundStyle(Palette.text)
                    Text("REPS").font(.caption.weight(.semibold)).foregroundStyle(Palette.muted)
                }
                circle("plus") { store.setReps(reps + 1) }.accessibilityLabel("More reps")
            }
            .sensoryFeedback(.selection, trigger: reps)
            Button {
                if store.endSet(reps: reps) { onLogged() }
            } label: {
                Text("End set · \(reps) reps").font(.headline).foregroundStyle(.black)
                    .frame(maxWidth: .infinity).padding(.vertical, 16).background(Palette.mint, in: Capsule())
            }
            .disabled(state.paused)
            .sensoryFeedback(.success, trigger: state.setsDone)
        }
    }

    private func circle(_ symbol: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.title2.bold()).foregroundStyle(Palette.mint)
                .frame(width: 60, height: 60).background(Palette.cardHighest, in: Circle())
        }
    }
}

/// "How was that set?" Easy / Normal / Hard, then the next set is adjusted.
private struct RateSetSheet: View {
    @EnvironmentObject var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 12) {
            Text("How was that set?").font(.title2.bold()).padding(.top, 20)
            ForEach([("Easy", "EASY"), ("Normal", "NORMAL"), ("Hard", "HARD")], id: \.1) { label, feel in
                Button { store.rate(feel); dismiss() } label: {
                    Text(label).font(.headline).frame(maxWidth: .infinity).padding(.vertical, 14)
                        .background(Palette.cardHighest, in: Capsule()).foregroundStyle(Palette.text)
                }
            }
            Button("Skip") { dismiss() }.foregroundStyle(Palette.muted)
        }
        .padding(.horizontal, 24)
        .presentationBackground(Palette.card)
    }
}

/// 5, 4, 3, 2, 1 over everything at the end of a rest (the store taps each second).
struct RestCountdownOverlay: View {
    @EnvironmentObject var store: WorkoutStore

    var body: some View {
        if let s = store.live, s.countdown > 0 {
            ZStack {
                Color.black.opacity(0.94).ignoresSafeArea()
                VStack(spacing: 4) {
                    Text("NEXT SET IN").font(.headline).foregroundStyle(Palette.lime)
                    Text("\(s.countdown)").font(.number(200)).foregroundStyle(Palette.text)
                        .id(s.countdown)
                        .transition(.scale(scale: 1.5).combined(with: .opacity))
                }
            }
            .animation(.easeOut(duration: 0.2), value: s.countdown)
            .allowsHitTesting(false)
            .accessibilityLabel("Next set in \(s.countdown)")
        }
    }
}
