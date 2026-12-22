package com.numberourdays.app.domain

import com.numberourdays.app.data.DayEvent
import com.numberourdays.app.data.RepeatUnit
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SortEventsTest {

    private val ref = LocalDate(2026, 12, 22)

    private fun event(
        id: String,
        date: String,
        unit: RepeatUnit = RepeatUnit.NONE,
        interval: Int = 1,
        starred: Boolean = false,
    ) = DayEvent(
        id = id,
        title = "T$id",
        date = date,
        starred = starred,
        repeatUnit = unit,
        repeatInterval = interval,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun sortedIds(events: List<DayEvent>): List<String> =
        DateCalculator.sortEvents(events.map { DateCalculator.computeDisplay(it, ref) }).map { it.id }

    @Test
    fun elapsed_mostRecentPastFirst_notCharacterReversed() {
        val events = listOf(
            event("a", "2020-01-15"),
            event("b", "2026-05-10"),
            event("c", "2026-11-20"),
            event("d", "2021-08-25"),
            event("e", "2024-03-03"),
        )
        // Expect 2026-11-20 -> 2026-05-10 -> 2024-03-03 -> 2021-08-25 -> 2020-01-15.
        assertEquals(listOf("c", "b", "e", "d", "a"), sortedIds(events))
    }

    @Test
    fun starredFirst_thenKindRank_thenElapsedDescendingWithinGroups() {
        val events = listOf(
            event("u_el3", "2020-01-15"),
            event("u_cd2", "2027-02-10"),
            event("s_el1", "2025-03-10", starred = true),
            event("u_el1", "2026-11-20"),
            event("u_rep", "2020-01-10", unit = RepeatUnit.DAY, interval = 1),
            event("u_cd1", "2026-12-30"),
            event("s_cd", "2027-05-01", starred = true),
            event("u_today", "2026-12-22"),
            event("s_el2", "2026-06-15", starred = true),
            event("u_el2", "2026-05-10"),
        )
        // Starred: rank 1 (COUNTDOWN) first, then rank 2 ELAPSED by date desc.
        // Unstarred: rank 0 (REPEAT / TODAY, same sortDate -> id asc), rank 1 COUNTDOWN asc, rank 2 ELAPSED desc.
        assertEquals(
            listOf("s_cd", "s_el2", "s_el1", "u_rep", "u_today", "u_cd1", "u_cd2", "u_el1", "u_el2", "u_el3"),
            sortedIds(events),
        )
    }

    @Test
    fun sameSortDate_tieBreaksByIdAscending_andDoesNotMutateInput() {
        val input = listOf(
            event("z", "2026-05-10"),
            event("a", "2026-05-10"),
            event("m", "2026-05-10"),
        )
        val displays = input.map { DateCalculator.computeDisplay(it, ref) }
        val sorted = DateCalculator.sortEvents(displays)
        assertEquals(listOf("a", "m", "z"), sorted.map { it.id })
        // Input order unchanged.
        assertEquals(listOf("z", "a", "m"), input.map { it.id })
        assertTrue(sorted.zipWithNext().all { (x, y) -> x.sortDate >= y.sortDate })
    }

    @Test
    fun countdownWithinRank_sortedByUpcomingDateAscending() {
        val events = listOf(
            event("far", "2027-10-01"),
            event("near", "2026-12-25"),
            event("mid", "2027-01-05"),
        )
        assertEquals(listOf("near", "mid", "far"), sortedIds(events))
    }
}
