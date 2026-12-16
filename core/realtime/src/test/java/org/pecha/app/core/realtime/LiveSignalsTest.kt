package org.pecha.app.core.realtime

import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `test/core/realtime/signal_listener_test.dart`. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveSignalsTest {
    private val t1 = Instant.parse("2026-01-01T00:00:00Z")
    private val t2 = Instant.parse("2026-01-02T00:00:00Z")
    private val t3 = Instant.parse("2026-01-03T00:00:00Z")

    private val signals = FakeRealtimeSignals()
    private val session = FakeRealtimeSession(signedIn = true)
    private val live = LiveSignals(signals, session)

    private fun TestScope.collect(
        fields: Set<String>,
        coalesceMillis: Long = 0,
        permissionRetries: Int = 0,
        onReady: ((SignalSnapshot) -> Unit)? = null,
        seen: MutableList<SignalChange> = mutableListOf(),
    ) = seen to backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
        live.changes("p", fields, permissionRetries, coalesceMillis, onReady).collect { seen += it }
    }

    @Test fun `does nothing until Firebase is signed in`() = runTest {
        session.flag.value = false
        collect(setOf("a"))
        assertEquals(0, signals.listeners("p"))

        session.flag.value = true
        runCurrent()
        assertEquals(1, signals.listeners("p"))
    }

    @Test fun `stops listening when Firebase signs out`() = runTest {
        collect(setOf("a"))
        assertEquals(1, signals.listeners("p"))
        session.flag.value = false
        runCurrent()
        assertEquals(0, signals.listeners("p"))
    }

    @Test fun `runs on each moved field`() = runTest {
        val (seen, _) = collect(setOf("a", "b"))
        signals.emit("p", mapOf("a" to t1, "b" to t1))
        signals.emit("p", mapOf("a" to t2, "b" to t1))
        signals.emit("p", mapOf("a" to t2, "b" to t2))
        runCurrent()
        assertEquals(listOf("a", "b"), seen.map { it.field })
    }

    @Test fun `the first snapshot goes to onReady, not as a change`() = runTest {
        val ready = mutableListOf<SignalSnapshot>()
        val (seen, _) = collect(setOf("a"), onReady = { ready += it })
        signals.emit("p", mapOf("a" to t1))
        runCurrent()
        assertEquals(1, ready.size)
        assertTrue(seen.isEmpty())
    }

    @Test fun `coalesces a burst into one change per field`() = runTest {
        val (seen, _) = collect(setOf("a"), coalesceMillis = 20)
        signals.emit("p", mapOf("a" to t1))
        signals.emit("p", mapOf("a" to t2))
        signals.emit("p", mapOf("a" to t3))
        runCurrent()
        assertTrue(seen.isEmpty())

        advanceTimeBy(40)
        assertEquals(t3, seen.single().current)
    }

    @Test fun `a change that lands while a flush is sending is still delivered`() = runTest {
        // More changes than the flows buffer (64 each) and a slow collector, so the flush is still
        // waiting in send() when the next change lands.
        val fields = (0 until 200).map { "f$it" }.toSet()
        val seen = mutableListOf<SignalChange>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            live.changes("p", fields, coalesceMillis = 20).collect {
                seen += it
                delay(100)
            }
        }
        signals.emit("p", fields.associateWith { t1 })
        signals.emit("p", fields.associateWith { t2 })
        advanceTimeBy(30) // the flush has taken all 200 and is sending
        signals.emit("p", fields.associateWith { if (it == "f0") t3 else t2 })
        advanceTimeBy(100_000)
        assertEquals(201, seen.size)
        assertEquals("f0" to t3, seen.last().let { it.field to it.current })
    }

    @Test fun `a refusal with no retries is silent and stops`() = runTest {
        signals.permissionDeniedUntil("p", 1)
        val (seen, job) = collect(setOf("a"))
        runCurrent()
        assertEquals(0, signals.listeners("p"))
        assertTrue(seen.isEmpty())
        assertTrue(job.isActive) // still following the session; nothing thrown
    }

    @Test fun `a refusal is retried when asked`() = runTest {
        signals.permissionDeniedUntil("p", 2)
        collect(setOf("a"), permissionRetries = 5)
        advanceTimeBy(5_000)
        assertEquals(1, signals.listeners("p"))
    }

    @Test fun `the listener stops with its collector`() = runTest {
        val (_, job) = collect(setOf("a"))
        assertEquals(1, signals.listeners("p"))
        job.cancel()
        runCurrent()
        assertEquals(0, signals.listeners("p"))
    }

    @Test fun `no Firebase means no signals`() = runTest {
        val seen = mutableListOf<SignalChange>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            LiveSignals(null, session).changes("p", setOf("a")).collect { seen += it }
        }
        assertEquals(0, signals.listeners("p"))
    }

    // SignalSet

    @Test fun `SignalSet follows the set of paths and drops refused ones`() = runTest {
        signals.permissionDeniedUntil("c", 1)
        val seen = mutableListOf<String>()
        val set = SignalSet(signals, setOf("a"), unconfined()) { seen += it.path }
        set.sync(listOf("x", "y", "c"))
        runCurrent()
        assertEquals(1, signals.listeners("x"))
        assertEquals(1, signals.listeners("y"))
        assertEquals(0, signals.listeners("c"))
        assertEquals(2, set.size)

        set.sync(listOf("y", "z"))
        runCurrent()
        assertEquals(0, signals.listeners("x"))
        assertEquals(1, signals.listeners("z"))

        signals.emit("z", mapOf("a" to t1))
        signals.emit("z", mapOf("a" to t2))
        runCurrent()
        assertEquals(listOf("z"), seen)

        set.dispose()
        runCurrent()
        assertEquals(0, signals.totalListeners)
    }

    @Test fun `SignalSet caps the number of documents`() = runTest {
        val set = SignalSet(signals, setOf("a"), unconfined(), maxDocuments = 2) {}
        set.sync(listOf("a", "b", "c"))
        assertEquals(2, set.size)
        set.dispose()
    }

    private fun TestScope.unconfined() = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
}
