package org.pecha.app.core.notifications

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The app's own notification toggles: what the user wants. The OS permission
 * is separate and never written from these (Flutter "two-layer toggles").
 * All on until switched off, as in Flutter `NotificationNotifier`.
 */
data class NotificationToggles(
    /** Off cancels every reminder and unregisters push, without touching the OS permission. */
    val master: Boolean = true,
    val routine: Boolean = true,
    val recitation: Boolean = true,
    /** Mala / accumulator blocks. */
    val practice: Boolean = true,
    val timer: Boolean = true,
)

/** The push registration this install keeps between starts. */
interface PushDeviceStore {
    /** The last FCM token, so a token that has not changed is not sent again. */
    suspend fun fcmToken(): String?
    suspend fun setFcmToken(token: String?)

    /** Sent as `device_id`, so a new token updates the same backend record. Made once per install. */
    suspend fun deviceId(): String

    /** The backend's `id` for this registration, needed to delete it; null when not registered. */
    suspend fun serverId(): String?
    suspend fun setServerId(id: String?)
}

/**
 * Notification settings on the device, under the keys the Flutter app used in
 * `shared_preferences` (`StorageKeys`), so moving them over is a copy.
 */
class NotificationSettingsStore(
    private val store: DataStore<Preferences>,
    private val newDeviceId: () -> String = { UUID.randomUUID().toString() },
) : PushDeviceStore {

    val toggles: Flow<NotificationToggles> = store.data.map(::togglesOf).distinctUntilChanged()

    suspend fun setToggles(edit: (NotificationToggles) -> NotificationToggles) {
        store.edit { prefs ->
            val next = edit(togglesOf(prefs))
            prefs[MASTER] = next.master
            prefs[ROUTINE] = next.routine
            prefs[RECITATION] = next.recitation
            prefs[PRACTICE] = next.practice
            prefs[TIMER] = next.timer
        }
    }

    /**
     * Whether this install has asked for the notification permission. Android
     * reports "denied" both before the first ask and after a block; this tells
     * them apart.
     */
    suspend fun permissionAsked(): Boolean = store.data.first()[PERMISSION_ASKED] ?: false

    suspend fun markPermissionAsked() {
        store.edit { it[PERMISSION_ASKED] = true }
    }

    override suspend fun fcmToken(): String? = store.data.first()[FCM_TOKEN]

    override suspend fun setFcmToken(token: String?) = setOrRemove(FCM_TOKEN, token)

    override suspend fun deviceId(): String {
        var id: String? = null
        // One transaction, so two callers at once still get one id.
        store.edit { prefs -> id = prefs[PUSH_DEVICE_ID] ?: newDeviceId().also { prefs[PUSH_DEVICE_ID] = it } }
        return id!!
    }

    override suspend fun serverId(): String? = store.data.first()[PUSH_DEVICE_SERVER_ID]

    override suspend fun setServerId(id: String?) = setOrRemove(PUSH_DEVICE_SERVER_ID, id)

    private fun togglesOf(prefs: Preferences) = NotificationToggles(
        master = prefs[MASTER] ?: true,
        routine = prefs[ROUTINE] ?: true,
        recitation = prefs[RECITATION] ?: true,
        practice = prefs[PRACTICE] ?: true,
        timer = prefs[TIMER] ?: true,
    )

    private suspend fun setOrRemove(key: Preferences.Key<String>, value: String?) {
        store.edit { if (value == null) it.remove(key) else it[key] = value }
    }

    companion object {
        const val NAME = "notification_settings"

        // Flutter `StorageKeys` names, without shared_preferences' `flutter.` prefix.
        internal val MASTER = booleanPreferencesKey("notification_master_enabled")
        internal val ROUTINE = booleanPreferencesKey("notification_routine_enabled")
        internal val RECITATION = booleanPreferencesKey("notification_recitation_enabled")
        internal val PRACTICE = booleanPreferencesKey("notification_practice_enabled")
        internal val TIMER = booleanPreferencesKey("notification_timer_enabled")
        internal val PERMISSION_ASKED = booleanPreferencesKey("notification_permission_asked")
        internal val FCM_TOKEN = stringPreferencesKey("fcm_token")
        internal val PUSH_DEVICE_ID = stringPreferencesKey("push_device_id")
        internal val PUSH_DEVICE_SERVER_ID = stringPreferencesKey("push_device_server_id")
    }
}
