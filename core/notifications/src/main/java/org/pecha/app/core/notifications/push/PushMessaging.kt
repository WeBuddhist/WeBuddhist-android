package org.pecha.app.core.notifications.push

import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await

/** This install's FCM token. Fakes implement it in tests. */
interface PushMessaging {
    /** The current token, or null when FCM has none yet. */
    suspend fun token(): String?

    /**
     * Invalidates the token on Firebase's side, so a backend record still
     * holding it can no longer reach the device. The next [token] is new.
     * Needs no session.
     */
    suspend fun deleteToken()
}

class FirebasePushMessaging : PushMessaging {
    override suspend fun token(): String? = FirebaseMessaging.getInstance().token.await()?.ifEmpty { null }

    override suspend fun deleteToken() {
        FirebaseMessaging.getInstance().deleteToken().await()
    }
}
