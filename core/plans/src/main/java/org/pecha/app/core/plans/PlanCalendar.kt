package org.pecha.app.core.plans

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/*
 * Plan calendar rules. Ported from Flutter `plans/data/utils/plan_utils.dart`
 * and `plan_date_format.dart` (WeBuddhist-app d3a07e671). Flutter passes
 * `DateTime`s and keeps their local date; here the callers pass that date.
 */

private val CALENDAR_DATE_PREFIX = Regex("""^(\d{4})-(\d{2})-(\d{2})""")

/**
 * A backend calendar date (`2026-05-14T00:00:00.000Z`) as that day.
 * Plan start dates come as UTC midnight but mean a calendar day, so the
 * date part is kept as it is, whatever the device's zone: converting the
 * instant would make it May 13 in Toronto. Null when blank or unreadable.
 */
fun parseCalendarDate(value: String?): LocalDate? {
    val match = value?.let { CALENDAR_DATE_PREFIX.find(it) } ?: return null
    val (year, month, day) = match.destructured
    return runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
}

/** Calendar days from [from] to [to]; negative when [to] is earlier. */
fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()

/** Today's day of a plan begun on [startedAt]: 1 on and before the start, at most [totalDays]. */
fun calculateSelectedDay(startedAt: LocalDate, totalDays: Int, today: LocalDate = LocalDate.now()): Int {
    if (!today.isAfter(startedAt)) return 1
    return minOf(daysBetween(startedAt, today) + 1, totalDays)
}

/** The day number (from 1) of [forDate] in a plan whose Day 1 is [planStartDate]: 0 before it, at most [totalDays]. */
fun dayNumberFor(planStartDate: LocalDate, forDate: LocalDate, totalDays: Int): Int {
    if (forDate.isBefore(planStartDate)) return 0
    return minOf(daysBetween(planStartDate, forDate) + 1, totalDays)
}

/**
 * Past days, from Day 1, the user has not completed. Today does not count
 * while the plan runs (there is still time), but the last day does once the
 * plan is over. [lockedDays], closed by the author now, cannot be completed,
 * so they do not count either. [planStartDate] is the plan's start date, or
 * the day the user began it.
 */
fun calculateMissedDays(
    planStartDate: LocalDate,
    totalDays: Int,
    completionStatus: Map<Int, Boolean>,
    lockedDays: Set<Int> = emptySet(),
    today: LocalDate = LocalDate.now(),
): Int {
    val lastPlanDay = planStartDate.plusDays(totalDays - 1L)
    val upperBound = if (today.isAfter(lastPlanDay)) totalDays else dayNumberFor(planStartDate, today, totalDays) - 1
    return (1..upperBound).count { day -> completionStatus[day] != true && day !in lockedDays }
}

/**
 * Plan and series date labels, `1 May 2025 - 2 Dec 2025`: fixed English
 * month names, so every locale shows the same string (Flutter
 * `PlanDateFormat`).
 */
object PlanDateFormat {
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun formatDate(date: LocalDate, includeYear: Boolean = true): String {
        val dayAndMonth = "${date.dayOfMonth} ${MONTHS[date.monthValue - 1]}"
        return if (includeYear) "$dayAndMonth ${date.year}" else dayAndMonth
    }

    fun formatRange(start: LocalDate, end: LocalDate, includeYear: Boolean = true) =
        "${formatDate(start, includeYear)} - ${formatDate(end, includeYear)}"

    /** Null when either end is missing. */
    fun formatRangeOrNull(start: LocalDate?, end: LocalDate?, includeYear: Boolean = true): String? =
        if (start == null || end == null) null else formatRange(start, end, includeYear)

    /** One date when [end] is missing, else the range; null without [start]. */
    fun formatRangeOrSingle(start: LocalDate?, end: LocalDate?, includeYear: Boolean = true): String? = when {
        start == null -> null
        end == null -> formatDate(start, includeYear)
        else -> formatRange(start, end, includeYear)
    }
}
