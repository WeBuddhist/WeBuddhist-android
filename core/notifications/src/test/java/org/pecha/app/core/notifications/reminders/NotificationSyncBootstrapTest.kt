package org.pecha.app.core.notifications.reminders

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.notifications.NotificationToggles

/** Flutter `notificationSyncBootstrapProvider`: act only once the session has settled, and on each change. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationSyncBootstrapTest {
    @Test fun `no sync until the session settles, then one per sign-in change`() = runTest {
        val session = MutableStateFlow<SessionState>(SessionState.Loading)
        val toggles = MutableStateFlow(NotificationToggles())
        val reads = mutableListOf<SessionState>()
        val engine = NotificationSyncEngine(
            session, toggles, FakeStatus(), RoutineReminderSource { reads += session.value; emptyList() }, FakeAlarms(),
            backgroundScope, io = StandardTestDispatcher(testScheduler),
        )
        val bootstrap = NotificationSyncBootstrap(engine, session, toggles, backgroundScope)
        bootstrap.start()
        runCurrent()
        assertEquals(emptyList<SessionState>(), reads)

        session.value = SessionState.SignedIn("u1")
        runCurrent()
        session.value = SessionState.SignedIn("u1") // same state: no new sync
        toggles.value = NotificationToggles(timer = false)
        runCurrent()
        assertEquals(2, reads.size)
    }

    @Test fun `the trigger names the toggle that changed`() {
        val on = NotificationToggles()
        assertEquals(SyncTrigger.MASTER_TOGGLE, NotificationSyncBootstrap.triggerFor(on, on.copy(master = false)))
        assertEquals(SyncTrigger.RECITATION_TOGGLE, NotificationSyncBootstrap.triggerFor(on, on.copy(recitation = false)))
        assertEquals(SyncTrigger.PRACTICE_TOGGLE, NotificationSyncBootstrap.triggerFor(on, on.copy(practice = false)))
        assertEquals(SyncTrigger.TIMER_TOGGLE, NotificationSyncBootstrap.triggerFor(on, on.copy(timer = false)))
        assertEquals(SyncTrigger.ROUTINE_TOGGLE, NotificationSyncBootstrap.triggerFor(on, on.copy(routine = false)))
        assertNull(NotificationSyncBootstrap.triggerFor(on, on))
        assertNull(NotificationSyncBootstrap.triggerFor(null, on))
    }
}
