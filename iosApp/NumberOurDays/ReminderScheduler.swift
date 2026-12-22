import Foundation
@preconcurrency import UserNotifications
import Shared

extension Notification.Name {
    static let nodOpenEventFromNotification = Notification.Name("nod.openEventFromNotification")
}

/// Handles foreground presentation and notification-tap deep links into event detail.
final class ReminderNotificationDelegate: NSObject, UNUserNotificationCenterDelegate {
    /// Buffers a tap delivered before SwiftUI view subscription exists (cold launch), drained by HomeView.
    nonisolated(unsafe) static var pendingEventId: String?

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        // Show banner + sound even while user is inside the app.
        completionHandler([.banner, .sound])
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let eventId = response.notification.request.content.userInfo["eventId"] as? String
        if let eventId, !eventId.isEmpty {
            Self.pendingEventId = eventId
            DispatchQueue.main.async {
                NotificationCenter.default.post(
                    name: .nodOpenEventFromNotification,
                    object: nil,
                    userInfo: ["eventId": eventId]
                )
            }
        }
        completionHandler()
    }
}

/// Local notifications aligned with Shared ReminderTiming (same slots as Android).
@MainActor
final class ReminderScheduler {
    static let shared = ReminderScheduler()

    /// Number of future fire instants pre-scheduled for repeat rules that UNCalendarNotificationTrigger
    /// cannot express natively (every N days/weeks, or month/year intervals stepped from anchor).
    private let maxRepeatSlots = 4
    private let slotSeparator = "#"
    private let debugRequestId = "debug_reminder"

    private let center = UNUserNotificationCenter.current()
    private let notificationDelegate = ReminderNotificationDelegate()

    private init() {
        // Retained strongly by ReminderScheduler.shared (UNUserNotificationCenter.delegate is weak).
        center.delegate = notificationDelegate
    }

    func requestAuthorization() async {
        _ = try? await center.requestAuthorization(options: [.alert, .sound, .badge])
    }

    func currentAuthorizationStatus() async -> UNAuthorizationStatus {
        await center.notificationSettings().authorizationStatus
    }

