import Foundation
import UIKit
import Shared

/// Local store backed by App Group so WidgetKit can read the same events.
/// Domain math stays in the KMP `Shared` module.
@MainActor
final class EventStore: ObservableObject {
    @Published private(set) var events: [DayEvent] = []
    @Published var message: String?

    private let seededKey = "nod.demo_seeded.v2"
    /// True when load() found persisted storage (App Group or legacy Documents file), even with 0 events.
    private var hasPersistedStorage = false
    /// True when App Group needs its initial write (fresh seed or migration from legacy Documents file).
    private var needsAppGroupPersist = false

    init() {
        load()
        seedIfNeeded()
        // Only write + reload widgets when storage was seeded or migrated on this launch; routine cold
        // starts already have current data in App Group and shouldn't burn WidgetKit reload quota.
        if needsAppGroupPersist {
            persist()
        }
    }

    func display(for event: DayEvent, ref: Kotlinx_datetimeLocalDate = DateCalculator.shared.today()) -> DayEventDisplay {
        DateCalculator.shared.computeDisplay(event: event, ref: ref)
    }

    func sortedDisplays(ref: Kotlinx_datetimeLocalDate = DateCalculator.shared.today()) -> [DayEventDisplay] {
        Array(DateCalculator.shared.sortEvents(list: events.map { display(for: $0, ref: ref) }))
    }

    func event(id: String) -> DayEvent? {
        events.first { $0.id == id }
    }

    func upsert(_ event: DayEvent) {
        if let idx = events.firstIndex(where: { $0.id == event.id }) {
            events[idx] = event
        } else {
            events.append(event)
        }
        persist()
        Task { ReminderScheduler.shared.schedule(event: event) }
    }

    func remove(id: String) {
        events.removeAll { $0.id == id }
        persist()
        Task { ReminderScheduler.shared.cancel(id: id) }
    }

    func clearAll() {
        let ids = events.map { $0.id }
        events = []
        UserDefaults.standard.set(true, forKey: seededKey)
        persist()
        Task { ReminderScheduler.shared.cancelAll(ids: ids) }
    }

    func toggleStar(id: String) {
        guard let current = event(id: id) else { return }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let newStarred: Bool
        let newRank: KotlinInt?
        if current.starred {
            newStarred = false
            newRank = nil // Clear starRank on unstar (avoid KotlinInt?? double-optional literal nil trap).
        } else {
            let maxRank = events
                .filter { $0.starred }
                .compactMap { $0.starRank?.int32Value }
                .max() ?? 0
            newStarred = true
            newRank = KotlinInt(value: maxRank + 1)
        }
        upsert(DayEvent(
            id: current.id,
            title: current.title,
            date: current.date,
            note: current.note,
            starred: newStarred,
            starRank: newRank,
            repeatUnit: current.repeatUnit,
            repeatInterval: current.repeatInterval,
            remindEnabled: current.remindEnabled,
            remindHour: current.remindHour,
            remindMinute: current.remindMinute,
            createdAt: current.createdAt,
            updatedAt: now
        ))
    }

    func exportJSON() -> String {
        DayEventCodec.shared.serialize(events: events)
    }

    /// Import a backup. Invalid or empty parses are rejected and NEVER overwrite/merge local data.
    /// Always updates `message` (error reason or success summary) so callers never show a stale result.
    @discardableResult
    func importJSON(_ text: String, replace: Bool) -> Bool {
        let pair = DayEventCodec.shared.parseBackup(text: text)
        let incoming = (pair.first as? [DayEvent]) ?? []
        let note = pair.second as? String
        guard !incoming.isEmpty else {
            if let note, !note.isEmpty {
                message = note
            } else {
                message = "备份中没有有效纪念日"
            }
            return false
        }
        let previousIds = Set(events.map { $0.id })
        if replace {
            events = incoming
        } else {
            events = Array(DayEventCodec.shared.merge(local: events, incoming: incoming))
        }
        persist()
        if let note, !note.isEmpty {
            message = note
        } else {
            message = replace ? "已覆盖导入 \(incoming.count) 条" : "已合并导入 \(incoming.count) 条"
        }

        // Keep local notifications in sync with the imported event set: cancel ids removed by import
        // or whose reminders are now disabled, and schedule every currently enabled reminder.
        let enabledEvents = events.filter { $0.remindEnabled }
        let enabledIds = Set(enabledEvents.map { $0.id })
        let idsToCancel = previousIds.subtracting(enabledIds)
        Task {
            if !idsToCancel.isEmpty {
                ReminderScheduler.shared.cancelAll(ids: Array(idsToCancel))
            }
            for e in enabledEvents {
                ReminderScheduler.shared.schedule(event: e)
            }
        }
        return true
    }

