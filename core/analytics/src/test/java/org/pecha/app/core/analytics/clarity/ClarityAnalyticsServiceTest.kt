package org.pecha.app.core.analytics.clarity

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Ported from Flutter test/core/analytics/clarity_analytics_service_test.dart, plus the
// session behaviour, which Flutter could not test without the plugin.
class ClarityAnalyticsServiceTest {
    private class FakeClient(private val valid: Boolean = true) : ClarityClient {
        val calls = mutableListOf<String>()

        override fun start() = valid.also { calls += "start" }

        override fun setCustomUserId(userId: String) {
            calls += "user:$userId"
        }

        override fun setCustomTag(key: String, vararg values: String) {
            calls += "tag:$key=${values.joinToString(",")}"
        }

        override fun sendCustomEvent(event: String) {
            calls += "event:$event"
        }

        override fun setCurrentScreenName(name: String) {
            calls += "screen:$name"
        }

        override fun startNewSession() {
            calls += "newSession"
        }
    }

    private val client = FakeClient()
    private val service = ClarityAnalyticsService(client, environment = "production", newAnonymousId = { "anon-1" })

    @Test
    fun `formatEventDetails returns null without properties`() {
        assertNull(ClarityAnalyticsService.formatEventDetails("x", null))
        assertNull(ClarityAnalyticsService.formatEventDetails("x", emptyMap()))
        assertNull(ClarityAnalyticsService.formatEventDetails("x", mapOf("a" to null)))
    }

    @Test
    fun `formatEventDetails appends properties in order and skips redacted keys`() {
        val details = ClarityAnalyticsService.formatEventDetails(
            "auth_login_failed",
            linkedMapOf("method" to "google", "email" to "someone@example.com", "reason" to "user\ncancelled", "attempt" to 2),
        )

        assertEquals("auth_login_failed method=google reason=user cancelled attempt=2", details)
    }

    @Test
    fun `formatEventDetails cuts to the Clarity custom event limit`() {
        val details = ClarityAnalyticsService.formatEventDetails("plan_viewed", mapOf("note" to "x".repeat(300)))!!

        assertEquals(254, details.length)
        assertTrue(details.startsWith("plan_viewed note=xxx"))
    }

    @Test
    fun `tagEntries drops blanks and stringifies values`() {
        val entries = ClarityAnalyticsService.tagEntries(
            mapOf("is_guest" to true, "blank" to "   ", "access_token" to "secret", "count" to 3),
        )

        assertEquals(mapOf("is_guest" to "true", "count" to "3"), entries.toMap())
    }

    @Test
    fun `tagEntries leaves out PostHog person properties`() {
        val entries = ClarityAnalyticsService.tagEntries(
            mapOf("method" to "sms", "\$set_once" to mapOf("signup_method" to "sms")),
        )

        assertEquals(mapOf("method" to "sms"), entries.toMap())
    }

    @Test
    fun `starts with the environment tags`() = runTest {
        service.initialize()

        assertEquals(listOf("start", "tag:environment=production", "tag:app_flavor=prod"), client.calls)
    }

    @Test
    fun `an invalid project id starts nothing and drops every call`() = runTest {
        val invalid = FakeClient(valid = false)
        val service = ClarityAnalyticsService(invalid, environment = "production")

        service.initialize()
        service.track("plan_viewed")
        service.identify("u1")

        assertEquals(listOf("start"), invalid.calls)
    }

    @Test
    fun `an event goes out bare, then with its details, and tags its sangha`() = runTest {
        service.initialize()
        client.calls.clear()

        service.track("post_viewed", linkedMapOf("group_id" to "g1", "post_id" to "p1"))
        service.track("post_liked", mapOf("group_id" to "g2"))
        service.track("post_viewed", mapOf("group_id" to "g1"))

        assertEquals(
            listOf(
                "event:post_viewed",
                "event:post_viewed group_id=g1 post_id=p1",
                "tag:sangha=g1",
                "event:post_liked",
                "event:post_liked group_id=g2",
                "tag:sangha=g1,g2",
                "event:post_viewed",
                "event:post_viewed group_id=g1",
            ),
            client.calls,
        )
    }

    @Test
    fun `PostHog's own events are skipped`() = runTest {
        service.initialize()
        client.calls.clear()

        service.track("\$set", mapOf("\$set" to mapOf("ui_language" to "bo")))

        assertTrue(client.calls.isEmpty())
    }

    @Test
    fun `reset swaps in an anonymous id, blanks the sangha tag and cuts a new session`() = runTest {
        service.initialize()
        service.identify("u1")
        service.track("group_viewed", mapOf("group_id" to "g1"))
        client.calls.clear()

        service.reset()

        assertEquals(listOf("tag:sangha=none", "user:anon-1", "newSession"), client.calls)
    }
}
