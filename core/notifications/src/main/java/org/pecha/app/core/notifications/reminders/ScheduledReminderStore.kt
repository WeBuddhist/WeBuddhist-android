package org.pecha.app.core.notifications.reminders

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

/**
 * The reminders that have an alarm set, by id. AlarmManager cannot list its
 * alarms (Flutter read the plugin's pending list), so this is what the sync
 * diffs against and what a reboot sets again.
 */
class ScheduledReminderStore(private val store: DataStore<Preferences>) {
    suspend fun all(): Map<Int, Reminder> = decode(store.data.first()[REMINDERS])

    suspend fun put(reminder: Reminder) = update { it + (reminder.id to reminder) }

    suspend fun remove(id: Int) = update { it - id }

    private suspend fun update(change: (Map<Int, Reminder>) -> Map<Int, Reminder>) {
        store.edit { prefs -> prefs[REMINDERS] = json.encodeToString(change(decode(prefs[REMINDERS])).values.toList()) }
    }

    /** Unreadable data reads as none: the next sync schedules everything again. */
    private fun decode(raw: String?): Map<Int, Reminder> =
        raw?.let { runCatching { json.decodeFromString<List<Reminder>>(it) }.getOrNull() }.orEmpty().associateBy { it.id }

    companion object {
        const val NAME = "scheduled_reminders"
        private val REMINDERS = stringPreferencesKey("reminders")
        private val json = Json { ignoreUnknownKeys = true }
    }
}
