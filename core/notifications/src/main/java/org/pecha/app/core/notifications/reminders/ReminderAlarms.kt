package org.pecha.app.core.notifications.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import org.pecha.app.core.notifications.permission.NotificationStatus

/** Sets and clears the daily reminder alarms. */
interface ReminderAlarms {
    /** What has an alarm set now. */
    suspend fun scheduled(): Map<Int, Reminder>

    /** Sets [reminder]'s next alarm, replacing one with the same id. */
    suspend fun schedule(reminder: Reminder)

    /** Clears the alarm and any shown notification with this id (as the Flutter plugin's `cancel`). */
    suspend fun cancel(id: Int)
}

/**
 * AlarmManager alarms that wake [ReminderReceiver], exact when the OS allows
 * it and inexact otherwise, so the reminder still comes, a little late
 * (Flutter `_resolveAndroidScheduleMode`). Each alarm is one-shot; the
 * receiver sets the next day's.
 */
@Singleton
class AndroidReminderAlarms @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: ScheduledReminderStore,
    private val status: NotificationStatus,
) : ReminderAlarms {
    private val alarms get() = context.getSystemService(AlarmManager::class.java)

    override suspend fun scheduled(): Map<Int, Reminder> = store.all()

    override suspend fun schedule(reminder: Reminder) {
        store.put(reminder)
        setAlarm(reminder, nextFire(ZonedDateTime.now(), reminder.hour, reminder.minute))
    }

    override suspend fun cancel(id: Int) {
        forget(id)
        NotificationManagerCompat.from(context).cancel(id)
    }

    /** Drops [id]'s alarm and record but leaves a notification it just posted on screen (a one-shot that has fired). */
    suspend fun forget(id: Int) {
        alarms?.cancel(pendingIntent(context, id))
        store.remove(id)
    }

    /** After a reboot, a clock or zone change, or an update: alarms are gone or point at the old time. */
    suspend fun restoreAll() {
        val now = ZonedDateTime.now()
        store.all().values.forEach { setAlarm(it, nextFire(now, it.hour, it.minute)) }
    }

    /** The day after the one that just fired. A minute ahead, so an alarm a moment early cannot set today's again. */
    suspend fun setNext(reminder: Reminder) {
        setAlarm(reminder, nextFire(ZonedDateTime.now().plusMinutes(1), reminder.hour, reminder.minute))
    }

    private fun setAlarm(reminder: Reminder, at: ZonedDateTime) {
        val manager = alarms ?: return
        val pi = pendingIntent(context, reminder.id)
        val millis = at.toInstant().toEpochMilli()
        if (status.canScheduleExactAlarms()) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
                return
            } catch (e: SecurityException) {
                // Revoked between the check and the call: degrade rather than drop it.
                Log.w(TAG, "Exact alarm refused for ${reminder.id}; setting it inexact")
            }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
    }

    companion object {
        private const val TAG = "ReminderAlarms"
        internal const val EXTRA_ID = "org.pecha.app.reminder.ID"

        internal fun pendingIntent(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
            context,
            id,
            Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
