package org.pecha.app.core.plans

import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.AuthorizationFailure
import org.pecha.app.core.error.Failure
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.parseApiInstant
import org.pecha.app.core.json.string

/*
 * The author's lock on a plan day (Studio) and the calendar rule used when
 * there is none. Ported from Flutter `plans/domain/day_lock.dart`
 * (WeBuddhist-app d3a07e671). A refused locked day is the error
 * interceptor's 403 `AuthorizationException` (an `AuthorizationFailure` once
 * mapped) with code `DAY_LOCKED`; [dayLockOf] reads the lock off either.
 */

/** How the author locked a day. A day with no lock has none and follows [lockedByCalendar]. */
enum class DayLockMode(val wire: String) {
    /** Always open, even before its calendar date. */
    OPEN("OPEN"),

    /** Closed until the author changes it. */
    LOCKED("LOCKED"),

    /** Closed until `unlocks_at`, the same moment for every user. */
    LOCKED_UNTIL("LOCKED_UNTIL"),
    ;

    companion object {
        /** A missing or unknown value is no lock, so a mode added later never locks a day by mistake. Case matters, as in Flutter. */
        fun of(value: JsonElement?): DayLockMode? =
            (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { v -> entries.firstOrNull { it.wire == v } }
    }
}

/** `unlocks_at`; null when missing or unreadable. */
fun unlocksAtOf(value: JsonElement?): Instant? = (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(::parseApiInstant)

/** A day's author lock: the mode and, for [DayLockMode.LOCKED_UNTIL], when it opens. */
data class DayLock(val mode: DayLockMode? = null, val unlocksAt: Instant? = null) {
    /** Whether the author's lock closes the day at [now]: false for no lock and for OPEN. */
    fun isClosedByAuthor(now: Instant = Instant.now()): Boolean = when (mode) {
        DayLockMode.LOCKED -> true
        DayLockMode.LOCKED_UNTIL -> unlocksAt == null || now.isBefore(unlocksAt)
        DayLockMode.OPEN, null -> false
    }

    companion object {
        val NONE = DayLock()

        /** The lock fields of a day (`lock_mode`, `unlocks_at`). */
        fun fromJson(json: JsonObject) = DayLock(DayLockMode.of(json["lock_mode"]), unlocksAtOf(json["unlocks_at"]))
    }
}

/**
 * Whether a day is closed to the reader. The author's lock wins; with none,
 * [lockedByTodaysRule] ([lockedByCalendar]) decides. A LOCKED_UNTIL day
 * without `unlocks_at` stays locked: opening it would show what the author
 * meant to hide.
 */
fun isDayLocked(lock: DayLock, lockedByTodaysRule: Boolean, now: Instant = Instant.now()): Boolean = when (lock.mode) {
    DayLockMode.OPEN -> false
    DayLockMode.LOCKED, DayLockMode.LOCKED_UNTIL -> lock.isClosedByAuthor(now)
    null -> lockedByTodaysRule
}

/**
 * The rule when the author set no lock: a day opens on its date (start date
 * plus day number minus 1), except days `1..previewUnlockDayCount`, which a
 * series' first plan opens early.
 */
fun lockedByCalendar(
    startDate: LocalDate,
    dayNumber: Int,
    lockFutureDays: Boolean,
    previewUnlockDayCount: Int = 0,
    today: LocalDate = LocalDate.now(),
): Boolean {
    if (!lockFutureDays || dayNumber <= previewUnlockDayCount) return false
    return startDate.plusDays(dayNumber - 1L).isAfter(today)
}

/** The soonest `unlocks_at` after [now] among LOCKED_UNTIL [locks], so a screen can open the day on time; null when none waits. */
fun nextUnlockAt(locks: Iterable<DayLock>, now: Instant = Instant.now()): Instant? =
    locks.filter { it.mode == DayLockMode.LOCKED_UNTIL }.mapNotNull { it.unlocksAt }.filter { it.isAfter(now) }.minOrNull()

/** The refused days (403 `DAY_LOCKED`, by day number) whose lock no longer closes them: their stored refusal must be fetched again. */
fun daysOpenedSince(serverLocks: Map<Int, DayLock>, now: Instant = Instant.now()): Set<Int> =
    serverLocks.filterValues { !it.isClosedByAuthor(now) }.keys

/**
 * The lock in a 403 body, `{"detail": {"code": "DAY_LOCKED", "lock_mode": …,
 * "unlocks_at": …}}`; null when it is not a `DAY_LOCKED` refusal. An odd
 * mode, OPEN or a LOCKED_UNTIL without a date still reads as LOCKED: the
 * server said no.
 */
fun dayLockFromErrorBody(body: JsonElement?): DayLock? = dayLockFromDetail((body as? JsonObject)?.obj("detail"))

private fun dayLockFromDetail(detail: JsonObject?): DayLock? {
    if (detail?.string("code") != DAY_LOCKED) return null
    val mode = DayLockMode.of(detail["lock_mode"])
    val unlocksAt = unlocksAtOf(detail["unlocks_at"])
    return if (mode == DayLockMode.LOCKED_UNTIL && unlocksAt != null) DayLock(mode, unlocksAt) else DayLock(DayLockMode.LOCKED)
}

/**
 * The lock that closes a day now, or null when it is open to read. Either
 * copy may be stored, so the day stays closed if either says so.
 */
fun closingLock(listLock: DayLock? = null, detailLock: DayLock? = null, now: Instant = Instant.now()): DayLock? =
    listOfNotNull(detailLock, listLock).firstOrNull { it.isClosedByAuthor(now) }

/** The 403 code of a refused locked day. */
const val DAY_LOCKED = "DAY_LOCKED"

/** The lock of a refused locked day; null for any other error. */
fun dayLockOf(error: Throwable): DayLock? = (error as? AuthorizationException)?.let { dayLockFromDetail(it.detail) }

/** The lock of a refused locked day (Flutter `DayLockedFailure`); null for any other failure. */
val Failure.dayLock: DayLock? get() = (this as? AuthorizationFailure)?.let { dayLockFromDetail(it.detail) }
