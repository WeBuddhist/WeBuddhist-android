package org.pecha.app.core.notifications.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.notifications.push.PushTapTarget.DirectChat
import org.pecha.app.core.notifications.push.PushTapTarget.EventDetail
import org.pecha.app.core.notifications.push.PushTapTarget.EventPrayerRequests
import org.pecha.app.core.notifications.push.PushTapTarget.GroupChat
import org.pecha.app.core.notifications.push.PushTapTarget.GroupPrayerRequests
import org.pecha.app.core.notifications.push.PushTapTarget.GroupProfile
import org.pecha.app.core.notifications.push.PushTapTarget.Home
import org.pecha.app.core.notifications.push.PushTapTarget.PostDetail
import org.pecha.app.core.notifications.push.PushTapTarget.Practice
import org.pecha.app.core.notifications.push.PushTapTarget.PracticeMyPractices
import org.pecha.app.core.notifications.push.PushTapTarget.SeriesDetail
import org.pecha.app.core.notifications.push.PushTapTarget.Timers

/**
 * Ported from Flutter `push_message_navigator_test.dart` (`resolvePushTap`)
 * and `push_group_routing_test.dart`. Room payloads mirror the worker's
 * `build_chat_notification_data` / `build_prayer_notification_data`:
 * `source_id` is always the room id.
 */
class ResolvePushTapTest {
    private fun target(vararg data: Pair<String, String>) = resolvePushTap(mapOf(*data)).target

    private fun assertResolves(expected: PushTapResolution, vararg data: Pair<String, String>) =
        assertEquals(expected, resolvePushTap(mapOf(*data)))

    @Test
    fun `verse of the day session types open Home`() {
        for (type in listOf("VERSE_OF_DAY", "verse_of_day", "VERSE", "QUOTE", "DAILY_VERSE", "VERSE_OF_THE_DAY")) {
            assertEquals("session_type=$type", Home, target("session_type" to type))
            assertEquals("type=$type", Home, target("type" to type))
        }
    }

    @Test
    fun `empty or unknown payloads open Home, not Practice`() {
        assertEquals(Home, target())
        assertEquals(Home, target("session_type" to ""))
        assertEquals(Home, target("session_type" to "ANNOUNCEMENT"))
    }

    @Test
    fun `PLAN with source_id opens My Practices, without it Home`() {
        assertResolves(PushTapResolution(PracticeMyPractices, "plan-1"), "session_type" to "PLAN", "source_id" to "plan-1")
        assertEquals(Home, target("session_type" to "PLAN"))
    }

    @Test
    fun `SERIES with source_id opens series detail`() {
        assertResolves(PushTapResolution(SeriesDetail, "series-1"), "session_type" to "SERIES", "source_id" to "series-1")
    }

    @Test
    fun `TIMER opens timers, and recitation and accumulation open Practice`() {
        assertEquals(Timers, target("session_type" to "TIMER"))
        assertEquals(Practice, target("session_type" to "RECITATION"))
        assertEquals(Practice, target("session_type" to "RECITATION_COLLECTION"))
        assertEquals(Practice, target("session_type" to "ACCUMULATION"))
    }

    @Test
    fun `group CHAT routes by group_id, not the room id in source_id`() {
        assertResolves(
            PushTapResolution(GroupChat, "group-1"),
            "notification_type" to "CHAT_MESSAGE", "session_type" to "CHAT", "chat_kind" to "GROUP",
            "room_id" to "room-1", "group_id" to "group-1", "source_id" to "room-1",
        )
    }

    @Test
    fun `private CHAT opens the direct chat by room id, without one Home`() {
        assertResolves(
            PushTapResolution(DirectChat, "room-1"),
            "notification_type" to "CHAT_MESSAGE", "session_type" to "CHAT", "chat_kind" to "PRIVATE",
            "room_id" to "room-1", "group_id" to "", "source_id" to "room-1",
        )
        assertEquals(Home, target("session_type" to "CHAT", "chat_kind" to "PRIVATE", "source_id" to ""))
    }

    @Test
    fun `PRAYER_REQUEST from an event room looks the event up by room`() {
        assertResolves(
            PushTapResolution(EventPrayerRequests, "room-1", resolvesRoom = true),
            "notification_type" to "PRAYER_REQUEST", "session_type" to "CHAT", "chat_kind" to "EVENT",
            "room_id" to "room-1", "message_id" to "msg-1", "group_id" to "", "source_id" to "room-1",
        )
    }

