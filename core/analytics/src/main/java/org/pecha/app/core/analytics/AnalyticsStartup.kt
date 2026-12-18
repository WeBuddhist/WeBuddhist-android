package org.pecha.app.core.analytics

import android.content.Context
import android.util.Log
import androidx.lifecycle.Lifecycle
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.pecha.app.core.analytics.appopen.AppBuildInfo
import org.pecha.app.core.analytics.appopen.AppOpenAnalytics
import org.pecha.app.core.analytics.appopen.DataStoreAppOpenStore
import org.pecha.app.core.analytics.appopen.flutterSharedPreferencesDataStore
import org.pecha.app.core.analytics.appopen.readLegacyInstall
import org.pecha.app.core.di.AppConfig
import org.pecha.app.core.di.AppScope

/**
 * Sets analytics up once per process, in Flutter `main()`'s order: the
 * install migration, then the backends, then the open tracking. Flutter
 * awaited this before showing anything; here calls made meanwhile wait for
 * [awaitReady] (see [ReadyAnalyticsService]), so none is dropped.
 */
@Singleton
class AnalyticsStartup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val config: AppConfig,
    private val backends: AnalyticsBackends,
    @AppScope private val scope: CoroutineScope,
) {
    private val ready = CompletableDeferred<Unit>()

    /** Returns once [start] has finished, whether or not the backends came up. */
    suspend fun awaitReady() = ready.await()

    /** Call once, from `Application.onCreate`. [processLifecycle] is `ProcessLifecycleOwner`'s, for the open tracking. */
    fun start(processLifecycle: Lifecycle) {
        // Clarity has nothing to wait for, and must be running before the first
        // activity resumes; PostHog waits for the migration below.
        try {
            backends.clarity?.start()
        } catch (e: Exception) {
            Log.w("AnalyticsStartup", "Clarity setup failed: ${e.javaClass.name}")
        }
        scope.launch {
            try {
                val posthog = backends.posthog
                val store = DataStoreAppOpenStore(context.flutterSharedPreferencesDataStore)
                if (posthog != null && config.posthogApiKey.isNotBlank()) {
                    // Before PostHog setup, which rewrites the version it stored.
                    AppOpenAnalytics.migrate(store) {
                        withContext(Dispatchers.IO) { readLegacyInstall(context, config.posthogApiKey) }
                    }
                }
                backends.service.initialize()
                if (posthog != null && posthog.acceptsPersonProperties) {
                    AppOpenAnalytics(
                        store = store,
                        current = AppBuildInfo(config.versionName, config.versionCode.toString()),
                        capture = posthog::captureLifecycleEvent,
                        onFirstOpen = posthog.gate::open,
                    ).attach(processLifecycle, scope)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AnalyticsStartup", "Analytics setup failed: ${e.javaClass.name}")
            } finally {
                ready.complete(Unit)
            }
        }
    }
}

/** The [AnalyticsService] features get: each call waits until [AnalyticsStartup] has run ([awaitReady]), then goes to [delegate]. */
class ReadyAnalyticsService(private val delegate: AnalyticsService, private val awaitReady: suspend () -> Unit) :
    AnalyticsService,
    PersonProfileAnalytics {
    override val acceptsPersonProperties: Boolean get() = delegate.canStorePersonProperties

    /** [AnalyticsStartup] initializes the backends; a feature never needs to. */
    override suspend fun initialize() = awaitReady()

    override suspend fun identify(userId: String, properties: Map<String, Any?>?) {
        awaitReady()
        delegate.identify(userId, properties)
    }

    override suspend fun reset() {
        awaitReady()
        delegate.reset()
    }

    override suspend fun track(event: String, properties: Map<String, Any?>?) {
        awaitReady()
        delegate.track(event, properties)
    }

    override suspend fun setSuperProperties(properties: Map<String, Any?>) {
        awaitReady()
        delegate.setSuperProperties(properties)
    }
}
