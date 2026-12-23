import SwiftUI
import Shared

@main
struct NumberOurDaysApp: App {
    @StateObject private var store = EventStore()
    @State private var deepLinkEventId: String?
    @State private var deepLinkHolidays = false

    init() {
        // Ensure UNUserNotificationCenter delegate is installed before the system delivers cold-start taps.
        _ = ReminderScheduler.shared
    }

    var body: some Scene {
        WindowGroup {
            HomeView(store: store, deepLinkEventId: $deepLinkEventId, deepLinkHolidays: $deepLinkHolidays)
                .tint(NodTheme.accent)
                .preferredColorScheme(.light)
                .task {
                    await ReminderScheduler.shared.requestAuthorization()
                    ReminderScheduler.shared.rescheduleAll(events: store.events)
                }
                .onOpenURL { url in
                    handleDeepLink(url)
                }
        }
    }

    private func handleDeepLink(_ url: URL) {
        guard url.scheme == "numberourdays" else { return }
        // Exact match for holiday target — never substring contains("holidays") (would hijack ids like "my-holidays-trip").
        let isHolidayLink = url.host == "holidays" || ((url.host ?? "").isEmpty && url.path == "/holidays")
        if isHolidayLink {
            deepLinkHolidays = true
            return
        }
        // numberourdays://event/<id> — URL.lastPathComponent is percent-decoded by Foundation.
        let id = url.lastPathComponent
        if !id.isEmpty, store.event(id: id) != nil {
            deepLinkEventId = id
        }
    }
}
