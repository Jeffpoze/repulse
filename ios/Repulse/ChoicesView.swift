import RepulseCore
import SwiftUI

/// The Workout tab: each exercise with − / + for reps, sets and rest, and a play button.
struct ChoicesView: View {
    @EnvironmentObject var store: WorkoutStore

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text("Workout").font(.largeTitle.bold()).foregroundStyle(Palette.text).padding(.top, 8)
                ForEach(store.choices, id: \.id) { choice in
                    ChoiceCard(choice: choice)
                }
            }
            .padding(.horizontal, 20)
            .padding(.bottom, 40)
        }
        .background(Palette.background)
    }
}

private struct ChoiceCard: View {
    @EnvironmentObject var store: WorkoutStore
    let choice: ChoiceItem
    @State private var reps: Int
    @State private var sets: Int
    @State private var rest: Int

    init(choice: ChoiceItem) {
        self.choice = choice
        _reps = State(initialValue: Int(choice.reps))
        _sets = State(initialValue: Int(choice.sets))
        _rest = State(initialValue: Int(choice.restSec))
    }

    var body: some View {
        VStack(spacing: 14) {
            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text(choice.name).font(.title3.bold()).foregroundStyle(Palette.text)
                    Text("\(sets) × \(reps) reps · \(rest)s rest").font(.subheadline).foregroundStyle(Palette.muted)
                }
                Spacer()
                Button { store.start(choice, sets: sets, reps: reps, restSec: rest) } label: {
                    Image(systemName: "play.fill").font(.title2).foregroundStyle(.black)
                        .frame(width: 64, height: 64).background(Palette.mint, in: Circle())
                }
                .accessibilityLabel("Start \(choice.name)")
            }
            Stepper2(label: "reps per set", value: $reps, range: 1...100, step: 1, big: true)
            HStack(spacing: 12) {
                Stepper2(label: "sets", value: $sets, range: 1...20, step: 1)
                Stepper2(label: "rest", value: $rest, range: 0...600, step: 15, suffix: "s")
            }
        }
        .padding(18)
        .background(Palette.card, in: RoundedRectangle(cornerRadius: 26))
    }
}

/// − value + with a label, as on Android.
struct Stepper2: View {
    let label: String
    @Binding var value: Int
    let range: ClosedRange<Int>
    let step: Int
    var suffix: String = ""
    var big = false

    var body: some View {
        HStack {
            roundButton("minus") { value = max(range.lowerBound, value - step) }.accessibilityLabel("Less \(label)")
            Spacer()
            VStack(spacing: 0) {
                Text("\(value)\(suffix)").font(.number(big ? 34 : 24)).foregroundStyle(Palette.text).lineLimit(1).minimumScaleFactor(0.6)
                Text(label).font(.caption).foregroundStyle(Palette.muted)
            }
            Spacer()
            roundButton("plus") { value = min(range.upperBound, value + step) }.accessibilityLabel("More \(label)")
        }
        .padding(10)
        .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 20))
        .sensoryFeedback(.selection, trigger: value)
    }

    private func roundButton(_ symbol: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.headline).foregroundStyle(Palette.mint)
                .frame(width: 44, height: 44).background(Palette.cardHighest, in: Circle())
        }
    }
}
