package org.pecha.app.core.analytics.posthog

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Ported from Flutter test/core/analytics/posthog_analytics_service_test.dart, plus the
// service's own behaviour, which Flutter could not test without the plugin.
class PostHogAnalyticsServiceTest {
    private class FakeClient : PostHogClient {
        var setUp = 0
        val calls = mutableListOf<String>()
        val captured = mutableListOf<Pair<String, Map<String, Any>?>>()
        val registered = mutableMapOf<String, Any>()

        override fun setup() {
            setUp++
        }

        override fun capture(event: String, properties: Map<String, Any>?) {
            calls += "capture:$event"
            captured += event to properties
        }

        override fun screen(name: String) {
            calls += "screen:$name"
        }

        override fun identify(userId: String, userProperties: Map<String, Any>?, userPropertiesSetOnce: Map<String, Any>?) {
            calls += "identify:$userId:$userProperties:$userPropertiesSetOnce"
        }

        override fun reset() {
            calls += "reset"
            registered.clear()
        }

        override fun register(key: String, value: Any) {
            registered[key] = value
        }
    }

    private val client = FakeClient()

    private fun service(apiKey: String = "phc_test") = PostHogAnalyticsService(
        client = client,
        apiKey = apiKey,
        environment = "production",
        debug = true,
        appVersion = "3.0.0",
        buildNumber = "106",
    )

    @Test
    fun `an event with a group id carries the sangha in groups`() {
        assertEquals(
            mapOf("group_id" to "g1", "x" to 1, "\$groups" to mapOf("sangha" to "g1")),
            PostHogAnalyticsService.withSanghaGroup(mapOf("group_id" to "g1", "x" to 1)),
        )
    }

    @Test
    fun `events without a group id are untouched`() {
        assertEquals(mapOf("x" to 1), PostHogAnalyticsService.withSanghaGroup(mapOf("x" to 1)))
        assertEquals(mapOf("group_id" to ""), PostHogAnalyticsService.withSanghaGroup(mapOf("group_id" to "")))
        assertNull(PostHogAnalyticsService.withSanghaGroup(null))
    }

    @Test
    fun `build_mode is debug in a debug build and release otherwise`() {
        assertEquals("debug", PostHogAnalyticsService.buildMode(debug = true))
        assertEquals("release", PostHogAnalyticsService.buildMode(debug = false))
    }

    @Test
    fun `first_app_version goes out with a login, not a restored session`() {
        assertEquals(
            mapOf("first_app_version" to "2.48.0"),
            PostHogAnalyticsService.setOnceProperties(mapOf("is_guest" to false), "2.48.0"),
        )
        // A cold start re-identifies without person properties.
        assertNull(PostHogAnalyticsService.setOnceProperties(null, "2.48.0"))
        assertNull(PostHogAnalyticsService.setOnceProperties(mapOf("is_guest" to false), null))
    }

    @Test
    fun `personal data is blanked before an event leaves`() {
        val properties = mutableMapOf<String, Any>("email" to "a@b.c", "access_token" to "t", "plan_id" to "p1")
        redactPii(properties)
        assertEquals(mapOf("email" to "***", "access_token" to "***", "plan_id" to "p1"), properties)
    }

    @Test
    fun `null values are dropped, and an empty result is no properties`() {
        assertEquals(mapOf("a" to 1), PostHogAnalyticsService.sanitize(mapOf("a" to 1, "b" to null)))
        assertNull(PostHogAnalyticsService.sanitize(mapOf("b" to null)))
        assertNull(PostHogAnalyticsService.sanitize(null))
    }

    @Test
    fun `without a token nothing is set up and every call is dropped`() = runTest {
        val service = service(apiKey = "")
        service.initialize()
        service.gate.open()
        service.track("plan_viewed")
        service.setSuperProperties(mapOf("x" to 1))

        assertEquals(0, client.setUp)
        assertTrue(client.calls.isEmpty())
        assertTrue(client.registered.isEmpty())
        assertFalse(service.acceptsPersonProperties)
    }

    @Test
    fun `initialize registers the default super properties`() = runTest {
        val service = service()
        service.initialize()

        assertEquals(1, client.setUp)
        assertTrue(service.acceptsPersonProperties)
        assertEquals(
            mapOf(
                "environment" to "production",
                "app_flavor" to "prod",
                "build_mode" to "debug",
                "platform" to "android",
                "app_version" to "3.0.0",
                "build_number" to "106",
            ),
            client.registered,
        )
    }

    @Test
    fun `events wait for the UI, then go out with the sangha group`() = runTest {
        val service = service()
        service.initialize()

        service.track("post_viewed", mapOf("group_id" to "g1", "post_id" to null))
        assertTrue(client.captured.isEmpty())

        service.gate.open()
        assertEquals(
            listOf("post_viewed" to mapOf<String, Any>("group_id" to "g1", "\$groups" to mapOf("sangha" to "g1"))),
            client.captured,
        )
    }

    @Test
    fun `identify sends person properties and first_app_version only with a login`() = runTest {
        val service = service()
        service.initialize()
        service.gate.open()

        service.identify("u1")
        service.identify("u1", mapOf("is_guest" to false))

        assertEquals(
            listOf("identify:u1:null:null", "identify:u1:{is_guest=false}:{first_app_version=3.0.0}"),
            client.calls,
        )
    }

    @Test
    fun `reset drops held calls and keeps the languages and defaults`() = runTest {
        val service = service()
        service.initialize()
        service.setSuperProperties(mapOf("ui_language" to "bo", "content_language" to "en", "is_guest" to true))
        service.track("held_for_old_identity")

        service.reset()
        service.gate.open()

        assertEquals(listOf("reset"), client.calls)
        assertEquals("bo", client.registered["ui_language"])
        assertEquals("en", client.registered["content_language"])
        assertEquals("android", client.registered["platform"])
        assertNull("the account's flag goes with it", client.registered["is_guest"])
    }

    @Test
    fun `screens wait for the UI like events`() = runTest {
        val service = service()
        service.initialize()

        service.captureScreen("tab-home")
        assertTrue(client.calls.isEmpty())

        service.gate.open()
        assertEquals(listOf("screen:tab-home"), client.calls)
    }

    @Test
    fun `lifecycle events skip the gate`() = runTest {
        val service = service()
        service.initialize()

        service.captureLifecycleEvent("Application Opened", mapOf("from_background" to false))
        service.captureLifecycleEvent("Application Backgrounded", emptyMap())

        assertEquals(
            listOf("Application Opened" to mapOf<String, Any>("from_background" to false), "Application Backgrounded" to null),
            client.captured,
        )
    }
}
