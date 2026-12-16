package org.pecha.app.core.practice

import java.time.LocalTime
import kotlin.math.abs

/*
 * Routine times. Ported from Flutter `practice/data/utils/routine_time_utils.dart`
 * (WeBuddhist-app d3a07e671); `TimeOfDay` is `LocalTime` with no seconds.
 */

/** Minimum minutes between two blocks. */
const val MIN_BLOCK_GAP_MINUTES = 10

private const val MINUTES_IN_DAY = 1440

/** How far either way [adjustTimeForMinimumGap] looks: half a day. */
private const val MAX_SEARCH_RADIUS = 720

/** "12:30 PM", "6:05 AM": the routine's own 12-hour label, the same in every language as in Flutter. */
fun formatRoutineTime(time: LocalTime): String {
    val hour = (time.hour % 12).let { if (it == 0) 12 else it }
    val period = if (time.hour < 12) "AM" else "PM"
    return "$hour:${time.minute.toString().padStart(2, '0')} $period"
}

/** "06:00", "23:59": the API's `time`. */
fun formatRoutineTime24h(time: LocalTime): String =
    "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"

/** The API's `time_int`: 6:00 → 600, 23:59 → 2359. */
fun timeToHHMM(time: LocalTime): Int = time.hour * 100 + time.minute

/** `time_int` back to a time; null when it is not a time of day (2460, -5). */
fun hhmmToTime(hhmm: Int): LocalTime? {
    val hour = hhmm / 100
    val minute = hhmm % 100
    if (hhmm < 0 || hour > 23 || minute > 59) return null
    return LocalTime.of(hour, minute)
}

fun timeToMinutes(time: LocalTime): Int = time.hour * 60 + time.minute

/** Minutes since midnight to a time, wrapping past midnight either way. */
fun minutesToTime(minutes: Int): LocalTime {
    val m = Math.floorMod(minutes, MINUTES_IN_DAY)
    return LocalTime.of(m / 60, m % 60)
}

/**
 * The nearest time to [picked] at least [MIN_BLOCK_GAP_MINUTES] from every
 * other block (excluding the one being edited), looking forward first, then
 * back, a minute at a time. [picked] itself when it is already clear; null
 * when the routine is full or no time within half a day is clear.
 */
fun adjustTimeForMinimumGap(picked: LocalTime, existingTimes: List<LocalTime>): LocalTime? {
    if (existingTimes.isEmpty()) return picked
    if (existingTimes.size >= RoutineData.MAX_BLOCKS) return null
    val pickedMin = timeToMinutes(picked)
    val existing = existingTimes.map(::timeToMinutes).sorted()
    if (isClear(pickedMin, existing)) return picked
    for (delta in 1..MAX_SEARCH_RADIUS) {
        val forward = (pickedMin + delta) % MINUTES_IN_DAY
        if (isClear(forward, existing)) return minutesToTime(forward)
        val backward = (pickedMin - delta + MINUTES_IN_DAY) % MINUTES_IN_DAY
        if (isClear(backward, existing)) return minutesToTime(backward)
    }
    return null
}

fun canAddBlock(currentBlockCount: Int): Boolean = currentBlockCount < RoutineData.MAX_BLOCKS

fun remainingBlockSlots(currentBlockCount: Int): Int = (RoutineData.MAX_BLOCKS - currentBlockCount).coerceIn(0, RoutineData.MAX_BLOCKS)

private fun isClear(candidate: Int, existing: List<Int>): Boolean = existing.none { m ->
    var diff = abs(candidate - m)
    if (diff > MAX_SEARCH_RADIUS) diff = MINUTES_IN_DAY - diff
    diff < MIN_BLOCK_GAP_MINUTES
}
