package org.pecha.app.core.notifications.reminders

import org.pecha.app.core.notifications.permission.NotificationStatus

internal class FakeAlarms : ReminderAlarms {
    val set = mutableMapOf<Int, Reminder>()
    val log = mutableListOf<String>()
    var failSchedule: Int? = null

    override suspend fun scheduled(): Map<Int, Reminder> = set.toMap()
    override suspend fun schedule(reminder: Reminder) {
        if (reminder.id == failSchedule) error("alarm refused")
        set[reminder.id] = reminder
        log += "schedule ${reminder.id}"
    }
    override suspend fun cancel(id: Int) {
        set.remove(id)
        log += "cancel $id"
    }
}

internal class FakeStatus(var enabled: Boolean = true, var exact: Boolean = true) : NotificationStatus {
    override fun notificationsEnabled() = enabled
    override fun canScheduleExactAlarms() = exact
    override fun isChannelEnabled(channelId: String) = enabled
    override fun isBatteryOptimizationExempt() = true
}

internal fun reminder(id: Int, hour: Int = 7, minute: Int = 0, title: String = "Recite") = Reminder(id, hour, minute, title, "body")
