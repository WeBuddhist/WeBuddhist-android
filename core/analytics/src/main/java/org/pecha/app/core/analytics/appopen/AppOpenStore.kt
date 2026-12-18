package org.pecha.app.core.analytics.appopen

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

/** Key-value storage for the open tracking, kept apart from PostHog's own so that its reset() on logout does not touch it. */
interface AppOpenStore {
    suspend fun getString(key: String): String?

    suspend fun getBool(key: String): Boolean?

    suspend fun setString(key: String, value: String)

    suspend fun setBool(key: String, value: Boolean)

    suspend fun remove(key: String)
}

/**
 * The DataStore the Flutter app wrote the same keys to: `SharedPreferencesAsync`
 * on Android is a Preferences DataStore named `FlutterSharedPreferences`,
 * with plain string and boolean keys. Using that file, an update from the
 * Flutter app keeps the last build it opened, with nothing to copy.
 *
 * Only one DataStore may be open per file in a process: anything else that
 * needs this file must go through [flutterSharedPreferencesDataStore].
 */
class DataStoreAppOpenStore(private val dataStore: DataStore<Preferences>) : AppOpenStore {
    override suspend fun getString(key: String) = dataStore.data.first()[stringPreferencesKey(key)]

    override suspend fun getBool(key: String) = dataStore.data.first()[booleanPreferencesKey(key)]

    override suspend fun setString(key: String, value: String) {
        dataStore.edit { it[stringPreferencesKey(key)] = value }
    }

    override suspend fun setBool(key: String, value: Boolean) {
        dataStore.edit { it[booleanPreferencesKey(key)] = value }
    }

    override suspend fun remove(key: String) {
        dataStore.edit {
            it.remove(stringPreferencesKey(key))
            it.remove(booleanPreferencesKey(key))
        }
    }
}

/** Flutter `SharedPreferencesAsync`'s DataStore (shared_preferences_android `SHARED_PREFERENCES_NAME`). */
val Context.flutterSharedPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(name = "FlutterSharedPreferences")
