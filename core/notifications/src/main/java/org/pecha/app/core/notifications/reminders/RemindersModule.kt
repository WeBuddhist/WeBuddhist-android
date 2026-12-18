package org.pecha.app.core.notifications.reminders

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.Optional
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.error.NonFatals
import org.pecha.app.core.notifications.NotificationSettingsStore
import org.pecha.app.core.notifications.permission.NotificationStatus

@Module
@InstallIn(SingletonComponent::class)
internal interface RemindersBindings {
    @Binds fun reminderAlarms(impl: AndroidReminderAlarms): ReminderAlarms

    /** The Practice port binds one; until then the routine has no reminders. */
    @BindsOptionalOf fun routineReminderSource(): RoutineReminderSource
}

@Module
@InstallIn(SingletonComponent::class)
internal object RemindersModule {
    @Provides
    @Singleton
    fun scheduledReminderStore(@ApplicationContext context: Context): ScheduledReminderStore =
        ScheduledReminderStore(context.applicationContext.scheduledRemindersDataStore)

    @Provides
    @Singleton
    fun notificationSyncEngine(
        auth: AuthService,
        settings: NotificationSettingsStore,
        status: NotificationStatus,
        source: Optional<RoutineReminderSource>,
        alarms: ReminderAlarms,
        @AppScope scope: CoroutineScope,
        nonFatals: NonFatals,
    ): NotificationSyncEngine = NotificationSyncEngine(
        session = auth.state,
        toggles = settings.toggles,
        status = status,
        source = source.orElse(RoutineReminderSource { emptyList() }),
        alarms = alarms,
        scope = scope,
        nonFatals = nonFatals,
    )

    @Provides
    @Singleton
    fun notificationSyncBootstrap(
        engine: NotificationSyncEngine,
        auth: AuthService,
        settings: NotificationSettingsStore,
        @AppScope scope: CoroutineScope,
    ): NotificationSyncBootstrap = NotificationSyncBootstrap(engine, auth.state, settings.toggles, scope)
}

private val Context.scheduledRemindersDataStore: DataStore<Preferences> by preferencesDataStore(name = ScheduledReminderStore.NAME)
