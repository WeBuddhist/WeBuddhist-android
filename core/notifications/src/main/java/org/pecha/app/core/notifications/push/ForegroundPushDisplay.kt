package org.pecha.app.core.notifications.push

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.pecha.app.core.notifications.NotificationChannels
import org.pecha.app.core.notifications.NotificationChannelsInstaller
import org.pecha.app.core.notifications.R
import org.pecha.app.core.notifications.permission.NotificationStatus

/** Shows a push that came while the app is open. Fakes implement it in tests. */
fun interface ForegroundPushDisplay {
    fun show(message: PushMessage)
}

/**
 * A foreground push as a notification on `push_default_v2`. Its tap opens
 * the app with the push's data in [EXTRA_PUSH_DATA], the way the OS puts a
 * background push's data on the launch intent.
 */
class AndroidForegroundPushDisplay(
    private val context: Context,
    private val status: NotificationStatus,
    private val channels: NotificationChannelsInstaller,
    private val now: () -> Long = System::currentTimeMillis,
) : ForegroundPushDisplay {
    @SuppressLint("MissingPermission") // checked: NotificationStatus.notificationsEnabled
    override fun show(message: PushMessage) {
        if (!status.notificationsEnabled()) return
        channels.install()
        // Time-based id in the 31-bit range, as Flutter's.
        val id = (now() % (1L shl 31)).toInt()
        val data = Bundle().apply { message.data.forEach { (k, v) -> putString(k, v) } }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            ?.putExtra(EXTRA_PUSH_DATA, data)
        val tap = launch?.let { PendingIntent.getActivity(context, id, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        val notification = NotificationCompat.Builder(context, NotificationChannels.pushDefault.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    companion object {
        /** A tapped foreground push's data, as a Bundle of strings, on the launch intent. */
        const val EXTRA_PUSH_DATA = "org.pecha.app.notification.PUSH_DATA"
    }
}