    func createId() -> String {
        "e_\(Int(Date().timeIntervalSince1970 * 1000))_\(Int.random(in: 0..<1_000_000))"
    }

    private var legacyDocumentsURL: URL {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("nod-events.json")
    }

    /// True only when `text` is a JSON backup envelope with an `events` array (an empty array is valid).
    private func isBackupEnvelope(_ text: String) -> Bool {
        guard let data = text.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              obj["events"] is [Any] else { return false }
        return true
    }

    private func removeLegacyDocumentsFile() {
        try? FileManager.default.removeItem(at: legacyDocumentsURL)
    }

    private func load() {
        // 1. App Group is authoritative once written — including a legitimately EMPTY event list.
        //    Treating [] as "missing" previously resurrected deleted events from the old Documents file.
        if let text = AppGroup.loadEventsJSON(), !text.isEmpty, isBackupEnvelope(text) {
            let pair = DayEventCodec.shared.parseBackup(text: text)
            if let list = pair.first as? [DayEvent] {
                events = list
                hasPersistedStorage = true
                removeLegacyDocumentsFile()
                return
            }
        }

        // 2. One-time migration from pre-widget Documents/nod-events.json (preserving empty state too).
        if let data = try? Data(contentsOf: legacyDocumentsURL), !data.isEmpty {
            let text = String(decoding: data, as: UTF8.self)
            if isBackupEnvelope(text) {
                let pair = DayEventCodec.shared.parseBackup(text: text)
                if let list = pair.first as? [DayEvent] {
                    events = list
                    hasPersistedStorage = true
                    needsAppGroupPersist = true
                    UserDefaults.standard.set(true, forKey: seededKey)
                    // Remove legacy file after a confirmed migration so stale events can never come back.
                    removeLegacyDocumentsFile()
                }
            }
        }
    }

    private func persist() {
        let text = DayEventCodec.shared.serialize(events: events)
        AppGroup.saveEventsJSON(text)
        // Always refresh widget timelines on writes — including transitions down to 0 events.
        AppGroup.reloadWidgets()
    }

    private func seedIfNeeded() {
        // Never seed demo rows over existing storage (even 0-event storage) or after an explicit clear.
        guard !hasPersistedStorage else { return }
        guard !UserDefaults.standard.bool(forKey: seededKey) else { return }
        events = DemoEvents.shared.create(now: Int64(Date().timeIntervalSince1970 * 1000))
        UserDefaults.standard.set(true, forKey: seededKey)
        hasPersistedStorage = true
        needsAppGroupPersist = true
    }
}

/// Shared observable "today" for all screens: updates on explicit foreground refresh, calendar day
/// change, significant time change, and a 60-second check — so day counts do not freeze overnight.
final class TodayClock: ObservableObject {
    static let shared = TodayClock()

    @Published private(set) var today: Kotlinx_datetimeLocalDate

    private var timer: Timer?
    private var observers: [NSObjectProtocol] = []

    private init() {
        self.today = DateCalculator.shared.today()
        let center = NotificationCenter.default
        let handler: (Notification) -> Void = { [weak self] _ in
            DispatchQueue.main.async { self?.refresh() }
        }
        observers.append(center.addObserver(
            forName: NSNotification.Name.NSCalendarDayChanged, object: nil, queue: nil, using: handler
        ))
        observers.append(center.addObserver(
            forName: UIApplication.significantTimeChangeNotification, object: nil, queue: nil, using: handler
        ))
        timer = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { [weak self] _ in
            DispatchQueue.main.async { self?.refresh() }
        }
    }

    deinit {
        timer?.invalidate()
        observers.forEach { NotificationCenter.default.removeObserver($0) }
    }

    func refresh() {
        let now = DateCalculator.shared.today()
        if now != today {
            today = now
        }
    }
}
