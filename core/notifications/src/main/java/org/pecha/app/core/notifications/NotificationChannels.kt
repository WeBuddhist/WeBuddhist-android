package org.pecha.app.core.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One Android notification channel, as the app registers it.
 *
 * Android binds a channel's sound and importance the first time the channel is
 * created and never changes them afterwards, so [id] must stay the one the
 * Flutter app used: updated installs already hold these channels, with the
 * user's own settings on them.
 */
data class ChannelSpec(
    val id: String,
    val name: String,
    val description: String,
    val importance: Int,
    /** Plays `res/raw/routine` when true; silent when false. */
    val routineSound: Boolean,
    val vibration: Boolean,
)

/**
 * Every channel the app owns. Ported from Flutter
 * `lib/features/notifications/data/channels/notification_channels.dart`; no
 * other file defines channel ids. Names are English, as in Flutter.
 */
object NotificationChannels {
    /** The reminder sound, `res/raw/routine.ogg`, named without its extension. */
    const val ROUTINE_SOUND = "routine"

    val routineBlock = ChannelSpec(
        id = "routine_block_reminder",
        name = "Routine Block Reminder",
        description = "Daily notifications for routine practice blocks",
        importance = NotificationManagerCompat.IMPORTANCE_HIGH,
        routineSound = true,
        vibration = true,
    )

    /**
     * Remote (FCM) notifications. Versioned (`_v2`) in Flutter so the sound
     * reaches installs that held the soundless `push_default`. Must match
     * `com.google.firebase.messaging.default_notification_channel_id` in the
     * manifest, so background pushes land here too.
     */
    val pushDefault = ChannelSpec(
        id = "push_default_v2",
        name = "General Notifications",
        description = "Announcements and updates from WeBuddhist",
        importance = NotificationManagerCompat.IMPORTANCE_HIGH,
        routineSound = true,
        vibration = true,
    )

    /** Silent status readout while a meditation timer runs. */
    val timerSession = ChannelSpec(
        id = "timer_session",
        name = "Meditation Timer",
        description = "Shows the remaining time while a meditation timer is running",
        importance = NotificationManagerCompat.IMPORTANCE_LOW,
        routineSound = false,
        vibration = false,
    )

    /** Start and completion bells, a backstop for when the app cannot ring them. */
    val timerBell = ChannelSpec(
        id = "timer_bell",
        name = "Meditation Timer Bell",
        description = "Rings the bell when a meditation timer starts and finishes",
        importance = NotificationManagerCompat.IMPORTANCE_HIGH,
        routineSound = true,
        vibration = true,
    )

    /** Created on every start; creating an existing channel changes nothing. */
    val all = listOf(routineBlock, pushDefault, timerSession, timerBell)

    /** Silent channels replaced by [timerBell], deleted so they leave system settings. */
    val legacyIds = listOf("timer_complete", "timer_complete_v2")
}

/** Creates [NotificationChannels.all] and deletes the legacy ones (Android 8+). */
@Singleton
class NotificationChannelsInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun install() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val sound = "${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/raw/${NotificationChannels.ROUTINE_SOUND}"
            .toUri()
        val audio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        manager.createNotificationChannels(
            NotificationChannels.all.map { spec ->
                NotificationChannel(spec.id, spec.name, spec.importance).apply {
                    description = spec.description
                    enableVibration(spec.vibration)
                    setSound(if (spec.routineSound) sound else null, if (spec.routineSound) audio else null)
                }
            },
        )
        NotificationChannels.legacyIds.forEach(manager::deleteNotificationChannel)
    }
}
