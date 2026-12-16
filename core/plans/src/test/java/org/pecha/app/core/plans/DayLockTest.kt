package org.pecha.app.core.plans

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `day_lock_test.dart` (WeBuddhist-app d3a07e671). */
class DayLockTest {
    private val unlocksAt = Instant.parse("2026-12-08T05:00:00Z")
    private val before = unlocksAt.minus(Duration.ofMinutes(1))
    private val after = unlocksAt.plus(Duration.ofMinutes(1))

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun element(text: String): JsonElement = Json.parseToJsonElement(text)

    // lock_mode and unlocks_at

    @Test
    fun `maps the three known modes`() {
        assertEquals(DayLockMode.OPEN, DayLockMode.of(JsonPrimitive("OPEN")))
        assertEquals(DayLockMode.LOCKED, DayLockMode.of(JsonPrimitive("LOCKED")))
        assertEquals(DayLockMode.LOCKED_UNTIL, DayLockMode.of(JsonPrimitive("LOCKED_UNTIL")))
    }

    @Test
    fun `null, unknown and wrong-type values mean no lock`() {
        for (value in listOf(null, element("null"), JsonPrimitive("LOCKED_FOREVER"), JsonPrimitive("locked"), JsonPrimitive(3))) {
            assertNull("$value", DayLockMode.of(value))
        }
    }

    @Test
    fun `parses an unlocks_at with its zone`() {
        assertEquals(unlocksAt, unlocksAtOf(JsonPrimitive("2026-12-08T05:00:00Z")))
        assertEquals(unlocksAt, unlocksAtOf(JsonPrimitive("2026-12-08T10:30:00+05:30")))
    }

    @Test
    fun `a missing or malformed unlocks_at is null`() {
        assertNull(unlocksAtOf(null))
        assertNull(unlocksAtOf(JsonPrimitive("next tuesday")))
        assertNull(unlocksAtOf(JsonPrimitive(12)))
    }

    // isDayLocked

    private fun locked(lock: DayLock, rule: Boolean, now: Instant = Instant.now()) = isDayLocked(lock, lockedByTodaysRule = rule, now = now)

    @Test
    fun `no lock keeps the calendar rule`() {
        assertTrue(locked(DayLock.NONE, rule = true))
        assertFalse(locked(DayLock.NONE, rule = false))
    }

    @Test
    fun `OPEN is open even when the calendar rule would lock it`() {
        assertFalse(locked(DayLock(DayLockMode.OPEN), rule = true))
    }

    @Test
    fun `LOCKED is locked even when the calendar rule would open it`() {
        assertTrue(locked(DayLock(DayLockMode.LOCKED), rule = false))
    }

    @Test
    fun `LOCKED_UNTIL is locked before unlocks_at and open from it`() {
        val lock = DayLock(DayLockMode.LOCKED_UNTIL, unlocksAt)

        assertTrue(locked(lock, rule = false, now = before))
        assertFalse(locked(lock, rule = true, now = unlocksAt))
        assertFalse(locked(lock, rule = true, now = after))
    }

    @Test
    fun `LOCKED_UNTIL with no unlocks_at stays locked`() {
        assertTrue(locked(DayLock(DayLockMode.LOCKED_UNTIL), rule = false, now = after))
    }

    // lockedByCalendar

    private val start = LocalDate.of(2026, 12, 1)

    private fun rule(day: Int, today: LocalDate, lockFutureDays: Boolean = true, preview: Int = 0) =
        lockedByCalendar(start, day, lockFutureDays, preview, today)

    @Test
    fun `a day opens on its calendar date`() {
        val dec3 = LocalDate.of(2026, 12, 3)

        assertFalse(rule(3, dec3))
        assertTrue(rule(4, dec3))
        assertFalse(rule(1, dec3))
    }

    @Test
    fun `never locks when lockFutureDays is off`() {
        assertFalse(rule(30, start, lockFutureDays = false))
    }

    @Test
    fun `preview days open early`() {
        assertFalse(rule(10, start, preview = 10))
        assertTrue(rule(11, start, preview = 10))
    }

    // nextUnlockAt and daysOpenedSince

    @Test
    fun `the next unlock is the soonest future unlocks_at of LOCKED_UNTIL days`() {
        val soon = before.plusSeconds(30)
        val locks = listOf(
            DayLock.NONE,
            DayLock(DayLockMode.LOCKED),
            DayLock(DayLockMode.LOCKED_UNTIL, unlocksAt),
            DayLock(DayLockMode.LOCKED_UNTIL, soon),
            DayLock(DayLockMode.LOCKED_UNTIL, before),
        )

        assertEquals(soon, nextUnlockAt(locks, now = before))
    }

