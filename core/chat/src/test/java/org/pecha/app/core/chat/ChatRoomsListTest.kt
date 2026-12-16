package org.pecha.app.core.chat

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `chat_rooms_list_test.dart`. */
class ChatRoomsListTest {
    private fun room(
        id: String,
        groupId: String? = "g1",
        eventId: String? = null,
        otherUserId: String? = null,
        updatedAt: String = "2026-09-01T10:00:00Z",
        unreadCount: Int = 0,
        unreadPrayer: Int = 0,
        lastMessageAt: String? = null,
    ) = ChatRoom(
        id = id,
        createdBy = "u9",
        groupId = groupId,
        eventId = eventId,
        kind = "group",
        name = "Room $id",
        memberCount = 3,
        updatedAt = Instant.parse(updatedAt),
        unreadChat = unreadCount,
        unreadPrayer = unreadPrayer,
        lastMessage = lastMessageAt?.let { ChatMessagePreview("m1", "u1", "u1@example.com", null, "hello", Instant.parse(it)) },
        otherUserId = otherUserId,
    )

    private fun direct(id: String, unreadCount: Int = 0) = room(id, groupId = null, otherUserId = "team", unreadCount = unreadCount)

    // isDirectChatRoom

    @Test fun `a direct room has no space or event and names the other person`() = assertTrue(isDirectChatRoom(direct("d")))

    @Test fun `a space or event room is not direct`() {
        assertFalse(isDirectChatRoom(room("g", otherUserId = "u2")))
        assertFalse(isDirectChatRoom(room("e", groupId = null, eventId = "ev1", otherUserId = "u2")))
    }

    @Test fun `a room without the other person cannot be replied to`() {
        assertFalse(isDirectChatRoom(room("x", groupId = null)))
        assertFalse(isDirectChatRoom(room("x", groupId = null, otherUserId = "")))
    }

    @Test fun `a direct room is titled after the other person when known`() {
        assertEquals("Ada", chatRoomTitle(direct("d").copy(otherUserName = " Ada ")))
        assertEquals("Room d", chatRoomTitle(direct("d").copy(otherUserName = " ")))
        assertEquals("Room g", chatRoomTitle(room("g").copy(otherUserName = "Ada")))
    }

    // chatListRooms

    @Test fun `keeps space and direct rooms, drops event rooms`() {
        val rooms = listOf(room("a"), room("b", groupId = null), room("c", groupId = ""), room("e", groupId = null, eventId = "ev1"), direct("d"))
        assertEquals(listOf("a", "d"), chatListRooms(rooms).map { it.id })
    }

    @Test fun `drops a room with no id, which cannot be opened`() {
        assertTrue(chatListRooms(listOf(room(""))).isEmpty())
        assertTrue(chatListRooms(listOf(direct(""))).isEmpty())
    }

    @Test fun `orders direct and space rooms together by recency`() {
        val rooms = listOf(room("group", updatedAt = "2026-09-01T10:00:00Z"), room("team", groupId = null, otherUserId = "team", updatedAt = "2026-09-02T10:00:00Z"))
        assertEquals(listOf("team", "group"), chatListRooms(rooms).map { it.id })
    }

    @Test fun `orders most recently active first`() {
        val rooms = listOf(room("old", updatedAt = "2026-08-01T10:00:00Z"), room("new", updatedAt = "2026-09-03T10:00:00Z"), room("mid", updatedAt = "2026-09-01T10:00:00Z"))
        assertEquals(listOf("new", "mid", "old"), chatListRooms(rooms).map { it.id })
    }

    @Test fun `a newer last message outranks a stale updated_at`() {
        val rooms = listOf(room("quiet", updatedAt = "2026-09-02T10:00:00Z"), room("busy", updatedAt = "2026-08-01T10:00:00Z", lastMessageAt = "2026-09-03T10:00:00Z"))
        assertEquals(listOf("busy", "quiet"), chatListRooms(rooms).map { it.id })
    }

    @Test fun `ties break stably rather than shuffling between refreshes`() {
        val rooms = listOf(room("b"), room("a"))
        assertEquals(listOf("a", "b"), chatListRooms(rooms).map { it.id })
        assertEquals(listOf("a", "b"), chatListRooms(rooms.reversed()).map { it.id })
    }

    // Unread

    @Test fun `any unread space or direct room counts, event rooms do not`() {
        assertTrue(hasUnreadChatRooms(listOf(room("a"), room("b", unreadCount = 2))))
        assertTrue(hasUnreadChatRooms(listOf(direct("d", unreadCount = 1))))
        assertFalse(hasUnreadChatRooms(listOf(room("e", groupId = null, eventId = "ev1", unreadCount = 5))))
        assertFalse(hasUnreadChatRooms(listOf(room("a"))))
    }

    @Test fun `the chat badge counts the chat only`() {
        assertTrue(room("a", unreadCount = 1).isUnread)
        assertFalse(room("a", unreadPrayer = 3).isUnread)
    }

    @Test fun `a space says whether chat and prayer requests are unread`() {
        assertEquals(SpaceUnread(chat = true, prayer = true), spaceUnreadOf(room("a", unreadCount = 4, unreadPrayer = 2)))
        assertFalse(spaceUnreadOf(room("a")).any)
        val prayerOnly = spaceUnreadOf(room("a", unreadPrayer = 1))
        assertEquals(SpaceUnread(prayer = true), prayerOnly)
        assertTrue(prayerOnly.any)
    }

    @Test fun `maps each unread space room to its space, and nothing else`() {
        val spaces = unreadSpaces(
            listOf(
                room("r1", groupId = "a", unreadCount = 2),
                room("r2", groupId = "b"),
                room("r5", groupId = "c", unreadPrayer = 1),
                direct("r3", unreadCount = 5),
                room("r4", groupId = null, eventId = "ev1", unreadCount = 1),
            ),
        )
        assertEquals(mapOf("a" to SpaceUnread(chat = true), "c" to SpaceUnread(prayer = true)), spaces)
    }

    // roomsWithRoomRead

    private fun rooms() = listOf(room("a", unreadCount = 2), room("b", unreadCount = 3, unreadPrayer = 1))

    @Test fun `with no type, zeroes only that room and keeps the order`() {
        val read = roomsWithRoomRead(rooms(), "b")
        assertEquals(listOf("a", "b"), read.map { it.id })
        assertEquals(listOf(2, 0), read.map { it.unreadCount })
        assertEquals(room("b"), read[1])
    }

    @Test fun `TEXT clears the chat and leaves prayer requests unread`() {
        val read = roomsWithRoomRead(rooms(), "b", ChatMessageType.TEXT)
        assertEquals(0, read[1].unreadChat)
        assertEquals(1, read[1].unreadPrayer)
    }

    @Test fun `PRAYER clears prayer requests and leaves the chat unread`() {
        val read = roomsWithRoomRead(rooms(), "b", ChatMessageType.PRAYER)
        assertEquals(3, read[1].unreadChat)
        assertEquals(0, read[1].unreadPrayer)
    }

    @Test fun `returns the same list when there is nothing to clear`() {
        val list = rooms()
        assertSame(list, roomsWithRoomRead(list, "missing"))
        assertSame(list, roomsWithRoomRead(list, "a", ChatMessageType.PRAYER))
    }
}
