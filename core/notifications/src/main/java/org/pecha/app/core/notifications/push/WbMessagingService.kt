package org.pecha.app.core.notifications.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * FCM's entry point. A notification push that comes while the app is in
 * the background is shown by the OS on `push_default_v2` (the manifest's
 * default channel) and never reaches here. This sees token rotations, and
 * pushes FCM judged to arrive in the foreground, which [PushRegistration]
 * shows itself. A data-only push has nothing to show and is skipped there,
 * as Flutter's background handler only logs it.
 */
@AndroidEntryPoint
class WbMessagingService : FirebaseMessagingService() {
    @Inject lateinit var registration: PushRegistration

    override fun onNewToken(token: String) {
        registration.onToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // No foreground check of our own: FCM has already decided not to post it,
        // so a second opinion (an activity not started yet) would drop it.
        registration.onForegroundMessage(
            PushMessage(title = message.notification?.title, body = message.notification?.body, data = message.data),
        )
    }
}
