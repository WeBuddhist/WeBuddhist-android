package org.pecha.app.core.analytics

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.analytics.appopen.AppOpenStore

// Ported from Flutter test/core/analytics/install_attribution_analytics_test.dart.
class InstallAttributionAnalyticsTest {
    private class MemoryStore : AppOpenStore {
        val values = mutableMapOf<String, Any>()

        override suspend fun getString(key: String) = values[key] as String?

        override suspend fun getBool(key: String): Boolean? {
            yield() // a real store suspends: lets overlapping callbacks interleave
            return values[key] as Boolean?
        }

        override suspend fun setString(key: String, value: String) {
            values[key] = value
        }

        override suspend fun setBool(key: String, value: Boolean) {
            values[key] = value
        }

        override suspend fun remove(key: String) {
            values.remove(key)
        }
    }

    private val service = RecordingAnalyticsService()
    private val store = MemoryStore()
    private val analytics = InstallAttributionAnalytics(service, store)

    @Test
    fun `the install campaign is sent once, also as set-once person data`() = runTest {
        analytics.attributionReceived(
            mapOf(
                "attributedChannel" to "instagram",
                "attributedCampaign" to " tara_2026 ",
                "attributedAdGroup" to "",
                "attributedContent" to "reel",
            ),
        )

        assertEquals(listOf(AnalyticsEvents.INSTALL_ATTRIBUTED), service.eventNames)
        val expected = mapOf("acquisition_channel" to "instagram", "acquisition_campaign" to "tara_2026")
        assertEquals(expected + ("\$set_once" to expected), service.events.single().properties)
        assertEquals(true, store.values[InstallAttributionAnalytics.SENT_KEY])
    }

    @Test
    fun `a later attribution for the same install is not sent again`() = runTest {
        analytics.attributionReceived(mapOf("attributedChannel" to "instagram"))
        analytics.attributionReceived(mapOf("attributedChannel" to "facebook"))

        assertEquals(listOf(AnalyticsEvents.INSTALL_ATTRIBUTED), service.eventNames)
    }

    @Test
    fun `two callbacks arriving together send one event`() = runTest {
        listOf(
            async { analytics.attributionReceived(mapOf("attributedChannel" to "instagram")) },
            async { analytics.attributionReceived(mapOf("attributedChannel" to "facebook")) },
        ).awaitAll()

        assertEquals(listOf(AnalyticsEvents.INSTALL_ATTRIBUTED), service.eventNames)
        assertEquals("instagram", service.events.single().properties["acquisition_channel"])
    }

    @Test
    fun `an attribution without channel or campaign sends nothing`() = runTest {
        analytics.attributionReceived(mapOf("attributedAdCreative" to "banner"))

        assertTrue(service.events.isEmpty())
        assertTrue(store.values.isEmpty())
    }

    @Test
    fun `an install the Flutter app already attributed is not sent again`() = runTest {
        store.values[InstallAttributionAnalytics.SENT_KEY] = true

        analytics.attributionReceived(mapOf("attributedChannel" to "instagram"))

        assertTrue(service.events.isEmpty())
    }

    /** PostHog without a key, or whose setup failed: it cannot store person properties. */
    private class OffService(val inner: RecordingAnalyticsService) : AnalyticsService by inner, PersonProfileAnalytics {
        override val acceptsPersonProperties = false
    }

    @Test
    fun `when PostHog cannot store it, nothing is sent or marked as sent`() = runTest {
        var waited = false
        val off = InstallAttributionAnalytics(OffService(service), store) { waited = true }

        off.attributionReceived(mapOf("attributedChannel" to "instagram"))

        assertTrue(waited)
        assertTrue(service.events.isEmpty())
        assertTrue(store.values.isEmpty())
        // A later launch where PostHog works still sends it.
        analytics.attributionReceived(mapOf("attributedChannel" to "instagram"))
        assertEquals(listOf(AnalyticsEvents.INSTALL_ATTRIBUTED), service.eventNames)
    }
}
