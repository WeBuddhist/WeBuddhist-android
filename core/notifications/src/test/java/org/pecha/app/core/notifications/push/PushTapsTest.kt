package org.pecha.app.core.notifications.push

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.analytics.EntryAnalytics
import org.pecha.app.core.analytics.PushAppState
import org.pecha.app.core.analytics.RecordingAnalyticsService

/**
 * Where each tap lands, and the room lookups (Flutter
 * `push_message_navigator_test.dart`, "PushMessageNavigator room lookup").
 */
class PushTapsTest {
    private class FakeNavigation : PushNavigation {
        val calls = mutableListOf<String>()
        var location: String? = "/home"

        override fun go(location: String) {
            calls += "go $location"
            this.location = location
        }

        override fun push(location: String) {
            calls += "push $location"
            this.location = location
        }

        override fun selectTab(index: Int) {
            calls += "tab $index"
        }

        override fun currentLocation() = location
    }

    /** `room` stays pending until the test completes it, so the order lookups finish in is the test's. */
    private class FakeRooms : PushRoomLookup {
        val requested = mutableListOf<String>()
        val pending = mutableMapOf<String, CompletableDeferred<PushRoom?>>()

        override suspend fun room(roomId: String): PushRoom? {
            requested += roomId
            return pending.getOrPut(roomId) { CompletableDeferred() }.await()
        }
    }

    private val nav = FakeNavigation()
    private val rooms = FakeRooms()

    private fun TestScope.taps(lookup: PushRoomLookup? = rooms) = PushTaps(backgroundScope, lookup).apply {
        attach(nav)
        setReady(true)
    }

    private fun roomPrayers(roomId: String, kind: String = "EVENT", type: String = "PRAYER_REQUEST") =
        mapOf("session_type" to "CHAT", "chat_kind" to kind, "notification_type" to type, "source_id" to roomId)

    @Test
    fun `each target lands where Flutter's does`() = runTest {
        val taps = taps()
        fun landsAt(data: Map<String, String>, vararg calls: String) {
            nav.calls.clear()
            taps.open(data)
            assertEquals(data.toString(), calls.toList(), nav.calls)
        }
        landsAt(mapOf("session_type" to "PLAN", "source_id" to "p1"), "tab 1", "go /home", "push /practice/my-practices")
        landsAt(mapOf("session_type" to "SERIES", "source_id" to "s1"), "go /home", "push /home/series/s1")
        landsAt(mapOf("session_type" to "TIMER"), "go /home", "push /home/timers")
        landsAt(mapOf("session_type" to "CHAT", "chat_kind" to "GROUP", "group_id" to "g1", "source_id" to "r1"), "push /groups/g1/chat")
        landsAt(mapOf("session_type" to "CHAT", "chat_kind" to "PRIVATE", "source_id" to "r1"), "push /direct-chat/r1")
        landsAt(mapOf("session_type" to "GROUP_POST", "source_id" to "post1"), "go /home", "push /home/posts/post1")
        landsAt(mapOf("session_type" to "EVENT", "source_id" to "e1"), "go /home", "push /home/events/e1?from=push")
        landsAt(mapOf("session_type" to "GROUP", "source_id" to "g1"), "go /home", "push /home/group/g1?from=push")
        landsAt(roomPrayers("r1") + ("event_id" to "e1"), "go /home", "push /home/events/e1?prayers=1&from=push")
        landsAt(roomPrayers("r1", kind = "GROUP") + ("group_id" to "g1"), "go /home", "push /home/group/g1?prayers=1&from=push")
        landsAt(mapOf("session_type" to "RECITATION"), "tab 1", "go /home")
        landsAt(mapOf("session_type" to "VERSE_OF_DAY"), "tab 0", "go /home")
    }

    @Test
    fun `a PLAN tap hands its plan over before My Practices opens`() = runTest {
        val taps = taps()
        taps.onPlanTap = { nav.calls += "plan $it" }
        taps.open(mapOf("session_type" to "PLAN", "source_id" to "p1"))
        assertEquals("plan p1", nav.calls.first())
    }

    @Test
    fun `taps wait until the app is attached and off the splash`() = runTest {
        val taps = PushTaps(backgroundScope)
        taps.open(mapOf("session_type" to "TIMER"))
        taps.attach(nav)
        assertEquals(emptyList<String>(), nav.calls)
        taps.setReady(true)
        assertEquals(listOf("go /home", "push /home/timers"), nav.calls)
    }

    @Test
    fun `opens the looked-up event with its prayer requests`() = runTest {
        val taps = taps()
        taps.open(roomPrayers("room-1"))
        runCurrent()
        assertEquals(listOf("room-1"), rooms.requested)

        rooms.pending.getValue("room-1").complete(PushRoom(eventId = "event-1", groupId = null))
        runCurrent()

        assertEquals("/home/events/event-1?prayers=1&from=push", nav.location)
    }

    @Test
    fun `opens the looked-up space with its prayer requests`() = runTest {
        val taps = taps()
        taps.open(roomPrayers("room-1", kind = "GROUP", type = "PRAYER_RECEIVED"))
        runCurrent()

        rooms.pending.getValue("room-1").complete(PushRoom(eventId = null, groupId = "grp-1"))
        runCurrent()

        assertEquals("/home/group/grp-1?prayers=1&from=push", nav.location)
    }

    @Test
    fun `falls back to Home when the room cannot be loaded or has no event`() = runTest {
        val taps = taps()
        for (room in listOf(null, PushRoom(null, null))) {
            nav.location = "/other"
            taps.open(roomPrayers("room-1"))
            runCurrent()
            rooms.pending.remove("room-1")!!.complete(room)
            runCurrent()
            assertEquals("/home", nav.location)
        }
    }

    @Test
    fun `without a room lookup a room push opens Home`() = runTest {
        val taps = taps(lookup = null)
        nav.location = "/other"
        taps.open(roomPrayers("room-1"))
        assertEquals("/home", nav.location)
    }

    @Test
    fun `a lookup superseded by a newer tap does not navigate`() = runTest {
        val taps = taps()
        taps.open(roomPrayers("room-1"))
        taps.open(roomPrayers("room-2"))
        runCurrent()

        rooms.pending.getValue("room-2").complete(PushRoom("event-2", null))
        runCurrent()
        rooms.pending.getValue("room-1").complete(PushRoom("event-1", null))
        runCurrent()

        assertEquals("/home/events/event-2?prayers=1&from=push", nav.location)
    }

    @Test
    fun `a lookup is dropped once the user opens another screen`() = runTest {
        val taps = taps()
        taps.open(roomPrayers("room-1"))
        runCurrent()
        nav.location = "/other"

        rooms.pending.getValue("room-1").complete(PushRoom("event-1", null))
        runCurrent()

        assertEquals("/other", nav.location)
    }

    @Test
    fun `a routed tap records push_notification_opened with the payload's values`() = runTest {
        val recorded = RecordingAnalyticsService()
        val taps = PushTaps(backgroundScope, rooms, EntryAnalytics(recorded, backgroundScope))

        // Before the app is ready: nothing is routed, so nothing is recorded yet.
        taps.open(mapOf("session_type" to " plan ", "source_id" to "p1", "campaign" to " "), PushAppState.TERMINATED)
        runCurrent()
        assertTrue(recorded.events.isEmpty())

        taps.attach(nav)
        taps.setReady(true)
        runCurrent()

        assertEquals(listOf("push_notification_opened"), recorded.eventNames)
        assertEquals(
            mapOf("session_type" to "PLAN", "source_id" to "p1", "app_state" to "terminated"),
            recorded.events.single().properties,
        )
    }
}
