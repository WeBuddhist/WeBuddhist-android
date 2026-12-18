package org.pecha.app.core.analytics

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Ported from Flutter test/core/analytics/composite_analytics_service_test.dart.
class CompositeAnalyticsServiceTest {
    private open class Spy : AnalyticsService {
        val calls = mutableListOf<String>()

        override suspend fun initialize() {
            calls += "initialize"
        }

        override suspend fun identify(userId: String, properties: Map<String, Any?>?) {
            calls += "identify:$userId"
        }

        override suspend fun reset() {
            calls += "reset"
        }

        override suspend fun track(event: String, properties: Map<String, Any?>?) {
            calls += "track:$event"
        }

        override suspend fun setSuperProperties(properties: Map<String, Any?>) {
            calls += "super:${properties.keys.joinToString(",")}"
        }
    }

    /** A backend that keeps person profiles, on or off. */
    private class Profile(override val acceptsPersonProperties: Boolean) : Spy(), PersonProfileAnalytics

    private class Failing : Spy() {
        override suspend fun identify(userId: String, properties: Map<String, Any?>?) = throw IllegalStateException("backend down")
    }

    @Test
    fun `fans every call out to each backend`() = runTest {
        val first = Spy()
        val second = Spy()
        val composite = CompositeAnalyticsService(listOf(first, second))

        composite.initialize()
        composite.identify("u1")
        composite.track("plan_viewed")
        composite.setSuperProperties(mapOf("is_guest" to true))
        composite.reset()

        val expected = listOf("initialize", "identify:u1", "track:plan_viewed", "super:is_guest", "reset")
        assertEquals(expected, first.calls)
        assertEquals(expected, second.calls)
    }

    @Test
    fun `a failing backend does not block the others`() = runTest {
        val healthy = Spy()
        val composite = CompositeAnalyticsService(listOf(Failing(), healthy))

        composite.identify("u1")

        assertEquals(listOf("identify:u1"), healthy.calls)
    }

    @Test
    fun `person properties are accepted when a backend that keeps profiles is on`() {
        val composite = CompositeAnalyticsService(listOf(Profile(acceptsPersonProperties = true), Spy()))

        assertTrue(composite.acceptsPersonProperties)
        assertTrue(composite.canStorePersonProperties)
    }

    @Test
    fun `person properties are not accepted when that backend is off, whatever else runs`() {
        val composite = CompositeAnalyticsService(listOf(NoOpAnalyticsService, Spy()))

        assertFalse(composite.acceptsPersonProperties)
        assertFalse(composite.canStorePersonProperties)
    }

    @Test
    fun `a service that cannot say is taken to accept them`() {
        val unknown: AnalyticsService = Spy()

        assertTrue(unknown.canStorePersonProperties)
        assertFalse(NoOpAnalyticsService.canStorePersonProperties)
    }
}
