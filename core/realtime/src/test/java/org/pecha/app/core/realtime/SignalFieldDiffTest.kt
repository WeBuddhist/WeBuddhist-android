package org.pecha.app.core.realtime

import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `test/core/realtime/signal_field_diff_test.dart` and `retry_permission_denied_test.dart`. */
@OptIn(ExperimentalCoroutinesApi::class)
class SignalFieldDiffTest {
    private val t1 = Instant.parse("2026-01-01T00:00:00Z")
    private val t2 = Instant.parse("2026-01-02T00:00:00Z")

    private fun snap(vararg fields: Pair<String, Any?>) = SignalSnapshot(true, fields.toMap())

    @Test fun `the first snapshot only sets the baseline`() {
        val diff = SignalFieldDiff(setOf("a"))
        assertFalse(diff.hasBaseline)
        assertTrue(diff.update("p", snap("a" to t1)).isEmpty())
        assertTrue(diff.hasBaseline)
    }

    @Test fun `a moved field is reported with both values`() {
        val diff = SignalFieldDiff(setOf("a", "b"))
        diff.update("p", snap("a" to t1, "b" to t1))
        val changes = diff.update("p", snap("a" to t2, "b" to t1))
        assertEquals(listOf(SignalChange("p", "a", t1, t2)), changes)
    }

    @Test fun `an unchanged snapshot reports nothing`() {
        val diff = SignalFieldDiff(setOf("a"))
        diff.update("p", snap("a" to t1))
        assertTrue(diff.update("p", snap("a" to t1)).isEmpty())
    }

    @Test fun `a field appearing on a document that did not exist counts`() {
        val diff = SignalFieldDiff(setOf("a"))
        diff.update("p", SignalSnapshot(exists = false))
        val change = diff.update("p", snap("a" to t1)).single()
        assertNull(change.previous)
        assertEquals(t1, change.current)
    }

    @Test fun `unwatched fields are ignored`() {
        val diff = SignalFieldDiff(setOf("a"))
        diff.update("p", snap("a" to t1, "z" to t1))
        assertTrue(diff.update("p", snap("a" to t1, "z" to t2)).isEmpty())
    }

    @Test fun `watchFieldChanges emits one change per moved field and passes errors through`() = runTest {
        val signals = FakeRealtimeSignals()
        val seen = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            signals.watchFieldChanges("p", setOf("a", "b")).catch { errors += it }.collect { seen += it.field }
        }
        signals.emit("p", mapOf("a" to t1, "b" to t1))
        signals.emit("p", mapOf("a" to t2, "b" to t2))
        signals.fail("p", SignalFailure("p", "unavailable"))
        runCurrent()
        assertEquals(listOf("a", "b"), seen)
        assertEquals(1, errors.size)
    }

    // retryPermissionDenied

    private fun refusingThen(refusals: Int, opens: IntArray, then: Flow<Int> = flow { emit(42) }): () -> Flow<Int> = {
        flow {
            opens[0]++
            if (opens[0] <= refusals) throw SignalPermissionDenied("p")
            emit(then.first())
        }
    }

    @Test fun `reopens after a refusal and delivers once allowed`() = runTest {
        val opens = IntArray(1)
        assertEquals(42, retryPermissionDenied(attempts = 5, delayMillis = 10, open = refusingThen(2, opens)).first())
        assertEquals(3, opens[0])
    }

    @Test fun `gives up after the allowed attempts`() = runTest {
        val opens = IntArray(1)
        val error = runCatching { retryPermissionDenied(attempts = 2, delayMillis = 10, open = refusingThen(99, opens)).toList() }.exceptionOrNull()
        assertTrue(error is SignalPermissionDenied)
        assertEquals(3, opens[0])
    }

    @Test fun `other errors are not retried`() = runTest {
        var opens = 0
        val error = runCatching {
            retryPermissionDenied<Int>(attempts = 5, delayMillis = 10) {
                flow { opens++; throw SignalFailure("p", "unavailable") }
            }.toList()
        }.exceptionOrNull()
        assertTrue(error is SignalFailure)
        assertEquals(1, opens)
    }

    @Test fun `cancelling stops a pending retry`() = runTest {
        val opens = IntArray(1)
        val job = launch { retryPermissionDenied(attempts = 5, delayMillis = 30, open = refusingThen(99, opens)).toList() }
        runCurrent()
        job.cancel()
        advanceTimeBy(80)
        assertEquals(1, opens[0])
    }

    @Test fun `zero attempts surfaces the first refusal`() = runTest {
        val opens = IntArray(1)
        val error = runCatching { retryPermissionDenied(attempts = 0, delayMillis = 10, open = refusingThen(99, opens)).toList() }.exceptionOrNull()
        assertTrue(error is SignalPermissionDenied)
    }
}
