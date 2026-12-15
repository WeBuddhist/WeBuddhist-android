package org.pecha.app.feature.auth.domain

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter test/features/auth/presentation/providers/firebase_session_providers_test.dart. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveUpdatesSessionTest {
    private class FakeGateway : FirebaseAuthGateway {
        override var currentUid: String? = null
        override val uidChanges = MutableSharedFlow<String?>()
        var signIns = 0
        var signOuts = 0
        var signInError: Exception? = null
        var held: CompletableDeferred<Unit>? = null

        override suspend fun signInWithCustomToken(token: String): String {
            signIns++
            held?.await()
            signInError?.let { throw it }
            currentUid = token.removePrefix("token-")
            return currentUid!!
        }

        override suspend fun signOut() {
            signOuts++
            currentUid = null
        }
    }

    private val gateway = FakeGateway()
    private var fetches = 0
    private val tokenResults = ArrayDeque<Any>()

    private fun TestScope.session() = LiveUpdatesSession(
        tokens = {
            fetches++
            when (val r = tokenResults.removeFirstOrNull() ?: CustomToken("token-u1", "u1")) {
                is CustomToken -> r
                else -> throw r as Exception
            }
        },
        gateway = gateway,
        scope = backgroundScope,
    )

    private fun test(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher()) { block() }

    @Test
    fun `signing in fetches a custom token and signs Firebase in`() = test {
        val s = session()
        s.onAuthChanged(true)
        advanceUntilIdle()
        assertEquals(1, fetches)
        assertEquals(LiveUpdatesState(signedIn = true, uid = "u1"), s.state.value)
    }

    @Test
    fun `a user kept from the last launch is trusted without a fetch`() = test {
        gateway.currentUid = "u1"
        val s = session()
        s.onAuthChanged(true)
        advanceUntilIdle()
        assertEquals(0, fetches)
        assertTrue(s.state.value.signedIn)
    }

    @Test
    fun `opening signed out signs out a leftover user`() = test {
        gateway.currentUid = "someone"
        val s = session()
        s.onAuthChanged(false)
        advanceUntilIdle()
        assertEquals(1, gateway.signOuts)
        assertFalse(s.state.value.signedIn)
    }

    @Test
    fun `a 503 disables live updates until the next sign-in`() = test {
        tokenResults += LiveUpdatesDisabled()
        val s = session()
        s.onAuthChanged(true)
        advanceUntilIdle()
        assertTrue(s.state.value.disabled)
        s.resume()
        advanceUntilIdle()
        assertEquals(1, fetches)
        s.onAuthChanged(false)
        s.onAuthChanged(true)
        advanceUntilIdle()
        assertFalse(s.state.value.disabled)
        assertTrue(s.state.value.signedIn)
    }

    @Test
    fun `failures retry with backoff, then give up until resume`() = test {
        repeat(7) { tokenResults += IllegalStateException("unwell") }
        val s = session()
        s.onAuthChanged(true)
        advanceTimeBy(1_000)
        assertEquals(1, fetches)
        advanceTimeBy(1_500) // 2 s
        assertEquals(2, fetches)
        // Background work: advanceUntilIdle leaves it, so move the clock.
        advanceTimeBy(600_000)
        assertEquals(7, fetches) // the first and six retries
        assertFalse(s.state.value.signedIn)
        s.resume()
        advanceTimeBy(1_000)
        assertEquals(8, fetches)
        assertTrue(s.state.value.signedIn)
    }

    @Test
    fun `a sign-in that lands after sign-out is dropped`() = test {
        gateway.held = CompletableDeferred()
        val s = session()
        s.onAuthChanged(true)
        s.onAuthChanged(false)
        gateway.held!!.complete(Unit)
        advanceUntilIdle()
        assertFalse(s.state.value.signedIn)
        assertNull(gateway.currentUid)
    }

    @Test
    fun `signing out after signing in here does not trust the user left over`() = test {
        val s = session()
        s.onAuthChanged(true)
        advanceUntilIdle()
        s.onAuthChanged(false)
        advanceUntilIdle()
        gateway.currentUid = "u1" // a stale user still there
        tokenResults += CustomToken("token-u2", "u2")
        s.onAuthChanged(true)
        advanceUntilIdle()
        assertEquals("u2", s.state.value.uid)
    }

    @Test
    fun `backoff doubles from 2 s, capped at 60 s`() {
        assertEquals(listOf(2, 4, 8, 16, 32, 60, 60), (1..7).map { (liveUpdatesRetryDelayMillis(it) / 1000).toInt() })
    }
}
