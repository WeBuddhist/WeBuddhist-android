package org.pecha.app.core.notifications

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NotificationsModule {
    @Provides
    @Singleton
    fun notificationSettingsStore(@ApplicationContext context: Context): NotificationSettingsStore =
        NotificationSettingsStore(context.applicationContext.notificationSettingsDataStore)

    @Provides
    fun pushDeviceStore(store: NotificationSettingsStore): PushDeviceStore = store

    @Provides
    fun flutterNotificationSettingsImport(store: NotificationSettingsStore): FlutterNotificationSettingsImport = store
}

private val Context.notificationSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = NotificationSettingsStore.NAME)
