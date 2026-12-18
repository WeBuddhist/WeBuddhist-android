package org.pecha.app.core.analytics

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadyAnalyticsServiceTest {
    @Test
    fun `calls made before the setup has run wait for it, in order`() = runTest {
        val ready = CompletableDeferred<Unit>()
        val recorded = RecordingAnalyticsService()
        val service = ReadyAnalyticsService(recorded) { ready.await() }

        launch { service.identify("u1") }
        launch { service.track("deep_link_opened", mapOf("source" to "airbridge")) }
        runCurrent()
        assertTrue(recorded.events.isEmpty())
        assertTrue(recorded.identified.isEmpty())

        ready.complete(Unit)
        runCurrent()
        assertEquals(listOf("u1"), recorded.identified.map { it.first })
        assertEquals(listOf("deep_link_opened"), recorded.eventNames)
    }

    @Test
    fun `person properties follow the backend behind it`() {
        assertFalse(ReadyAnalyticsService(NoOpAnalyticsService) {}.acceptsPersonProperties)
        assertTrue(ReadyAnalyticsService(RecordingAnalyticsService()) {}.acceptsPersonProperties)
    }

    @Test
    fun `without PostHog or Clarity the no-op service is used`() {
        assertEquals(NoOpAnalyticsService, AnalyticsBackends(posthog = null, clarity = null).service)
    }
}
