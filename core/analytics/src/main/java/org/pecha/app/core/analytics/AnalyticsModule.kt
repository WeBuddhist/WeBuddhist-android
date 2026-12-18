package org.pecha.app.core.analytics

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.pecha.app.core.analytics.appopen.DataStoreAppOpenStore
import org.pecha.app.core.analytics.appopen.flutterSharedPreferencesDataStore
import org.pecha.app.core.analytics.clarity.ClarityAnalyticsService
import org.pecha.app.core.analytics.clarity.ClaritySdkClient
import org.pecha.app.core.analytics.posthog.PostHogAnalyticsService
import org.pecha.app.core.analytics.posthog.PostHogSdkClient
import org.pecha.app.core.analytics.screens.ScreenListener
import org.pecha.app.core.di.AppConfig
import org.pecha.app.core.di.AppScope

@Module
@InstallIn(SingletonComponent::class)
object AnalyticsModule {
    @Provides
    @Singleton
    fun backends(@ApplicationContext context: Context, config: AppConfig): AnalyticsBackends = AnalyticsBackends(
        posthog = if (!config.posthogEnabled) {
            null
        } else {
            PostHogAnalyticsService(
                client = PostHogSdkClient(context, config.posthogApiKey, config.posthogHost, config.debug),
                apiKey = config.posthogApiKey,
                environment = config.environment,
                debug = config.debug,
                appVersion = config.versionName,
                buildNumber = config.versionCode.toString(),
            )
        },
        clarity = if (!config.clarityEnabled || config.clarityProjectId.isBlank()) {
            null
        } else {
            ClarityAnalyticsService(ClaritySdkClient(context, config.clarityProjectId, config.debug), config.environment)
        },
    )

    /** What features inject. */
    @Provides
    @Singleton
    fun analytics(backends: AnalyticsBackends, startup: AnalyticsStartup): AnalyticsService = ReadyAnalyticsService(backends.service, startup::awaitReady)

    @Provides
    @Singleton
    fun installAttribution(
        analytics: AnalyticsService,
        startup: AnalyticsStartup,
        @ApplicationContext context: Context,
    ): InstallAttributionAnalytics =
        InstallAttributionAnalytics(analytics, DataStoreAppOpenStore(context.flutterSharedPreferencesDataStore), startup::awaitReady)

    /** Screens wait for the setup too, so the first screen (the splash) is not lost. */
    @Provides
    @IntoSet
    fun screens(backends: AnalyticsBackends, startup: AnalyticsStartup, @AppScope scope: CoroutineScope): ScreenListener = ScreenListener { name ->
        scope.launch {
            startup.awaitReady()
            backends.posthog?.captureScreen(name)
            backends.clarity?.setScreen(name)
        }
    }
}
