package com.numberourdays.app.notify

import com.numberourdays.app.data.RepeatUnit
import com.numberourdays.app.domain.DateCalculator
import kotlinx.datetime.Clock
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Pure timing rules for day-of reminders at a configurable wall-clock time. */
object ReminderTiming {
    const val HOUR_OF_DAY = 9

    /**
     * Epoch millis of the next reminder (hourOfDay:minuteOfHour) for this event, or null when none should be scheduled.
     * [notBefore] skips fire times already passed (used after a reminder fires).
     */
    fun nextReminderMillis(
        anchorDate: String,
        unit: RepeatUnit,
        interval: Int,
        now: Long = Clock.System.now().toEpochMilliseconds(),
        hourOfDay: Int = HOUR_OF_DAY,
        minuteOfHour: Int = 0,
        zone: TimeZone = TimeZone.currentSystemDefault(),
        notBefore: Long = now,
    ): Long? {
        val anchor = DateCalculator.parse(anchorDate) ?: return null
        // Unified cutoff: fire time must be strictly after BOTH now and notBefore, so a future
        // notBefore never returns null for a reachable slot and a past notBefore never returns a past fire time.
        val cutoff = maxOf(now, notBefore)
        val cutoffDate = Instant.fromEpochMilliseconds(cutoff).toLocalDateTime(zone).date
        val step = interval.coerceIn(1, 999)

        val target: LocalDate = if (unit == RepeatUnit.NONE) {
            if (anchor < cutoffDate) return null
            anchor
        } else {
            var candidate = DateCalculator.resolveNextDate(anchorDate, unit, step, cutoffDate)
            if (atHour(candidate, hourOfDay, minuteOfHour, zone) <= cutoff) {
                // Next occurrence strictly after candidate's calendar date (candidate itself is an occurrence).
                candidate = DateCalculator.resolveNextDate(
                    anchorDate, unit, step, candidate.plus(DatePeriod(days = 1)),
                )
            }
            candidate
        }

        val fireAt = atHour(target, hourOfDay, minuteOfHour, zone)
        if (fireAt <= cutoff) return null
        return fireAt
    }

    private fun atHour(date: LocalDate, hourOfDay: Int, minuteOfHour: Int, zone: TimeZone): Long =
        LocalDateTime(date, LocalTime(hourOfDay, minuteOfHour)).toInstant(zone).toEpochMilliseconds()

    /** Debug helper: same as [nextReminderMillis] but in UTC for tests. */
    fun nextReminderMillisUtc(
        anchorDate: String,
        unit: RepeatUnit,
        interval: Int,
        now: Long,
        hourOfDay: Int = HOUR_OF_DAY,
        minuteOfHour: Int = 0,
        notBefore: Long = now,
    ): Long? = nextReminderMillis(
        anchorDate = anchorDate,
        unit = unit,
        interval = interval,
        now = now,
        hourOfDay = hourOfDay,
        minuteOfHour = minuteOfHour,
        zone = TimeZone.UTC,
        notBefore = notBefore,
    )
}