    @Test
    fun `no next unlock when nothing is waiting to open`() {
        assertNull(nextUnlockAt(listOf(DayLock(DayLockMode.LOCKED_UNTIL, unlocksAt), DayLock(DayLockMode.OPEN)), now = unlocksAt))
        assertNull(nextUnlockAt(emptyList(), now = before))
    }

    @Test
    fun `lists the refused days whose timed lock has passed`() {
        val serverLocks = mapOf(
            2 to DayLock(DayLockMode.LOCKED_UNTIL, unlocksAt),
            3 to DayLock(DayLockMode.LOCKED_UNTIL, after),
            4 to DayLock(DayLockMode.LOCKED),
        )

        assertEquals(emptySet<Int>(), daysOpenedSince(serverLocks, now = before))
        assertEquals(setOf(2), daysOpenedSince(serverLocks, now = unlocksAt))
        assertEquals(setOf(2, 3), daysOpenedSince(serverLocks, now = after.plus(Duration.ofDays(1))))
    }

    // 403 bodies

    @Test
    fun `reads a DAY_LOCKED refusal`() {
        val lock = dayLockFromErrorBody(json("""{"detail":{"error":"Forbidden","code":"DAY_LOCKED","lock_mode":"LOCKED_UNTIL","unlocks_at":"2026-12-08T05:00:00Z"}}"""))

        assertEquals(DayLock(DayLockMode.LOCKED_UNTIL, unlocksAt), lock)
    }

    @Test
    fun `a refusal with an odd mode or no date still reads as locked`() {
        for (detail in listOf(
            """{"code":"DAY_LOCKED","lock_mode":"SOMETHING_NEW"}""",
            """{"code":"DAY_LOCKED","lock_mode":"OPEN"}""",
            """{"code":"DAY_LOCKED","lock_mode":"LOCKED_UNTIL"}""",
            """{"code":"DAY_LOCKED"}""",
        )) {
            assertEquals(detail, DayLock(DayLockMode.LOCKED), dayLockFromErrorBody(json("""{"detail":$detail}""")))
        }
    }

    @Test
    fun `anything else is not a day lock`() {
        assertNull(dayLockFromErrorBody(null))
        assertNull(dayLockFromErrorBody(JsonPrimitive("Forbidden")))
        assertNull(dayLockFromErrorBody(json("""{"detail":"Forbidden"}""")))
        assertNull(dayLockFromErrorBody(json("""{"detail":{"code":"NOT_A_MEMBER"}}""")))
    }

    @Test
    fun `the closing lock is whichever copy closes the day`() {
        val timed = DayLock(DayLockMode.LOCKED_UNTIL, unlocksAt)

        assertEquals(timed, closingLock(listLock = timed, detailLock = DayLock.NONE, now = before))
        assertEquals(DayLock(DayLockMode.LOCKED), closingLock(listLock = timed, detailLock = DayLock(DayLockMode.LOCKED), now = before))
        assertNull(closingLock(listLock = timed, detailLock = null, now = after))
    }

    // Day models carry the lock

    private val lockedDay = """"id":"d4","day_number":4,"lock_mode":"LOCKED_UNTIL","unlocks_at":"2026-12-08T05:00:00Z""""

    @Test
    fun `a plan day parses and keeps its lock through its stored form`() {
        val day = PlanDay.fromJson(json("{$lockedDay}"))!!

        assertEquals(DayLock(DayLockMode.LOCKED_UNTIL, unlocksAt), day.lock)
        assertEquals(day.lock, PlanDay.fromJson(day.toJson())!!.lock)
    }

    @Test
    fun `a plan day with no lock fields has no lock`() {
        val day = PlanDay.fromJson(json("""{"id":"d1","day_number":1}"""))!!

        assertEquals(DayLock.NONE, day.lock)
        assertEquals(DayLock.NONE, PlanDay.fromJson(day.toJson())!!.lock)
    }

    @Test
    fun `the user's day parses its lock`() {
        val day = UserPlanDay.fromJson(json("""{$lockedDay,"tasks":[],"is_completed":false}"""))!!

        assertEquals(DayLock(DayLockMode.LOCKED_UNTIL, unlocksAt), day.lock)
    }
}
