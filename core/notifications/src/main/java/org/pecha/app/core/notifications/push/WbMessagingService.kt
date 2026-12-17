package org.pecha.app.core.notifications.push

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * FCM's entry point. A notification push that comes while the app is in
 * the background is shown by the OS on `push_default_v2` (the manifest's
 * default channel) and never reaches here. This sees token rotations, and
 * pushes while the app is open, which [PushRegistration] shows itself.
 */
@AndroidEntryPoint
class WbMessagingService : FirebaseMessagingService() {
    @Inject lateinit var registration: PushRegistration

    override fun onNewToken(token: String) {
        registration.onToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // A data-only push in the background: Flutter's background handler only logs it.
        if (!ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        registration.onForegroundMessage(
            PushMessage(title = message.notification?.title, body = message.notification?.body, data = message.data),
        )
    }
}
