package org.pecha.app.core.analytics

import java.time.LocalTime
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

// Ported from Flutter test/core/analytics/entry_analytics_test.dart.
class EntryAnalyticsTest {
    private val service = RecordingAnalyticsService()

    private fun TestScope.analytics() = EntryAnalytics(service, backgroundScope)

    @Test
    fun `a deep link carries its utm values when it has them`() = runTest {
        analytics().deepLinkOpened(source = "app_links", routeKind = "event", targetId = "e1", utmSource = "instagram", utmCampaign = "tara_2026")
        runCurrent()

        assertEquals(
            mapOf("source" to "app_links", "route_kind" to "event", "target_id" to "e1", "utm_source" to "instagram", "utm_campaign" to "tara_2026"),
            service.events.single().properties,
        )
    }

    @Test
    fun `deepLinkOpened carries the handler, route kind and target`() = runTest {
        analytics().deepLinkOpened(source = "app_links", routeKind = "series", targetId = "s1")
        runCurrent()

        assertEquals(listOf(AnalyticsEvents.DEEP_LINK_OPENED), service.eventNames)
        assertEquals(mapOf("source" to "app_links", "route_kind" to "series", "target_id" to "s1"), service.events.single().properties)
    }

    @Test
    fun `pushNotificationOpened carries the payload ids and app state`() = runTest {
        analytics().pushNotificationOpened(appState = PushAppState.TERMINATED, sessionType = "PLAN", sourceId = "p1")
        runCurrent()

        assertEquals(listOf(AnalyticsEvents.PUSH_NOTIFICATION_OPENED), service.eventNames)
        assertEquals(mapOf("session_type" to "PLAN", "source_id" to "p1", "app_state" to "terminated"), service.events.single().properties)
    }

    @Test
    fun `pushNotificationOpened carries the notification id and campaign`() = runTest {
        analytics().pushNotificationOpened(
            appState = PushAppState.BACKGROUND,
            sessionType = "PLAN",
            sourceId = null,
            notificationId = "n1",
            campaign = "losar",
        )
        runCurrent()

        assertEquals(
            mapOf("session_type" to "PLAN", "source_id" to null, "app_state" to "background", "notification_id" to "n1", "campaign" to "losar"),
            service.events.single().properties,
        )
    }

    @Test
    fun `localNotificationOpened carries the type and lateness`() = runTest {
        analytics().localNotificationOpened(type = "recitation", minutesAfterScheduled = 12)
        runCurrent()

        assertEquals(listOf(AnalyticsEvents.LOCAL_NOTIFICATION_OPENED), service.eventNames)
        assertEquals(mapOf("type" to "recitation", "minutes_after_scheduled" to 12), service.events.single().properties)
    }

    @Test
    fun `the permission prompt and its answer name the OS`() = runTest {
        val analytics = analytics()
        analytics.notificationPermissionPrompted(os = NotificationOs.IOS)
        analytics.notificationPermissionAnswered(granted = true, os = NotificationOs.IOS)
        analytics.notificationPermissionAnswered(granted = false)
        runCurrent()

        assertEquals(
            listOf(
                AnalyticsEvents.NOTIFICATION_PERMISSION_PROMPTED,
                AnalyticsEvents.NOTIFICATION_PERMISSION_GRANTED,
                AnalyticsEvents.NOTIFICATION_PERMISSION_DENIED,
            ),
            service.eventNames,
        )
        assertEquals(mapOf("os" to "ios"), service.events.first().properties)
        assertEquals(mapOf("os" to "android"), service.events.last().properties)
    }

    @Test
    fun `minutesSinceScheduled wraps around midnight`() {
        // 07:10 reminder tapped at 07:25.
        assertEquals(15, minutesSinceScheduled(7 * 60 + 10, LocalTime.of(7, 25)))
        // 23:50 reminder tapped at 00:05 the next day.
        assertEquals(15, minutesSinceScheduled(23 * 60 + 50, LocalTime.of(0, 5)))
    }
}
