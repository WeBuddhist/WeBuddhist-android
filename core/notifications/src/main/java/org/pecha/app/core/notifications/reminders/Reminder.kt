package org.pecha.app.core.notifications.reminders

import java.time.ZonedDateTime
import kotlinx.serialization.Serializable
import org.pecha.app.core.notifications.NotificationChannels

/**
 * One daily reminder at a wall-clock time, as Flutter's `DesiredNotification`
 * with `isDailyRepeat` (every local reminder is one). Kept on the device so
 * the alarm can post it and set the next day's without the app running.
 */
@Serializable
data class Reminder(
    /** A [org.pecha.app.core.notifications.NotificationIdScheme] daily-repeat id. */
    val id: Int,
    val hour: Int,
    val minute: Int,
    val title: String,
    val body: String,
    /** Handed to the app when the notification is tapped (Flutter `notification_nav`). */
    val payload: String? = null,
    val channelId: String = NotificationChannels.routineBlock.id,
) {
    init {
        require(hour in 0..23 && minute in 0..59) { "Not a time of day: $hour:$minute" }
    }
}

/**
 * The next time [hour]:[minute] comes round in [now]'s zone: today unless it
 * is already past, then tomorrow (Flutter: `isBefore(now)` → add a day). A
 * time skipped by a DST change moves forward by the gap.
 */
fun nextFire(now: ZonedDateTime, hour: Int, minute: Int): ZonedDateTime {
    val today = now.toLocalDate().atTime(hour, minute).atZone(now.zone)
    return if (today.isBefore(now)) now.toLocalDate().plusDays(1).atTime(hour, minute).atZone(now.zone) else today
}
