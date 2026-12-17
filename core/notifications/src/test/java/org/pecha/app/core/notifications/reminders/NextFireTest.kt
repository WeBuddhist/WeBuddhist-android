package org.pecha.app.core.notifications.reminders

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** Flutter's fire-time rule (`computeFor*Block`): today unless already past, then tomorrow. */
class NextFireTest {
    private val zone = ZoneId.of("Asia/Thimphu")
    private fun at(day: Int, h: Int, m: Int, s: Int = 0) = ZonedDateTime.of(2026, 12, day, h, m, s, 0, zone)

    @Test fun `a time later today fires today`() = assertEquals(at(17, 18, 30), nextFire(at(17, 9, 0), 18, 30))

    @Test fun `a time already passed rolls to tomorrow`() = assertEquals(at(18, 6, 0), nextFire(at(17, 9, 0), 6, 0))

    @Test fun `the exact minute is not past`() = assertEquals(at(17, 9, 0), nextFire(at(17, 9, 0), 9, 0))

    @Test fun `a second after is past`() = assertEquals(at(18, 9, 0), nextFire(at(17, 9, 0, 1), 9, 0))

    @Test fun `a time skipped by DST moves forward by the gap`() {
        val ny = ZoneId.of("America/New_York")
        val now = ZonedDateTime.of(2026, 3, 8, 0, 30, 0, 0, ny) // clocks jump 02:00 → 03:00
        assertEquals(ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, ny), nextFire(now, 2, 30))
    }
}
