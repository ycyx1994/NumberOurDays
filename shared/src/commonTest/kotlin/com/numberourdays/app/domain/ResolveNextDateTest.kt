package com.numberourdays.app.domain

import com.numberourdays.app.data.DayEvent
import com.numberourdays.app.data.RepeatUnit
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResolveNextDateTest {

    @Test
    fun monthEnd_anchorJan31_stepsKeepMonthEnd() {
        val anchor = "2026-01-31"
        assertEquals(
            LocalDate(2026, 2, 28),
            DateCalculator.resolveNextDate(anchor, RepeatUnit.MONTH, 1, LocalDate(2026, 2, 1)),
        )
        assertEquals(
            LocalDate(2026, 3, 31),
            DateCalculator.resolveNextDate(anchor, RepeatUnit.MONTH, 1, LocalDate(2026, 3, 1)),
        )
        assertEquals(
            LocalDate(2026, 4, 30),
            DateCalculator.resolveNextDate(anchor, RepeatUnit.MONTH, 1, LocalDate(2026, 4, 1)),
        )
        assertEquals(
            LocalDate(2026, 1, 31),
            DateCalculator.resolveNextDate(anchor, RepeatUnit.MONTH, 1, LocalDate(2026, 1, 1)),
        )
    }

    @Test
    fun monthEnd_leapFeb_fromJan31() {
        assertEquals(
            LocalDate(2028, 2, 29),
            DateCalculator.resolveNextDate("2028-01-31", RepeatUnit.MONTH, 1, LocalDate(2028, 2, 1)),
        )
        assertEquals(
            LocalDate(2028, 3, 31),
            DateCalculator.resolveNextDate("2028-01-31", RepeatUnit.MONTH, 1, LocalDate(2028, 3, 1)),
        )
    }

    @Test
    fun yearEnd_anchorJan31_staysJan31() {
        assertEquals(
            LocalDate(2027, 1, 31),
            DateCalculator.resolveNextDate("2026-01-31", RepeatUnit.YEAR, 1, LocalDate(2026, 2, 1)),
        )
    }

    @Test
    fun feb29_annual_nonLeapYear_clampsTo228() {
        assertEquals(
            LocalDate(2027, 2, 28),
            DateCalculator.resolveNextDate("2024-02-29", RepeatUnit.YEAR, 1, LocalDate(2026, 3, 1)),
        )
    }

    @Test
    fun feb29_annual_leapYear_keeps229() {
        assertEquals(
            LocalDate(2028, 2, 29),
            DateCalculator.resolveNextDate("2024-02-29", RepeatUnit.YEAR, 1, LocalDate(2027, 3, 1)),
        )
    }

    @Test
    fun plusMonthsFromAnchor_matchesSpec() {
        val a = LocalDate(2026, 1, 31)
        assertEquals(LocalDate(2026, 2, 28), DateCalculator.plusMonthsFromAnchor(a, 1))
        assertEquals(LocalDate(2026, 3, 31), DateCalculator.plusMonthsFromAnchor(a, 2))
        assertEquals(LocalDate(2026, 4, 30), DateCalculator.plusMonthsFromAnchor(a, 3))
    }

    @Test
    fun week_and_day_stillWork() {
        assertEquals(
            LocalDate(2026, 9, 26),
            DateCalculator.resolveNextDate("2026-09-26", RepeatUnit.WEEK, 1, LocalDate(2026, 9, 26)),
        )
        assertEquals(
            LocalDate(2026, 10, 3),
            DateCalculator.resolveNextDate("2026-09-26", RepeatUnit.WEEK, 1, LocalDate(2026, 9, 27)),
        )
        assertEquals(
            LocalDate(2026, 9, 26),
            DateCalculator.resolveNextDate("2026-09-26", RepeatUnit.NONE, 1, LocalDate(2026, 10, 1)),
        )
    }

    @Test
    fun mar31_every2Months_keepsDayWhenPossible() {
        val a = LocalDate(2026, 3, 31)
        assertEquals(LocalDate(2026, 5, 31), DateCalculator.plusMonthsFromAnchor(a, 2))
        assertEquals(LocalDate(2026, 7, 31), DateCalculator.plusMonthsFromAnchor(a, 4))
        assertEquals(LocalDate(2026, 9, 30), DateCalculator.plusMonthsFromAnchor(a, 6))
        assertEquals(LocalDate(2026, 11, 30), DateCalculator.plusMonthsFromAnchor(a, 8))
    }

    @Test
    fun mar31_every2Months_resolveNext() {
        val anchor = "2026-03-31"
        assertEquals(
            LocalDate(2026, 5, 31),
            DateCalculator.resolveNextDate(anchor, RepeatUnit.MONTH, 2, LocalDate(2026, 4, 1)),
        )
        assertEquals(
            LocalDate(2026, 7, 31),
            DateCalculator.resolveNextDate(anchor, RepeatUnit.MONTH, 2, LocalDate(2026, 6, 1)),
        )
        assertEquals(
            LocalDate(2026, 9, 30),
            DateCalculator.resolveNextDate(anchor, RepeatUnit.MONTH, 2, LocalDate(2026, 8, 1)),
        )
    }

    @Test
    fun interval3_fromDec31() {
        val a = LocalDate(2026, 12, 31)
        assertEquals(LocalDate(2027, 3, 31), DateCalculator.plusMonthsFromAnchor(a, 3))
        assertEquals(LocalDate(2027, 6, 30), DateCalculator.plusMonthsFromAnchor(a, 6))
    }

    @Test
    fun dailyRepeat_olderThan20000Days_resolvesRefAndAdvancesEveryDay() {
        val anchor = "1970-01-01"
        // 1970-01-01 + 20000 days == 2024-10-04 (old guard froze exactly here).
        assertEquals(
            LocalDate(2024, 10, 4),
            DateCalculator.resolveNextDate(anchor, RepeatUnit.DAY, 1, LocalDate(2024, 10, 4)),
        )
        assertEquals(
            LocalDate(2024, 10, 5),
            DateCalculator.resolveNextDate(anchor, RepeatUnit.DAY, 1, LocalDate(2024, 10, 5)),
        )
        val refs = listOf(LocalDate(2026, 12, 22), LocalDate(2026, 12, 23), LocalDate(2027, 1, 1))
        for (ref in refs) {
            val display = DateCalculator.computeDisplay(
                DayEvent(id = "d1", title = "打卡", date = anchor, repeatUnit = RepeatUnit.DAY, repeatInterval = 1),
                ref,
            )
            assertEquals(ref.toString(), display.nextDate)
            assertEquals("今天", display.label)
            assertEquals(0, display.days)
        }
    }

    @Test
    fun dailyRepeat_ancientAnchorWithInterval_matchesModuloSchedule() {
        val anchor = LocalDate(1970, 1, 1)
        val interval = 7
        for (ref in listOf(LocalDate(2026, 12, 22), LocalDate(2026, 12, 25), LocalDate(2024, 10, 5), anchor)) {
            val actual = DateCalculator.resolveNextDate("1970-01-01", RepeatUnit.DAY, interval, ref)
            val daysFromAnchor = DateCalculator.diffDays(anchor, ref)
            val stepDays = (interval - (daysFromAnchor % interval)) % interval
            val expected = ref.plus(DatePeriod(days = stepDays.toInt()))
            assertEquals(expected, actual)
            assertTrue(actual >= ref)
        }
    }

    @Test
    fun resolveNextDate_matchesAnchorSteppingOracleAcrossDateGrid() {
        fun oracle(anchorDate: String, unit: RepeatUnit, step: Int, ref: LocalDate): LocalDate {
            val anchor = LocalDate.parse(anchorDate)
            var k = 0L
            while (true) {
                val candidate = when (unit) {
                    RepeatUnit.DAY -> anchor.plus(DatePeriod(days = (k * step).toInt()))
                    RepeatUnit.WEEK -> anchor.plus(DatePeriod(days = (k * step * 7).toInt()))
                    RepeatUnit.MONTH -> DateCalculator.plusMonthsFromAnchor(anchor, k * step)
                    RepeatUnit.YEAR -> DateCalculator.plusYearsFromAnchor(anchor, k * step)
                    RepeatUnit.NONE -> return anchor
                }
                if (candidate >= ref) return candidate
                k++
            }
        }

        val anchors = listOf("2025-01-31", "2024-02-29", "2025-12-31", "2026-03-31", "2020-07-15", "1899-01-31", "1904-02-29")
        val combos = listOf(
            RepeatUnit.DAY to 1, RepeatUnit.DAY to 3, RepeatUnit.DAY to 17,
            RepeatUnit.WEEK to 1, RepeatUnit.WEEK to 2, RepeatUnit.WEEK to 5,
            RepeatUnit.MONTH to 1, RepeatUnit.MONTH to 2, RepeatUnit.MONTH to 7,
            RepeatUnit.YEAR to 1, RepeatUnit.YEAR to 4,
        )
        // Sweep every day of 2026 across month-end / leap / far-past anchors, including ancient anchors
        // with large steps where the oracle still finishes in bounded iterations.
        var day = LocalDate(2026, 1, 1)
        val end = LocalDate(2026, 12, 31)
        while (day <= end) {
            for (anchor in anchors) {
                for ((unit, step) in combos) {
                    if (anchor < "1950" && (unit == RepeatUnit.DAY || unit == RepeatUnit.WEEK)) continue
                    assertEquals(
                        oracle(anchor, unit, step, day),
                        DateCalculator.resolveNextDate(anchor, unit, step, day),
                        "anchor=$anchor unit=$unit step=$step ref=$day",
                    )
                }
            }
            day = day.plus(DatePeriod(days = 1))
        }
    }

    @Test
    fun computeDisplay_extremeIntervalInput_doesNotOverflowOrThrow() {
        val ref = LocalDate(2026, 12, 22)
        for (unit in listOf(RepeatUnit.DAY, RepeatUnit.WEEK, RepeatUnit.MONTH, RepeatUnit.YEAR)) {
            for (rawInterval in listOf(Int.MAX_VALUE, Int.MIN_VALUE, -10, 0)) {
                val display = DateCalculator.computeDisplay(
                    DayEvent(id = "x", title = "x", date = "2020-01-01", repeatUnit = unit, repeatInterval = rawInterval),
                    ref,
                )
                assertTrue(display.days >= 0)
                assertTrue(DateCalculator.isValidDate(display.nextDate), "nextDate=${display.nextDate}")
            }
        }
    }
}
