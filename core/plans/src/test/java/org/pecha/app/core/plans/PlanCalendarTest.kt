package org.pecha.app.core.plans

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Ported from Flutter `plan_utils_test.dart` (WeBuddhist-app d3a07e671), plus the other calendar rules and date labels. */
class PlanCalendarTest {
    private fun date(month: Int, day: Int, year: Int = 2026) = LocalDate.of(year, month, day)

    @Test
    fun `daysBetween counts calendar days`() {
        assertEquals(1, daysBetween(date(9, 1), date(9, 2)))
        assertEquals(0, daysBetween(date(9, 24), date(9, 24)))
        assertEquals(3, daysBetween(date(8, 30), date(9, 2)))
        assertEquals(-1, daysBetween(date(9, 2), date(9, 1)))
    }

    @Test
    fun `a calendar date keeps its day whatever the zone`() {
        assertEquals(date(5, 14), parseCalendarDate("2026-05-14T00:00:00.000Z"))
        assertEquals(date(5, 14), parseCalendarDate("2026-05-14"))
        assertNull(parseCalendarDate(""))
        assertNull(parseCalendarDate("14/05/2026"))
        assertNull(parseCalendarDate("2026-02-30"))
        assertNull(parseCalendarDate(null))
    }

    @Test
    fun `the selected day counts from the start and stops at the last day`() {
        assertEquals(1, calculateSelectedDay(date(9, 1), 21, today = date(8, 30)))
        assertEquals(1, calculateSelectedDay(date(9, 1), 21, today = date(9, 1)))
        assertEquals(5, calculateSelectedDay(date(9, 1), 21, today = date(9, 5)))
        assertEquals(21, calculateSelectedDay(date(9, 1), 21, today = date(12, 1)))
    }

    @Test
    fun `the day number of a date is 0 before the start`() {
        assertEquals(0, dayNumberFor(date(9, 1), date(8, 31), 7))
        assertEquals(1, dayNumberFor(date(9, 1), date(9, 1), 7))
        assertEquals(7, dayNumberFor(date(9, 1), date(9, 30), 7))
    }

    @Test
    fun `missed days leave out today while the plan runs`() {
        // Day 4 of 7: days 1 to 3 are past; 2 is done, 3 is locked by the author.
        val missed = calculateMissedDays(date(9, 1), 7, mapOf(2 to true, 4 to false), lockedDays = setOf(3), today = date(9, 4))

        assertEquals(1, missed)
    }

    @Test
    fun `missed days include the last day once the plan is over`() {
        assertEquals(6, calculateMissedDays(date(9, 1), 7, mapOf(2 to true), today = date(9, 20)))
        assertEquals(0, calculateMissedDays(date(9, 1), 7, emptyMap(), today = date(8, 1)))
    }

    @Test
    fun `date labels use fixed English months`() {
        assertEquals("1 May 2025", PlanDateFormat.formatDate(date(5, 1, 2025)))
        assertEquals("2 Dec", PlanDateFormat.formatDate(date(12, 2, 2025), includeYear = false))
        assertEquals("1 May 2025 - 2 Dec 2025", PlanDateFormat.formatRange(date(5, 1, 2025), date(12, 2, 2025)))
        assertNull(PlanDateFormat.formatRangeOrNull(date(5, 1), null))
        assertEquals("1 May 2026", PlanDateFormat.formatRangeOrSingle(date(5, 1), null))
        assertNull(PlanDateFormat.formatRangeOrSingle(null, date(5, 1)))
    }

    /** Ported from Flutter `plan_day_lock_storage_test.dart`. */
    @Test
    fun `locked days are not missed`() {
        val today = date(9, 15)
        val start = today.minusDays(4)

        assertEquals(3, calculateMissedDays(start, 10, mapOf(1 to true), today = today))
        assertEquals(2, calculateMissedDays(start, 10, mapOf(1 to true), lockedDays = setOf(3, 8), today = today))
    }
}
