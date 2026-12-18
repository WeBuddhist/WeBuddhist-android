package org.pecha.app.core.notifications.push

import android.content.Context
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.Optional
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import org.pecha.app.core.analytics.EntryAnalytics
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.network.ApiV1
import org.pecha.app.core.notifications.NotificationChannelsInstaller
import org.pecha.app.core.notifications.NotificationSettingsStore
import org.pecha.app.core.notifications.permission.NotificationStatus
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
internal interface PushBindings {
    /** The chat port binds one; until then a room push's prayer requests fall back to Home. */
    @BindsOptionalOf fun pushRoomLookup(): PushRoomLookup
}

@Module
@InstallIn(SingletonComponent::class)
internal object PushModule {
    @Provides
    fun pushDeviceApi(@ApiV1 retrofit: Retrofit): PushDeviceApi = retrofit.create(PushDeviceApi::class.java)

    @Provides
    fun pushDeviceRemote(api: PushDeviceApi): PushDeviceRemote = ApiPushDeviceRemote(api)

    @Provides
    fun pushMessaging(): PushMessaging = FirebasePushMessaging()

    @Provides
    @Singleton
    fun foregroundPushFilter(): ForegroundPushFilter = ForegroundPushFilter()

    @Provides
    fun foregroundPushDisplay(
        @ApplicationContext context: Context,
        status: NotificationStatus,
        channels: NotificationChannelsInstaller,
    ): ForegroundPushDisplay = AndroidForegroundPushDisplay(context.applicationContext, status, channels)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Provides
    @Singleton
    fun pushRegistration(
        messaging: PushMessaging,
        remote: PushDeviceRemote,
        settings: NotificationSettingsStore,
        filter: ForegroundPushFilter,
        display: ForegroundPushDisplay,
        @AppScope scope: CoroutineScope,
    ): PushRegistration = PushRegistration(
        messaging = messaging,
        remote = remote,
        store = settings,
        toggles = { settings.toggles.first() },
        filter = filter,
        display = display,
        // One coroutine at a time: the registration's state needs no locks.
        scope = CoroutineScope(scope.coroutineContext + Dispatchers.IO.limitedParallelism(1)),
    )

    @Provides
    @Singleton
    fun pushBootstrap(
        registration: PushRegistration,
        auth: AuthService,
        settings: NotificationSettingsStore,
        @AppScope scope: CoroutineScope,
    ): PushBootstrap = PushBootstrap(registration, auth.state, settings.toggles, scope)

    @Provides
    @Singleton
    fun pushTaps(@AppScope scope: CoroutineScope, lookup: Optional<PushRoomLookup>, analytics: EntryAnalytics): PushTaps =
        PushTaps(scope, lookup.orElse(null), analytics)
}
