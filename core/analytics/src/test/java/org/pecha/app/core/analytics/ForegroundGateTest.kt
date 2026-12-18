package org.pecha.app.core.analytics

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Ported from Flutter test/core/analytics/foreground_gate_test.dart.
class ForegroundGateTest {
    @Test
    fun `holds calls until opened, then sends them in order`() = runTest {
        val gate = ForegroundGate()
        val sent = mutableListOf<String>()

        gate.run { sent += "a" }
        gate.run { sent += "b" }
        assertEquals(emptyList<String>(), sent)

        gate.open()
        assertEquals(listOf("a", "b"), sent)

        gate.run { sent += "c" }
        assertEquals(listOf("a", "b", "c"), sent)
    }

    @Test
    fun `a call made while the queue drains goes after it`() = runTest {
        val gate = ForegroundGate()
        val sent = mutableListOf<String>()

        gate.run {
            gate.run { sent += "late" }
            sent += "first"
        }
        gate.run { sent += "second" }

        gate.open()
        assertEquals(listOf("first", "second", "late"), sent)
        assertTrue(gate.isOpen)
    }

    @Test
    fun `a headless run that never opens sends nothing`() = runTest {
        val gate = ForegroundGate(maxPending = 2)
        val sent = mutableListOf<String>()

        for (name in listOf("a", "b", "c")) gate.run { sent += name }
        assertEquals(emptyList<String>(), sent)
        assertEquals("oldest dropped past the cap", 2, gate.pendingCount)

        gate.open()
        assertEquals(listOf("b", "c"), sent)
    }

    @Test
    fun `discarded calls are never sent`() = runTest {
        val gate = ForegroundGate()
        val sent = mutableListOf<String>()

        gate.run { sent += "old identity" }
        gate.discardPending()
        gate.open()

        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `a failing call does not stop the rest`() = runTest {
        val gate = ForegroundGate()
        val sent = mutableListOf<String>()

        gate.run { throw IllegalStateException("boom") }
        gate.run { sent += "after" }
        gate.open()

        assertEquals(listOf("after"), sent)
    }
}
