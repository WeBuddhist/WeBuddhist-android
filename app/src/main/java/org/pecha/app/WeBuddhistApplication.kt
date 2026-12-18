package org.pecha.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.google.firebase.crashlytics.FirebaseCrashlytics
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.pecha.app.analytics.AnalyticsSession
import org.pecha.app.core.analytics.AnalyticsStartup
import org.pecha.app.core.analytics.EntryAnalytics
import org.pecha.app.core.analytics.InstallAttributionAnalytics
import org.pecha.app.core.deeplink.AirbridgeLinks
import org.pecha.app.core.deeplink.DeepLinkAnalytics
import org.pecha.app.core.deeplink.DeepLinks
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.notifications.NotificationChannelsInstaller
import org.pecha.app.core.notifications.push.PushBootstrap
import org.pecha.app.core.notifications.reminders.NotificationSyncBootstrap
import org.pecha.app.core.ui.WbImageLoader
import org.pecha.app.feature.auth.domain.AuthController
import org.pecha.app.sync.PracticeSync
import org.pecha.app.sync.ReaderSync

@HiltAndroidApp
class WeBuddhistApplication : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var analytics: AnalyticsStartup

    @Inject lateinit var analyticsSession: AnalyticsSession

    @Inject lateinit var entryAnalytics: EntryAnalytics

    @Inject lateinit var installAttribution: InstallAttributionAnalytics

    @Inject
    @AppScope
    lateinit var appScope: CoroutineScope

    @Inject lateinit var authController: AuthController

    @Inject lateinit var deepLinks: DeepLinks

    @Inject lateinit var practiceSync: PracticeSync

    @Inject lateinit var readerSync: ReaderSync

    @Inject lateinit var notificationChannels: NotificationChannelsInstaller

    @Inject lateinit var pushBootstrap: PushBootstrap

    @Inject lateinit var reminders: NotificationSyncBootstrap

    override fun onCreate() {
        super.onCreate()
        // Crash reports say which backend the build talks to.
        runCatching { FirebaseCrashlytics.getInstance().setCustomKey("environment", BuildConfig.ENVIRONMENT) }
        // First: anything tracked from here on waits for it (Flutter main()
        // set analytics up before anything else). Opens are counted only once
        // a screen shows, so a start for a push or an alarm sends nothing.
        analytics.start(ProcessLifecycleOwner.get().lifecycle)
        // Identify, reset and the language on every event follow the session and the app language.
        analyticsSession.start()
        // deep_link_opened, once a link was routed.
        deepLinks.analytics = DeepLinkAnalytics {
            entryAnalytics.deepLinkOpened(it.source, it.routeKind, it.targetId, it.utmSource, it.utmMedium, it.utmCampaign)
        }
        // Once per process, before any screen: the restore moves the Flutter
        // session over on the first launch, then decides who is signed in.
        authController.start()
        // Mala counts, plan actions, series enrolments and timer stops kept
        // offline go out from anywhere in the app, not only their screens.
        practiceSync.start()
        // The reader settings follow the account and the content language.
        readerSync.start()
        // Channels before anything posts; then push registration and the
        // reminder sync follow the session and the toggles (Flutter's
        // notification bootstraps).
        notificationChannels.install()
        pushBootstrap.start()
        reminders.start()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                // Back in front: the permission or the clock may have changed. onResume, not
                // onStart: closing the permission dialog only resumes the activity (Flutter `resumed`).
                override fun onResume(owner: LifecycleOwner) = reminders.onAppResumed()

                // The whole app left the screen (not a rotation): send counts while the process runs.
                override fun onStop(owner: LifecycleOwner) = practiceSync.onAppBackground()
            },
        )
        // Install attribution and Airbridge links, deferred ones included.
        AirbridgeLinks.initialize(this, BuildConfig.AIRBRIDGE_APP_NAME, BuildConfig.AIRBRIDGE_SDK_TOKEN, deepLinks) { attribution ->
            // Which campaign or link brought this install; sent to PostHog once.
            appScope.launch { installAttribution.attributionReceived(attribution) }
        }
    }

    /** Every image in the app goes through one loader and one disk cache. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = WbImageLoader.create(context)
}
