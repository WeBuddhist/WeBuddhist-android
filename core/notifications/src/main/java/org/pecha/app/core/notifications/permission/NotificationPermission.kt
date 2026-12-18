package org.pecha.app.core.notifications.permission

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the OS allows, read live; never written from the app's own toggles
 * (Flutter "two-layer toggles"). Ported from Flutter `NotificationService`'s
 * status reads, for the settings screen and the reminder scheduler.
 */
interface NotificationStatus {
    /** Notifications are allowed for the app (granted on Android 13+, not blocked before). */
    fun notificationsEnabled(): Boolean

    /** Exact alarms are allowed (Android 12+); true below. */
    fun canScheduleExactAlarms(): Boolean

    /** The channel exists and the user has not muted it; the app-level state below Android 8. */
    fun isChannelEnabled(channelId: String): Boolean

    /** Exempt from battery optimisation, which some OEMs need for reminders on time. */
    fun isBatteryOptimizationExempt(): Boolean
}

@Singleton
class AndroidNotificationStatus @Inject constructor(
    @ApplicationContext private val context: Context,
) : NotificationStatus {
    override fun notificationsEnabled(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    override fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() ?: false
    }

    override fun isChannelEnabled(channelId: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return notificationsEnabled()
        val channel = context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(channelId) ?: return false
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    override fun isBatteryOptimizationExempt(): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true
}

/** Settings pages the app sends the user to; start them from an Activity. */
object NotificationSettingsIntents {
    /** The app's notification settings (Android 8+), else its app info page. */
    fun app(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            appDetails(context)
        }

    /** One channel's settings (Android 8+), else the app's, as Flutter's `openChannelSettings`. */
    fun channel(context: Context, channelId: String): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        } else {
            app(context)
        }

    /** Alarms & reminders for this app (Android 12+); null below, where nothing needs granting. */
    fun exactAlarms(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
        } else {
            null
        }

    /** The system dialog that exempts the app from battery optimisation. */
    @SuppressLint("BatteryLife") // Flutter asks for it too: OEM devices kill reminders otherwise.
    fun batteryOptimization(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())

    private fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
}

/**
 * Whether asking will show the OS dialog. Ported from Flutter
 * `canShowNotificationPrompt`: Android reports "denied" both for someone
 * never asked and for someone who blocked the app, with no rationale in
 * either case; the app's own "asked" flag tells them apart, so a person
 * blocked before the update counts as prompted once more, then never.
 * Used, as in Flutter, only for the `notification_permission_prompted`
 * analytics events (see `rememberNotificationPermissionRequest`).
 */
object PermissionPrompt {
    fun willShowDialog(sdk: Int, granted: Boolean, shouldShowRationale: Boolean, asked: Boolean): Boolean = when {
        granted -> false
        sdk < Build.VERSION_CODES.TIRAMISU -> false // no runtime permission: nothing to ask
        shouldShowRationale -> true
        else -> !asked
    }
}
