package org.pecha.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import org.pecha.app.core.deeplink.AirbridgeLinks
import org.pecha.app.core.deeplink.DeepLinks
import org.pecha.app.core.ui.WbImageLoader
import org.pecha.app.feature.auth.domain.AuthController
import org.pecha.app.sync.PracticeSync
import org.pecha.app.sync.ReaderSync

@HiltAndroidApp
class WeBuddhistApplication : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var authController: AuthController

    @Inject lateinit var deepLinks: DeepLinks

    @Inject lateinit var practiceSync: PracticeSync

    @Inject lateinit var readerSync: ReaderSync

    override fun onCreate() {
        super.onCreate()
        // Once per process, before any screen: the restore moves the Flutter
        // session over on the first launch, then decides who is signed in.
        authController.start()
        // Mala counts, plan actions, series enrolments and timer stops kept
        // offline go out from anywhere in the app, not only their screens.
        practiceSync.start()
        // The reader settings follow the account and the content language.
        readerSync.start()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                // The whole app left the screen (not a rotation): send counts while the process runs.
                override fun onStop(owner: LifecycleOwner) = practiceSync.onAppBackground()
            },
        )
        // Install attribution and Airbridge links, deferred ones included.
        AirbridgeLinks.initialize(this, BuildConfig.AIRBRIDGE_APP_NAME, BuildConfig.AIRBRIDGE_SDK_TOKEN, deepLinks)
    }

    /** Every image in the app goes through one loader and one disk cache. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = WbImageLoader.create(context)
}
