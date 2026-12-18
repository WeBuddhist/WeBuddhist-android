package org.pecha.app.core.notifications.reminders

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.launch
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.notifications.NotificationToggles

/**
 * Starts syncs on the events that change the wanted reminders (Flutter
 * `notificationSyncBootstrapProvider` and the toggle notifier): signing in or
 * out once the session has settled, a toggle change, and the app coming back
 * to the front, where the OS permission or the clock may have changed.
 */
class NotificationSyncBootstrap(
    private val engine: NotificationSyncEngine,
    private val session: StateFlow<SessionState>,
    private val toggles: Flow<NotificationToggles>,
    private val scope: CoroutineScope,
) {
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            session.filter { it != SessionState.Loading }
                .map { it is SessionState.SignedIn }
                .distinctUntilChanged()
                .collect { signedIn -> engine.request(if (signedIn) SyncTrigger.LOGGED_IN else SyncTrigger.LOGGED_OUT) }
        }
        scope.launch {
            toggles.runningFold(null as NotificationToggles? to null as NotificationToggles?) { (_, last), next -> last to next }
                .drop(2) // the empty seed, then the first read: no change yet
                .collect { (before, after) -> triggerFor(before, after)?.let(engine::request) }
        }
    }

    fun onAppResumed() {
        if (started) engine.request(SyncTrigger.APP_RESUME)
    }

    internal companion object {
        fun triggerFor(before: NotificationToggles?, after: NotificationToggles?): SyncTrigger? = when {
            before == null || after == null || before == after -> null
            before.master != after.master -> SyncTrigger.MASTER_TOGGLE
            before.recitation != after.recitation -> SyncTrigger.RECITATION_TOGGLE
            before.practice != after.practice -> SyncTrigger.PRACTICE_TOGGLE
            before.timer != after.timer -> SyncTrigger.TIMER_TOGGLE
            else -> SyncTrigger.ROUTINE_TOGGLE
        }
    }
}
