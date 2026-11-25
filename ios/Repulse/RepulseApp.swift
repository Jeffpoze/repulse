import RepulseCore
import SwiftUI
import UserNotifications

final class NotificationCoordinator: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationCoordinator()

    func install() {
        UNUserNotificationCenter.current().delegate = self
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        [.banner, .sound, .list]
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        await MainActor.run {
            WorkoutStore.shared.openLiveScreen()
        }
    }
}

@main
struct RepulseIOSApp: App {
    @StateObject private var store = WorkoutStore.shared
    @Environment(\.scenePhase) private var phase

    init() {
        NotificationCoordinator.shared.install()
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(store)
                .preferredColorScheme(.dark)
                .tint(Palette.mint)
                .onOpenURL { url in
                    if url.scheme == "repulse" {
                        store.openLiveScreen()
                    }
                }
                .onChange(of: phase, initial: true) { _, p in
                    if p == .active {
                        store.refresh()
                        Task { await store.health.refresh() }
                        if store.nutriJournal.connected {
                            Task { await store.nutriJournal.syncNow(store: store) }
                        }
                        store.phoneSync.syncSoon(store: store, after: 1.5)
                    } else if p == .background {
                        store.prepareForBackground()
                    }
                }
        }
    }
}

struct RootView: View {
    @EnvironmentObject var store: WorkoutStore
    /// Default to Summary (tag 2) — identical to Android's Nav.kt start route ("home").
    @State private var tab = 2
    @State private var progressSection = "Overview"
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack(alignment: .bottom) {
            // Avoid native TabView so iOS 26+ Liquid Glass tab bars never overlap REPULSE's floating pill.
            Group {
                switch tab {
                case 2:
                    SummaryView(
                        openWorkout: { tab = 0 },
                        openProgress: { section in
                            progressSection = section
                            tab = 1
                        }
                    )
                case 1:
                    HistoryView(section: $progressSection)
                default:
                    WorkoutChoicesView(watch: store.watch)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Palette.background)

            // Android's FloatingTabBar: hidden on pushed/immersive screens without slide-in hit-test lag.
            floatingTabBar
                .opacity(store.screen == nil ? 1 : 0)
                .allowsHitTesting(store.screen == nil)
                .accessibilityHidden(store.screen != nil)

            // Full-screen pushed screens matching Android's Navigator back stack.
            if let activeScreen = store.screen {
                screenView(activeScreen)
                    .allowsHitTesting(store.screen != nil)
                    .transition(.opacity)
                    .zIndex(10)
            }

            // The AI coach: a floating button over every screen.
            AIChatBubble(chat: store.aiChat, screenName: aiScreenName)
                .zIndex(15)

            RestCountdownOverlay()
                .zIndex(20)

            if let pending = store.pending {
                ReadyCountdown(title: pending.title, glyph: pending.glyph, onDone: {
                    guard store.pending?.id == pending.id else { return }
                    store.pending = nil
                    pending.run()
                }, onCancel: { store.pending = nil })
                .id(pending.id)
                .zIndex(30)
            }

            if !store.celebrationBadges.isEmpty || !store.celebrationRecords.isEmpty {
                CelebrationOverlay(
                    badges: store.celebrationBadges,
                    records: store.celebrationRecords
                ) {
                    store.celebrationBadges = []
                    store.celebrationRecords = []
                }
                .zIndex(40)
            }
        }
        .sensoryFeedback(.selection, trigger: tab)
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.24), value: store.screen)
        .background(Palette.background.ignoresSafeArea())
    }

    /// What's on screen, in words the AI understands (same wording as Android).
    private var aiScreenName: String {
        switch store.screen {
        case .workout: return "Live workout in progress"
        case .pr3000: return "Bowflex PR3000 workouts"
        case .equipment: return "Power Rod equipment"
        case .routines: return "Routines"
        case .catalog: return "Exercise catalog"
        case .backup: return "Backup settings"
        case .health: return "Apple Health settings"
        case .nutrijournal: return "NutriJournal settings"
        case .aiCoach: return "AI Coach screen"
        case .history: return "Workout history"
        case .session(let id): return "Details of one finished workout – workout id \(id)"
        case .savedRoutes: return "Saved routes"
        case .phoneSync: return "Phone sync settings (iPhone ↔ Android)"
        case .savedRoute: return "One saved route, with its map and times"
        case nil: return tab == 2 ? "Summary tab" : tab == 1 ? "Progress tab" : "Workout tab (choosing a workout)"
        }
    }

    @ViewBuilder
    private func screenView(_ screen: WorkoutStore.Screen) -> some View {
        switch screen {
        case .workout: LiveWorkoutView()
        case .pr3000: Pr3000View()
        case .equipment: EquipmentSettingsView()
        case .routines: RoutinesManageView()
        case .catalog: CatalogManageView()
        case .backup: BackupManageView()
        case .health: AppleHealthView(health: store.health)
        case .nutrijournal: NutriJournalView(nj: store.nutriJournal)
        case .aiCoach: AICoachView(coach: store.aiCoach)
        case .history: FullHistoryScreen()
        case .session(let id): SessionDetailScreen(sessionId: id)
        case .savedRoutes: SavedRoutesScreen(lib: store.savedRoutes)
        case .phoneSync: PhoneSyncView(sync: store.phoneSync)
        case .savedRoute(let id): SavedRouteScreen(lib: store.savedRoutes, id: id)
        }
    }

    /// Exact port of Android Nav.kt FloatingTabBar: bottom fade gradient + 36pt dark pill + 30pt mint-deep active tab.
    private var floatingTabBar: some View {
        VStack(spacing: 0) {
            HStack(spacing: 4) {
                tabButton("Summary", glyph: .summary, value: 2)
                tabButton("Workout", glyph: .workout, value: 0)
                tabButton("Progress", glyph: .progress, value: 1)
            }
            .padding(6)
            .frame(maxWidth: 520)
            .background(Palette.cardHigh, in: RoundedRectangle(cornerRadius: 36))
            .overlay(RoundedRectangle(cornerRadius: 36).stroke(Palette.outlineVariant, lineWidth: 1))
            .shadow(color: .black.opacity(0.6), radius: 16, y: 6)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("repulse-tab-bar")
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 20)
        .padding(.top, 20)
        .padding(.bottom, 10)
        .background(
            LinearGradient(
                colors: [Color.clear, Palette.background.opacity(0.92), Palette.background],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea(edges: .bottom)
        )
    }

    private func tabButton(_ title: String, glyph: Glyph, value: Int) -> some View {
        let selected = tab == value
        return Button {
            tab = value
        } label: {
            VStack(spacing: 4) {
                GlyphIcon(glyph: glyph, color: selected ? Palette.mint : Palette.text, size: 24)
                Text(title).font(.caption.weight(.semibold))
            }
            .foregroundStyle(selected ? Palette.mint : Palette.text)
            .frame(maxWidth: .infinity, minHeight: 60)
            .background(selected ? Palette.mintDeep : .clear, in: RoundedRectangle(cornerRadius: 30))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityIdentifier("tab-" + title)
    }
}
