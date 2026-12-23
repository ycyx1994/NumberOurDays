import Foundation
import Shared
import WidgetKit

/// Snapshot model for Widget timeline (no ObservableObject needed).
struct DayWidgetEntry: TimelineEntry {
    let date: Date
    let nearest: NearestDayModel?
    let holiday: HolidayWidgetModel?
}

struct NearestDayModel: Identifiable {
    let id: String
    let tag: String
    let title: String
    let days: Int
    let meta: String
}

struct HolidayWidgetModel: Identifiable {
    let id: String
    let title: String
    let days: Int
    let meta: String
    let ongoing: Bool
}

enum WidgetDataProvider {
    /// Percent-encoded deep link URL so ids containing '&', space, '#', or '/' stay intact in URL path.
    static func eventURL(id: String) -> URL? {
        let allowed = CharacterSet.urlPathAllowed.subtracting(CharacterSet(charactersIn: "/"))
        let encoded = id.addingPercentEncoding(withAllowedCharacters: allowed) ?? id
        return URL(string: "numberourdays://event/\(encoded)")
    }

    static func nearestDay(ref: Kotlinx_datetimeLocalDate = DateCalculator.shared.today()) -> NearestDayModel? {
        let events = loadEvents()
        guard !events.isEmpty else { return nil }
        let displays = Array(
            DateCalculator.shared.sortEvents(
                list: events.map {
                    DateCalculator.shared.computeDisplay(event: $0, ref: ref)
                }
            )
        )
        guard let display = DateCalculator.shared.pickNearest(list: displays) else { return nil }
        return NearestDayModel(
            id: display.id,
            tag: tagLabel(display),
            title: display.title,
            days: Int(display.days),
            meta: display.date
        )
    }

    static func holiday(ref: Kotlinx_datetimeLocalDate = DateCalculator.shared.today()) -> HolidayWidgetModel? {
        guard let countdown = HolidayCalculator.shared.nextOrOngoing(
            periods: LegalHolidays.shared.periods(),
            today: ref
        ) else { return nil }
        let ongoing = countdown.status == HolidayStatus.ongoing
        let start = DateCalculator.shared.format(date: countdown.period.start)
        let end = DateCalculator.shared.format(date: countdown.period.end)
        return HolidayWidgetModel(
            id: countdown.period.name,
            title: countdown.period.name,
            days: ongoing ? 0 : Int(countdown.daysUntilStart),
            meta: ongoing ? "假期中 · \(start) ~ \(end)" : "\(start) ~ \(end)",
            ongoing: ongoing
        )
    }

    private static func loadEvents() -> [DayEvent] {
        // Prefer UserDefaults suite (same path EventStore always writes).
        if let text = AppGroup.loadEventsJSON(), !text.isEmpty {
            let pair = DayEventCodec.shared.parseBackup(text: text)
            let list = (pair.first as? [DayEvent]) ?? []
            if !list.isEmpty { return list }
        }
        // Fallback: legacy file path if suite is empty
        if let url = AppGroup.eventsFileURL,
           let data = try? Data(contentsOf: url),
           !data.isEmpty {
            let text = String(decoding: data, as: UTF8.self)
            let pair = DayEventCodec.shared.parseBackup(text: text)
            return (pair.first as? [DayEvent]) ?? []
        }
        return []
    }

    private static func tagLabel(_ display: DayEventDisplay) -> String {
        if let repeatLabel = display.repeatLabel, display.kind == EventKind.repeat {
            return "下一个 · \(repeatLabel)"
        }
        switch display.kind {
        case EventKind.countdown: return "下一个 · 倒数"
        case EventKind.elapsed: return "下一个 · 已过"
        case EventKind.today: return "下一个 · 今天"
        case EventKind.repeat: return "下一个 · 重复"
        default: return "下一个"
        }
    }

    /// Timeline: entry 0 effective immediately (now), followed by the next 3 midnights.
    /// Each entry computes its countdown/holiday relative to THAT entry's calendar day so days
    /// decrement across midnight even if the user never opens the app.
    static func timeline() -> Timeline<DayWidgetEntry> {
        let calendar = Calendar.current
        let now = Date()
        let todayStart = calendar.startOfDay(for: now)
        var entryDates: [Date] = [now]
        for dayOffset in 1...3 {
            if let d = calendar.date(byAdding: .day, value: dayOffset, to: todayStart) {
                entryDates.append(d)
            }
        }
        let entries: [DayWidgetEntry] = entryDates.map { entryDate in
            let comps = calendar.dateComponents([.year, .month, .day], from: entryDate)
            let localDate = Kotlinx_datetimeLocalDate(
                year: Int32(comps.year ?? 2026),
                monthNumber: Int32(comps.month ?? 1),
                dayOfMonth: Int32(comps.day ?? 1)
            )
            return DayWidgetEntry(
                date: entryDate,
                nearest: nearestDay(ref: localDate),
                holiday: holiday(ref: localDate)
            )
        }
        return Timeline(entries: entries, policy: .atEnd)
    }
}
