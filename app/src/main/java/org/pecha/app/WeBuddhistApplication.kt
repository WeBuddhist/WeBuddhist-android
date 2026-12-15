package org.pecha.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import org.pecha.app.feature.auth.domain.AuthController

@HiltAndroidApp
class WeBuddhistApplication : Application() {
    @Inject lateinit var authController: AuthController

    override fun onCreate() {
        super.onCreate()
        // Once per process, before any screen: the restore moves the Flutter
        // session over on the first launch, then decides who is signed in.
        authController.start()
    }
}