    @Test
    fun `PRAYER_RECEIVED opens prayer requests by its event_id`() {
        val actual = resolvePushTap(
            mapOf(
                "notification_type" to "PRAYER_RECEIVED", "session_type" to "CHAT", "chat_kind" to "EVENT",
                "room_id" to "room-1", "prayer_id" to "prayer-1", "group_id" to "", "event_id" to "event-1",
                "prayer_count" to "3", "source_id" to "room-1",
            ),
        )
        assertEquals(PushTapResolution(EventPrayerRequests, "event-1"), actual)
        assertFalse(actual.resolvesRoom)
    }

    @Test
    fun `a plain message in an event room opens prayer requests`() {
        assertResolves(
            PushTapResolution(EventPrayerRequests, "room-1", resolvesRoom = true),
            "notification_type" to "CHAT_MESSAGE", "session_type" to "CHAT", "chat_kind" to "EVENT", "group_id" to "", "source_id" to "room-1",
        )
    }

    @Test
    fun `prayer pushes from a group room open the space's prayers`() {
        assertResolves(
            PushTapResolution(GroupPrayerRequests, "grp-1"),
            "notification_type" to "PRAYER_REQUEST", "session_type" to "CHAT", "chat_kind" to "GROUP", "group_id" to "grp-1", "source_id" to "room-1",
        )
        // Without a group_id the space is looked up by room.
        assertResolves(
            PushTapResolution(GroupPrayerRequests, "room-1", resolvesRoom = true),
            "notification_type" to "PRAYER_RECEIVED", "session_type" to "CHAT", "chat_kind" to "GROUP", "group_id" to "", "source_id" to "room-1",
        )
    }

    @Test
    fun `a plain message in a group room still opens group chat`() {
        assertResolves(
            PushTapResolution(GroupChat, "grp-1"),
            "notification_type" to "CHAT_MESSAGE", "session_type" to "CHAT", "chat_kind" to "GROUP", "group_id" to "grp-1", "source_id" to "room-1",
        )
    }

    @Test
    fun `room pushes missing what they route by fall back to Home`() {
        // An event room push without a room id.
        assertEquals(Home, target("notification_type" to "PRAYER_REQUEST", "session_type" to "CHAT", "chat_kind" to "EVENT"))
        // A prayer notification without session_type.
        assertEquals(Home, target("notification_type" to "PRAYER_REQUEST", "chat_kind" to "EVENT", "source_id" to "room-1"))
        // Group CHAT without a group_id.
        assertEquals(Home, target("session_type" to "CHAT", "chat_kind" to "GROUP", "group_id" to "", "source_id" to "room-1"))
        assertEquals(Home, target("session_type" to "CHAT", "chat_kind" to "GROUP", "source_id" to "room-1"))
    }

    @Test
    fun `GROUP_POST opens the post detail, without source_id Home`() {
        assertResolves(
            PushTapResolution(PostDetail, "post-1"),
            "notification_type" to "GROUP_POST", "session_type" to "GROUP_POST", "post_id" to "post-1", "group_id" to "group-1", "source_id" to "post-1",
        )
        assertEquals(Home, target("session_type" to "GROUP_POST"))
    }

    @Test
    fun `EVENT and EVENT_REMINDER open the event detail, without source_id Home`() {
        assertResolves(
            PushTapResolution(EventDetail, "event-1"),
            "notification_type" to "EVENT", "session_type" to "EVENT", "event_id" to "event-1", "group_id" to "group-1", "source_id" to "event-1",
        )
        assertResolves(
            PushTapResolution(EventDetail, "evt-1"),
            "session_type" to "EVENT_REMINDER", "notification_type" to "EVENT_REMINDER", "reminder_type" to "T_MINUS_10",
            "event_id" to "evt-1", "source_id" to "evt-1",
        )
        assertEquals(Home, target("session_type" to "EVENT"))
        assertEquals(Home, target("session_type" to "EVENT_REMINDER"))
    }

    @Test
    fun `created and decided join requests open the group profile, without source_id Home`() {
        for (type in listOf("JOIN_REQUEST_CREATED", "JOIN_REQUEST_DECIDED")) {
            assertResolves(
                PushTapResolution(GroupProfile, "group-1"),
                "notification_type" to type, "session_type" to "GROUP", "join_request_id" to "jr-1", "group_id" to "group-1", "source_id" to "group-1",
            )
        }
        assertEquals(Home, target("notification_type" to "JOIN_REQUEST_CREATED", "session_type" to "GROUP", "status" to "PENDING"))
    }

    @Test
    fun `recognises verse-of-day aliases`() {
        assertTrue(PushSessionType.isVerseOfDay("VERSE_OF_DAY"))
        assertFalse(PushSessionType.isVerseOfDay("PLAN"))
    }
}
