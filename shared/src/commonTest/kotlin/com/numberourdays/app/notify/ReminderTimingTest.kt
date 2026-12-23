package com.numberourdays.app.notify

import com.numberourdays.app.data.RepeatUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class ReminderTimingTest {

    private val day = 86_400_000L

    private fun utcMillis(
        year: Int,
        month: Int,
        dayOfMonth: Int,
        hour: Int = 0,
        minute: Int = 0,
    ): Long = LocalDateTime(LocalDate(year, month, dayOfMonth), LocalTime(hour, minute))
        .toInstant(TimeZone.UTC)
        .toEpochMilliseconds()

    @Test
    fun none_schedulesSameDayNineAm() {
        val now = utcMillis(2026, 9, 21, 8, 0)
        val expected = utcMillis(2026, 9, 21, 9, 0)
        val at = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "2026-09-21",
            unit = RepeatUnit.NONE,
            interval = 1,
            now = now,
        )
        assertEquals(expected, at)
    }

    @Test
    fun none_afterNineAm_noReminder() {
        val now = utcMillis(2026, 9, 21, 10, 0)
        val at = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "2026-09-21",
            unit = RepeatUnit.NONE,
            interval = 1,
            now = now,
        )
        assertNull(at)
    }

    @Test
    fun none_pastDate_noReminder() {
        val now = utcMillis(2026, 9, 21, 8, 0)
        val at = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "2026-09-20",
            unit = RepeatUnit.NONE,
            interval = 1,
            now = now,
        )
        assertNull(at)
    }

    @Test
    fun week_repeat_afterFire_movesToNextWeek() {
        val firedAt = utcMillis(2026, 9, 26, 9, 0)
        val at = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "2026-09-26",
            unit = RepeatUnit.WEEK,
            interval = 1,
            now = firedAt + 1000,
            notBefore = firedAt + 1000,
        )
        assertNotNull(at)
        assertEquals(utcMillis(2026, 10, 3, 9, 0), at)
        assertEquals(7 * day, at!! - utcMillis(2026, 9, 26, 9, 0))
    }

    @Test
    fun week_repeat_sameDayBeforeFireTime_schedulesToday() {
        val now = utcMillis(2026, 9, 26, 18, 0)
        val at = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "2026-09-26",
            unit = RepeatUnit.WEEK,
            interval = 1,
            now = now,
            hourOfDay = 20,
        )
        assertEquals(utcMillis(2026, 9, 26, 20, 0), at)
    }

    @Test
    fun presetHourMinute_alignment() {
        val now = utcMillis(2026, 9, 21, 8, 0)
        val at20 = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "2026-09-21",
            unit = RepeatUnit.NONE,
            interval = 1,
            now = now,
            hourOfDay = 20,
            minuteOfHour = 0,
        )
        assertEquals(utcMillis(2026, 9, 21, 20, 0), at20)

        val at1230 = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "2026-09-21",
            unit = RepeatUnit.NONE,
            interval = 1,
            now = now,
            hourOfDay = 12,
            minuteOfHour = 30,
        )
        assertEquals(utcMillis(2026, 9, 21, 12, 30), at1230)
    }

    @Test
    fun presetAfterFireTime_null() {
        val now = utcMillis(2026, 9, 21, 21, 0)
        val at = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "2026-09-21",
            unit = RepeatUnit.NONE,
            interval = 1,
            now = now,
            hourOfDay = 20,
        )
        assertNull(at)
    }

    @Test
    fun dailyRepeat_olderThan20000Days_stillSchedulesNextSlot() {
        // Before the fix, resolveNextDate froze at 2024-10-04 and nextReminderMillis returned null forever.
        val beforeSlot = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "1970-01-01",
            unit = RepeatUnit.DAY,
            interval = 1,
            now = utcMillis(2026, 12, 22, 8, 0),
            hourOfDay = 9,
            minuteOfHour = 0,
        )
        assertEquals(utcMillis(2026, 12, 22, 9, 0), beforeSlot)

        val afterSlot = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "1970-01-01",
            unit = RepeatUnit.DAY,
            interval = 1,
            now = utcMillis(2026, 12, 22, 15, 30),
            hourOfDay = 9,
            minuteOfHour = 0,
        )
        assertEquals(utcMillis(2026, 12, 23, 9, 0), afterSlot)
    }

    @Test
    fun extremeInterval_reminderDoesNotOverflowAndUsesClampedStep() {
        val at = ReminderTiming.nextReminderMillisUtc(
            anchorDate = "2020-01-01",
            unit = RepeatUnit.YEAR,
            interval = Int.MAX_VALUE,
            now = utcMillis(2026, 12, 22, 8, 0),
            hourOfDay = 9,
            minuteOfHour = 0,
        )
        // Interval is clamped to domain max 999 -> 2020 + 999 = 3019-01-01.
        assertEquals(utcMillis(3019, 1, 1, 9, 0), at)
    }

    @Test
    fun chainedReminderSlots_monthlyAndEveryTwoWeeks_eachAdvanceToNextPeriod() {
        // Contract relied on by iOS multi-slot pre-scheduling: chaining (now, notBefore) = previous fire
        // yields successive occurrences rather than repeating the first one or returning null.
        val monthlyFires = mutableListOf<Long>()
        var cutoff = utcMillis(2026, 12, 22, 10, 0) // today is 2026-12-22, after 09:00
        repeat(4) {
            val next = ReminderTiming.nextReminderMillisUtc(
                anchorDate = "2026-12-15",
                unit = RepeatUnit.MONTH,
                interval = 1,
                now = cutoff,
                hourOfDay = 9,
                minuteOfHour = 0,
                notBefore = cutoff,
            )
            assertNotNull(next)
            monthlyFires.add(next)
            cutoff = next
        }
        assertEquals(
            listOf(
                utcMillis(2027, 1, 15, 9, 0),
                utcMillis(2027, 2, 15, 9, 0),
                utcMillis(2027, 3, 15, 9, 0),
                utcMillis(2027, 4, 15, 9, 0),
            ),
            monthlyFires,
        )

        // Every 2 weeks from Monday 2026-12-21: occurrences Dec 21, Jan 4, Jan 18, Feb 1.
        val biweeklyFires = mutableListOf<Long>()
        var biCutoff = utcMillis(2026, 12, 21, 10, 0)
        repeat(3) {
            val next = ReminderTiming.nextReminderMillisUtc(
                anchorDate = "2026-12-21",
                unit = RepeatUnit.WEEK,
                interval = 2,
                now = biCutoff,
                hourOfDay = 9,
                minuteOfHour = 0,
                notBefore = biCutoff,
            )
            assertNotNull(next)
            biweeklyFires.add(next)
            biCutoff = next
        }
        assertEquals(
            listOf(
                utcMillis(2027, 1, 4, 9, 0),
                utcMillis(2027, 1, 18, 9, 0),
                utcMillis(2027, 2, 1, 9, 0),
            ),
            biweeklyFires,
        )
    }

    @Test
    fun futureNotBefore_skipsToSlotAfterCutoffInsteadOfReturningNull() {
        val now = utcMillis(2026, 12, 22, 8, 0)
        // Cutoff 3 days in the future: DAY 09:00 first slot after cutoff is 2026-12-25 09:00.
        assertEquals(
            utcMillis(2026, 12, 25, 9, 0),
            ReminderTiming.nextReminderMillisUtc(
                anchorDate = "2026-12-01", unit = RepeatUnit.DAY, interval = 1,
                now = now, hourOfDay = 9, minuteOfHour = 0,
                notBefore = utcMillis(2026, 12, 25, 8, 0),
            ),
        )
        // Cutoff 08:00 > 07:00 slot -> next day's 07:00 (still strictly after cutoff).
        assertEquals(
            utcMillis(2026, 12, 26, 7, 0),
            ReminderTiming.nextReminderMillisUtc(
                anchorDate = "2026-12-01", unit = RepeatUnit.DAY, interval = 1,
                now = now, hourOfDay = 7, minuteOfHour = 0,
                notBefore = utcMillis(2026, 12, 25, 8, 0),
            ),
        )
    }

    @Test
    fun pastNotBefore_neverReturnsFireTimeBeforeNow() {
        val now = utcMillis(2026, 12, 22, 15, 0)
        // 09:00 already past relative to now -> must advance to next day 09:00, not return today's 09:00.
        assertEquals(
            utcMillis(2026, 12, 23, 9, 0),
            ReminderTiming.nextReminderMillisUtc(
                anchorDate = "2026-12-01", unit = RepeatUnit.DAY, interval = 1,
                now = now, hourOfDay = 9, minuteOfHour = 0,
                notBefore = utcMillis(2026, 12, 20, 9, 0),
            ),
        )
        // 16:00 later today -> valid slot today at 16:00.
        assertEquals(
            utcMillis(2026, 12, 22, 16, 0),
            ReminderTiming.nextReminderMillisUtc(
                anchorDate = "2026-12-01", unit = RepeatUnit.DAY, interval = 1,
                now = now, hourOfDay = 16, minuteOfHour = 0,
                notBefore = utcMillis(2026, 12, 20, 9, 0),
            ),
        )
    }

    @Test
    fun weeklyRepeat_nonUtcTimeZone_keepsWallClockAcrossDst() {
        val zone = TimeZone.of("America/New_York")
        // Monday 2027-03-08 09:00 EST (UTC-5, before US DST starts on 2027-03-14) == 14:00 UTC.
        val beforeDstNow = LocalDateTime(LocalDate(2027, 3, 8), LocalTime(8, 0))
            .toInstant(zone).toEpochMilliseconds()
        val slotBeforeDst = ReminderTiming.nextReminderMillis(
            anchorDate = "2027-03-08", unit = RepeatUnit.WEEK, interval = 1,
            now = beforeDstNow, hourOfDay = 9, minuteOfHour = 0,
            zone = zone, notBefore = beforeDstNow,
        )
        assertEquals(utcMillis(2027, 3, 8, 14, 0), slotBeforeDst)

        // Next Monday after spring-forward (2027-03-15 09:00 is EDT, UTC-4) == 13:00 UTC:
        // wall-clock 09:00 stays 09:00, not drifting to 10:00 by adding fixed 24h milliseconds.
        val afterSlotCutoff = (slotBeforeDst ?: error("null slotBeforeDst")) + 60_000L
        val slotAfterDst = ReminderTiming.nextReminderMillis(
            anchorDate = "2027-03-08", unit = RepeatUnit.WEEK, interval = 1,
            now = afterSlotCutoff, hourOfDay = 9, minuteOfHour = 0,
            zone = zone, notBefore = afterSlotCutoff,
        )
        assertEquals(utcMillis(2027, 3, 15, 13, 0), slotAfterDst)
    }

    @Test
    fun unusedInstantHelper_compiles() {
        // keep Instant import used on all targets
        assertEquals(0L, Instant.fromEpochMilliseconds(0).toEpochMilliseconds())
    }
}
