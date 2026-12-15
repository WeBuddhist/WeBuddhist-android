package org.pecha.app.feature.onboarding.domain

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.pecha.app.core.auth.SessionState

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingStatusTest {
    private val session = MutableStateFlow<SessionState>(SessionState.Loading)
    private val answers = ArrayDeque<suspend () -> Boolean>()
    private var calls = 0
    private var now = 0L

    private fun TestScope.status() = OnboardingStatus(
        fetch = { calls++; (answers.removeFirstOrNull() ?: { true })() },
        session = session,
        scope = backgroundScope,
        clock = { now },
    ).also { it.start() }

    @Test
    fun `an account signing in is asked, a guest account is not`() = runTest(UnconfinedTestDispatcher()) {
        val s = status()
        session.value = SessionState.GuestAccount("g")
        assertEquals(0, calls)
        answers += { false }
        session.value = SessionState.SignedIn("u")
        assertEquals(Onboarding(done = false, checking = false), s.state.value)
        s.markCompleted()
        assertEquals(true, s.state.value.done)
    }

    @Test
    fun `signing out forgets it, and the next account is asked again`() = runTest(UnconfinedTestDispatcher()) {
        val s = status()
        session.value = SessionState.SignedIn("u")
        assertEquals(true, s.state.value.done)
        session.value = SessionState.SignedOut
        assertEquals(Onboarding(null, false), s.state.value)
        answers += { false }
        session.value = SessionState.SignedIn("v")
        assertEquals(false, s.state.value.done)
        assertEquals(2, calls)
    }

    @Test
    fun `a failure stays unknown and is retried on navigation, not more than every 5 s`() = runTest(UnconfinedTestDispatcher()) {
        val s = status()
        answers += { error("offline") }
        session.value = SessionState.SignedIn("u")
        assertEquals(Onboarding(null, false), s.state.value)
        now += 1_000
        s.refreshIfNeeded()
        assertEquals(1, calls)
        now += 5_000
        answers += { false }
        s.refreshIfNeeded()
        assertEquals(false, s.state.value.done)
        s.refreshIfNeeded()
        assertEquals(2, calls)
    }

    @Test
    fun `a slow fetch gives up after the budget`() = runTest(UnconfinedTestDispatcher()) {
        val s = status()
        answers += { CompletableDeferred<Boolean>().await() }
        session.value = SessionState.SignedIn("u")
        assertEquals(true, s.state.value.checking)
        advanceTimeBy(10_001)
        assertEquals(Onboarding(null, false), s.state.value)
    }

    @Test
    fun `an answer for a session that ended is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val s = status()
        val slow = CompletableDeferred<Boolean>()
        answers += { slow.await() }
        session.value = SessionState.SignedIn("u")
        session.value = SessionState.SignedOut
        slow.complete(false)
        assertEquals(Onboarding(null, false), s.state.value)
    }
}
