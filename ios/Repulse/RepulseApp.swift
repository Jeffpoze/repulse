import RepulseCore
import SwiftUI

@main
struct RepulseIOSApp: App {
    @StateObject private var store = WorkoutStore.shared
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(store)
                .preferredColorScheme(.dark)
                .tint(Palette.mint)
                .onChange(of: phase) { _, p in if p == .active { store.refresh() } }
        }
    }
}

struct RootView: View {
    @EnvironmentObject var store: WorkoutStore
    @State private var tab = 0

    var body: some View {
        ZStack {
            TabView(selection: $tab) {
                ChoicesView().tag(0).tabItem { Label("Workout", systemImage: "figure.strengthtraining.traditional") }
                HistoryView().tag(1).tabItem { Label("Progress", systemImage: "chart.bar.fill") }
            }
            if store.live != nil {
                LiveWorkoutView().transition(.move(edge: .bottom))
            }
            RestCountdownOverlay()
        }
        .animation(.easeInOut(duration: 0.25), value: store.live == nil)
        .background(Palette.background)
    }
}