    /// Returns true when notifications are (or became) authorized; false when user has denied access.
    func ensureAuthorization() async -> Bool {
        let status = await center.notificationSettings().authorizationStatus
        switch status {
        case .notDetermined:
            return (try? await center.requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        case .denied:
            return false
        default:
            return true
        }
    }

    /// Every pending-request identifier that may belong to one event.
    private func identifiers(forEventId id: String) -> [String] {
        [id] + (1..<maxRepeatSlots).map { "\(id)\(slotSeparator)\($0)" }
    }

    func schedule(event: DayEvent) {
        cancel(id: event.id)
        guard event.remindEnabled else { return }

        // Simple daily / weekly schedules map exactly onto native repeating calendar triggers,
        // which keep firing forever without any app launch.
        if let nativeTrigger = nativeCalendarTrigger(for: event) {
            let request = UNNotificationRequest(
                identifier: event.id,
                content: makeContent(event: event),
                trigger: nativeTrigger
            )
            addRequest(request)
            return
        }

        // Complex rules: pre-schedule the next K occurrences using Shared ReminderTiming and chain
        // both now and notBefore to the previous fire millis so each slot advances to the next period.
        let zone = Kotlinx_datetimeTimeZone.companion.currentSystemDefault()
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        var notBefore = nowMs
        for slot in 0..<maxRepeatSlots {
            guard let fire = ReminderTiming.shared.nextReminderMillis(
                anchorDate: event.date,
                unit: event.repeatUnit,
                interval: event.repeatInterval,
                now: notBefore,
                hourOfDay: event.remindHour,
                minuteOfHour: event.remindMinute,
                zone: zone,
                notBefore: notBefore
            ) else { break }

            let millis = Int64(fire.int64Value)
            // Strictly advance past previous slot and never schedule an already-past instant.
            guard millis > notBefore else { break }
            let fireDate = Date(timeIntervalSince1970: TimeInterval(millis) / 1000.0)
            let requestId = slot == 0 ? event.id : "\(event.id)\(slotSeparator)\(slot)"
            let trigger = UNTimeIntervalNotificationTrigger(
                timeInterval: max(fireDate.timeIntervalSinceNow, 1),
                repeats: false
            )
            addRequest(UNNotificationRequest(identifier: requestId, content: makeContent(event: event), trigger: trigger))
            notBefore = millis
        }
    }

    func cancel(id: String) {
        center.removePendingNotificationRequests(withIdentifiers: identifiers(forEventId: id))
    }

    func cancelAll(ids: [String]) {
        let allIdentifiers = ids.flatMap { identifiers(forEventId: $0) }
        if !allIdentifiers.isEmpty {
            center.removePendingNotificationRequests(withIdentifiers: allIdentifiers)
        }
    }

    /// Re-sync all pending reminders with current store state: schedule enabled events and remove
    /// orphan pending requests belonging to deleted/disabled events. Keeps debug reminder intact.
    func rescheduleAll(events: [DayEvent]) {
        for e in events {
            schedule(event: e)
        }
        let keepIdentifiers = Set(
            events.filter { $0.remindEnabled }.flatMap { identifiers(forEventId: $0.id) }
        )
        let debugId = debugRequestId
        center.getPendingNotificationRequests { [center, debugId] requests in
            let staleIds = requests.map { $0.identifier }.filter { id in
                id != debugId && !keepIdentifiers.contains(id)
            }
            if !staleIds.isEmpty {
                center.removePendingNotificationRequests(withIdentifiers: staleIds)
            }
        }
    }

    /// Debug: fire one notification after delay.
    func scheduleDebugReminder(after seconds: TimeInterval = 60) {
        let content = UNMutableNotificationContent()
        content.title = "一分钟提醒"
        content.body = "本地通知链路正常"
        content.sound = .default
        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: max(seconds, 1), repeats: false)
        let request = UNNotificationRequest(identifier: debugRequestId, content: content, trigger: trigger)
        addRequest(request)
    }

    private func addRequest(_ request: UNNotificationRequest) {
        center.add(request) { error in
            if let error {
                NSLog("Notification add failed (%@): %@", request.identifier, error.localizedDescription)
            }
        }
    }

    private func nativeCalendarTrigger(for event: DayEvent) -> UNCalendarNotificationTrigger? {
        guard event.repeatInterval == 1 else { return nil }
        let hour = Int(event.remindHour)
        let minute = Int(event.remindMinute)
        if event.repeatUnit == RepeatUnit.day {
            let comps = DateComponents(hour: hour, minute: minute)
            return UNCalendarNotificationTrigger(dateMatching: comps, repeats: true)
        }
        if event.repeatUnit == RepeatUnit.week {
            guard let anchorDate = localCalendarDate(fromISO: event.date) else { return nil }
            let weekday = Calendar.current.component(.weekday, from: anchorDate)
            let comps = DateComponents(hour: hour, minute: minute, weekday: weekday)
            return UNCalendarNotificationTrigger(dateMatching: comps, repeats: true)
        }
        return nil
    }

    private func localCalendarDate(fromISO iso: String) -> Date? {
        let parts = iso.split(separator: "-")
        guard parts.count == 3,
              let year = Int(parts[0]),
              let month = Int(parts[1]),
              let day = Int(parts[2]) else { return nil }
        return Calendar.current.date(from: DateComponents(year: year, month: month, day: day))
    }

    private func makeContent(event: DayEvent) -> UNMutableNotificationContent {
        let content = UNMutableNotificationContent()
        let display = DateCalculator.shared.computeDisplay(event: event, ref: DateCalculator.shared.today())
        content.title = display.title
        // Content is baked at schedule time: never interpolate schedule-day countdown text like "还有 N 天".
        content.body = "纪念日提醒 · 点击查看详情"
        content.sound = .default
        content.userInfo = ["eventId": event.id]
        return content
    }
}
