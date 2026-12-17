package org.pecha.app.core.notifications.reminders

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.pecha.app.core.notifications.NotificationChannelsInstaller
import org.pecha.app.core.notifications.NotificationIdScheme
import org.pecha.app.core.notifications.R
import org.pecha.app.core.notifications.permission.NotificationStatus

/** Posts a reminder when its alarm fires, then sets the next day's (the diagnostic test fires once). */
@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {
    @Inject lateinit var alarms: AndroidReminderAlarms
    @Inject lateinit var status: NotificationStatus
    @Inject lateinit var channels: NotificationChannelsInstaller

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AndroidReminderAlarms.EXTRA_ID, -1)
        goAsyncIo {
            val reminder = alarms.scheduled()[id] ?: return@goAsyncIo // cancelled since
            if (status.notificationsEnabled()) {
                // The process may have started for this alarm alone; posting to a missing channel shows nothing.
                channels.install()
                ReminderNotifications.post(context, reminder)
            }
            // The settings screen's test fires once; the rest repeat daily. Not cancel(): that would take down what was just posted.
            if (id == NotificationIdScheme.DIAGNOSTIC_TEST_ID) alarms.forget(id) else alarms.setNext(reminder)
        }
    }
}

/** Sets every reminder's alarm again after a reboot, a clock or zone change, or an app update. */
@AndroidEntryPoint
class ReminderRestoreReceiver : BroadcastReceiver() {
    @Inject lateinit var alarms: AndroidReminderAlarms

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        goAsyncIo { alarms.restoreAll() }
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}

/** A reminder as a notification on its channel, opening the app with its payload. */
object ReminderNotifications {
    /** The tapped reminder's payload, on the launch intent (Flutter `notification_nav`). */
    const val EXTRA_PAYLOAD = "org.pecha.app.notification.PAYLOAD"

    @SuppressLint("MissingPermission") // checked by the caller: NotificationStatus.notificationsEnabled
    fun post(context: Context, reminder: Reminder) {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            ?.putExtra(EXTRA_PAYLOAD, reminder.payload)
        val tap = launch?.let {
            PendingIntent.getActivity(context, reminder.id, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val notification = NotificationCompat.Builder(context, reminder.channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(reminder.title)
            .setContentText(reminder.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        NotificationManagerCompat.from(context).notify(reminder.id, notification)
    }
}

/** Runs [work] off the main thread while keeping the receiver alive until it ends. */
private fun BroadcastReceiver.goAsyncIo(work: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.IO).launch {
        try {
            work()
        } finally {
            pending.finish()
        }
    }
}
