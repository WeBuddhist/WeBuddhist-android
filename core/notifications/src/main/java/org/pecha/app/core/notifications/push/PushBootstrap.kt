package org.pecha.app.core.notifications.push

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.notifications.NotificationToggles

/**
 * Starts push and feeds it the session and the toggles. Flutter
 * `pushNotificationBootstrapProvider`.
 *
 * - Every settled session goes in; a full account counts as signed in,
 *   guests as signed out.
 * - Master is the kill switch: its value goes in from the first read. The
 *   routine toggle only sends the registration again, with the new plan and
 *   series gate. The other toggles are local only.
 */
class PushBootstrap(
    private val registration: PushRegistration,
    private val session: StateFlow<SessionState>,
    private val toggles: Flow<NotificationToggles>,
    private val scope: CoroutineScope,
) {
    private var started = false

    fun start() {
        if (started) return
        started = true
        registration.initialize()
        scope.launch {
            session.filter { it != SessionState.Loading }
                .collect { registration.onAuthChanged(loggedIn = it is SessionState.SignedIn) }
        }
        scope.launch {
            var last: NotificationToggles? = null
            toggles.collect { next ->
                val before = last
                last = next
                when {
                    before == null || before.master != next.master -> registration.setMasterEnabled(next.master)
                    before.routine != next.routine -> registration.refreshRegistration()
                }
            }
        }
    }
}
