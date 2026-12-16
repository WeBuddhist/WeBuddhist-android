package org.pecha.app.core.spaces

import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId

/**
 * True while [now] is inside an event's dates and its daily window. Ported
 * from Flutter `isEventLiveAt` (`lib/core/utils/event_live_window.dart`).
 *
 * [startTime] and [endTime] are `HH:mm` in [timezone] (an IANA zone such as
 * `Asia/Kolkata`). A missing window, or one that starts and ends at the same
 * minute, means all day; one whose end is before its start runs past
 * midnight. An unknown zone falls back to device time ([deviceZone]).
 */
fun isEventLiveAt(
    now: Instant,
    startDate: Instant? = null,
    endDate: Instant? = null,
    timezone: String? = null,
    startTime: String? = null,
    endTime: String? = null,
    deviceZone: ZoneId = ZoneId.systemDefault(),
): Boolean {
    if (startDate != null && now.isBefore(startDate)) return false
    if (endDate != null && now.isAfter(endDate)) return false

    val start = minutesOfDay(startTime)
    val end = minutesOfDay(endTime)
    if (start == null || end == null || start == end) return true

    val zone = timezone?.takeIf { it.isNotEmpty() }?.let {
        try {
            ZoneId.of(it)
        } catch (_: DateTimeException) {
            null
        }
    } ?: deviceZone
    val local = now.atZone(zone)
    val current = local.hour * 60 + local.minute
    return if (start < end) current in start until end else current >= start || current < end
}

private fun minutesOfDay(value: String?): Int? {
    val parts = value?.split(':') ?: return null
    if (parts.size < 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    return hour * 60 + minute
}

/**
 * The [events] live at [now], featured first, then by most participants;
 * ties keep the backend's order. `GET /events` does not send `featured`
 * today, so in practice the order is by participants. Ported from Flutter
 * `liveEventsAt`.
 */
fun liveEventsAt(events: List<GroupEvent>, now: Instant): List<GroupEvent> =
    events.filter { it.isLiveAt(now) }
        .sortedWith(compareByDescending<GroupEvent> { it.featured }.thenByDescending { it.participantCount })
