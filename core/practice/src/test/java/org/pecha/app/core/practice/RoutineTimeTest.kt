package org.pecha.app.core.practice

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Flutter has no tests for `routine_time_utils.dart`; these pin what it does. */
class RoutineTimeTest {
    private fun t(h: Int, m: Int) = LocalTime.of(h, m)

    @Test
    fun `12-hour labels`() {
        assertEquals("12:30 PM", formatRoutineTime(t(12, 30)))
        assertEquals("12:05 AM", formatRoutineTime(t(0, 5)))
        assertEquals("6:00 AM", formatRoutineTime(t(6, 0)))
        assertEquals("11:59 PM", formatRoutineTime(t(23, 59)))
    }

    @Test
    fun `API time and time_int`() {
        assertEquals("06:00", formatRoutineTime24h(t(6, 0)))
        assertEquals(600, timeToHHMM(t(6, 0)))
        assertEquals(2359, timeToHHMM(t(23, 59)))
        assertEquals(t(12, 0), hhmmToTime(1200))
        assertEquals(t(0, 0), hhmmToTime(0))
    }

    @Test
    fun `a time_int that is not a time of day is null`() {
        assertNull(hhmmToTime(2400))
        assertNull(hhmmToTime(1260))
        assertNull(hhmmToTime(-5))
    }

    @Test
    fun `minutes wrap around midnight`() {
        assertEquals(t(0, 10), minutesToTime(1450))
        assertEquals(t(23, 50), minutesToTime(-10))
    }

    @Test
    fun `a clear time is kept`() {
        assertEquals(t(8, 0), adjustTimeForMinimumGap(t(8, 0), listOf(t(7, 0), t(9, 0))))
        assertEquals(t(8, 0), adjustTimeForMinimumGap(t(8, 0), emptyList()))
    }

    @Test
    fun `a time too close moves to the nearest clear minute, forward first`() {
        // 8:05 is 5 minutes from 8:00: 8:10 (5 forward) and 7:50 (15 back); forward wins.
        assertEquals(t(8, 10), adjustTimeForMinimumGap(t(8, 5), listOf(t(8, 0))))
        // 7:58 is 2 before 8:00: back 2 to 7:50 is nearer than forward 12 to 8:10.
        assertEquals(t(7, 50), adjustTimeForMinimumGap(t(7, 58), listOf(t(8, 0))))
    }

    @Test
    fun `the gap wraps around midnight`() {
        assertEquals(t(0, 5), adjustTimeForMinimumGap(t(0, 2), listOf(t(23, 55))))
    }

    @Test
    fun `a full routine has no room`() {
        val full = (0 until RoutineData.MAX_BLOCKS).map { t(it, 0) }
        assertNull(adjustTimeForMinimumGap(t(22, 30), full))
        assertFalse(canAddBlock(RoutineData.MAX_BLOCKS))
        assertTrue(canAddBlock(RoutineData.MAX_BLOCKS - 1))
        assertEquals(0, remainingBlockSlots(25))
        assertEquals(17, remainingBlockSlots(3))
    }
}
