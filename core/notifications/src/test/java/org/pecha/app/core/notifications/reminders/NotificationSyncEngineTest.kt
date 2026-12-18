package org.pecha.app.core.notifications.reminders

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.notifications.NotificationIdScheme
import org.pecha.app.core.notifications.NotificationToggles

/**
 * The reconcile of Flutter `NotificationSyncEngine._runSync` and the gates
 * its README asks to test: auth-gated, toggle off cancels, idempotent. The
 * per-kind rules (`computeFor*Block`) come with the Practice port.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationSyncEngineTest {
    private val session = MutableStateFlow<SessionState>(SessionState.SignedIn("u1"))
    private val toggles = MutableStateFlow(NotificationToggles())
    private val status = FakeStatus()
    private val alarms = FakeAlarms()
    private var routine: List<Reminder>? = listOf(reminder(5555), reminder(NotificationIdScheme.accumulatorBlockId(5555), 8))
    private val asked = mutableListOf<NotificationToggles>()
    private var gate: CompletableDeferred<Unit>? = null
    private val reported = mutableListOf<String>()

    private fun TestScope.engine() = NotificationSyncEngine(
        session, toggles, status,
        RoutineReminderSource { asked += it; gate?.await(); routine },
        alarms, backgroundScope, { _, where -> reported += where }, StandardTestDispatcher(testScheduler),
    )

    @Test fun `signed in with everything on, every reminder is set`() = runTest {
        val report = engine().sync(SyncTrigger.LOGGED_IN)
        assertEquals(setOf(5555, 20_004_555), alarms.set.keys)
        assertEquals(SyncReport(scheduled = 2, cancelled = 0, skipped = 0, ranFully = true), report)
    }

    @Test fun `while the session loads nothing is touched`() = runTest {
        alarms.set[5555] = reminder(5555)
        session.value = SessionState.Loading
        assertEquals(SyncReport.NotRun, engine().sync(SyncTrigger.COLD_START))
        assertEquals(setOf(5555), alarms.set.keys)
        assertTrue(asked.isEmpty())
    }

    @Test fun `signed out, a guest, master off or no permission cancels everything ours`() = runTest {
        val cases = listOf<() -> Unit>(
            { session.value = SessionState.SignedOut },
            { session.value = SessionState.GuestAccount("g") },
            { session.value = SessionState.LocalGuest },
            { toggles.value = NotificationToggles(master = false) },
            { status.enabled = false },
        )
        for (case in cases) {
            session.value = SessionState.SignedIn("u1"); toggles.value = NotificationToggles(); status.enabled = true
            alarms.set.clear(); alarms.set[5555] = reminder(5555)
            case()
            engine().sync(SyncTrigger.LOGGED_OUT)
            assertTrue(alarms.set.isEmpty())
        }
        assertTrue("the routine is not read when nothing can be wanted", asked.isEmpty())
    }

    @Test fun `an unreadable routine leaves the schedule alone`() = runTest {
        alarms.set[5555] = reminder(5555)
        routine = null
        assertEquals(SyncReport.NotRun, engine().sync(SyncTrigger.APP_RESUME))
        assertEquals(setOf(5555), alarms.set.keys)
    }

    @Test fun `a reminder no longer wanted is cancelled, legacy plan ids included`() = runTest {
        alarms.set[7777] = reminder(7777)
        alarms.set[NotificationIdScheme.PLAN_SERIES_BASE] = reminder(NotificationIdScheme.PLAN_SERIES_BASE)
        routine = listOf(reminder(5555))
        val report = engine().sync(SyncTrigger.ROUTINE_SAVED)
        assertEquals(setOf(5555), alarms.set.keys)
        assertEquals(2, report.cancelled)
    }

    @Test fun `the diagnostic test reminder and ids not ours are never cancelled`() = runTest {
        alarms.set[NotificationIdScheme.DIAGNOSTIC_TEST_ID] = reminder(NotificationIdScheme.DIAGNOSTIC_TEST_ID)
        alarms.set[NotificationIdScheme.TIMER_SESSION_ONGOING_ID] = reminder(NotificationIdScheme.TIMER_SESSION_ONGOING_ID)
        session.value = SessionState.SignedOut
        engine().sync(SyncTrigger.LOGGED_OUT)
        assertEquals(setOf(NotificationIdScheme.DIAGNOSTIC_TEST_ID, NotificationIdScheme.TIMER_SESSION_ONGOING_ID), alarms.set.keys)
    }

    @Test fun `every wanted reminder is set again, so a changed time is picked up`() = runTest {
        alarms.set[5555] = reminder(5555, hour = 6)
        routine = listOf(reminder(5555, hour = 9))
        engine().sync(SyncTrigger.ROUTINE_SAVED)
        assertEquals(9, alarms.set.getValue(5555).hour)
    }

    @Test fun `syncing twice changes nothing more`() = runTest {
        val engine = engine()
        engine.sync(SyncTrigger.COLD_START)
        val first = alarms.set.toMap()
        val again = engine.sync(SyncTrigger.APP_RESUME)
        assertEquals(first, alarms.set)
        assertEquals(0, again.cancelled)
    }

    @Test fun `the toggles reach the routine source`() = runTest {
        toggles.value = NotificationToggles(recitation = false)
        engine().sync(SyncTrigger.RECITATION_TOGGLE)
        assertEquals(listOf(NotificationToggles(recitation = false)), asked)
    }

    @Test fun `an id outside the daily-repeat ranges is skipped, and one failure does not stop the rest`() = runTest {
        routine = listOf(reminder(50), reminder(5555), reminder(6666))
        alarms.failSchedule = 5555
        val report = engine().sync(SyncTrigger.ROUTINE_SAVED)
        assertEquals(setOf(6666), alarms.set.keys)
        assertEquals(2, report.skipped)
        assertTrue(reported.isEmpty())
    }

    @Test fun `triggers while one waits to start share it, and one more pass follows a running sync`() = runTest {
        val engine = engine()
        gate = CompletableDeferred()
        val running = engine.request(SyncTrigger.COLD_START)
        runCurrent() // started, now waiting on the routine
        val a = engine.request(SyncTrigger.MASTER_TOGGLE)
        val b = engine.request(SyncTrigger.TIMER_TOGGLE)
        assertSame(a, b)
        assertFalse(a === running)
        gate!!.complete(Unit)
        runCurrent()
        assertTrue(running.isCompleted && a.isCompleted)
        assertEquals("one running pass plus one trailing pass", 2, asked.size)
    }

    @Test fun `a sync that throws is reported and the next one still runs`() = runTest {
        val engine = NotificationSyncEngine(
            session, toggles, status, RoutineReminderSource { error("db closed") }, alarms,
            backgroundScope, { _, where -> reported += where }, StandardTestDispatcher(testScheduler),
        )
        assertEquals(SyncReport.NotRun, engine.sync(SyncTrigger.COLD_START))
        assertEquals(listOf("notifications: sync COLD_START"), reported)
        session.value = SessionState.SignedOut
        assertTrue(engine.sync(SyncTrigger.LOGGED_OUT).ranFully)
    }
}
