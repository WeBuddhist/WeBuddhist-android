package org.pecha.app.core.chat

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

/** The room cases of Flutter `chat_dto_round_trip_test.dart` (reading only; nothing is written back), plus v2 fields. */
class ChatRoomTest {
    @Test fun `a v1 group room reads its count as the chat's`() {
        val room = parseChatRoom(
            json(
                """{"id":"r1","created_by":"u9","group_id":"g1","kind":"GROUP","name":"Sangha","img_url":"https://cdn.example/g.png",
                "member_count":12,"updated_at":"2026-01-03T00:00:00Z","unread_count":4,
                "last_message":{"id":"m1","room_id":"r1","sender_id":"u9","sender_email":"sender@example.com","body":"metta","created_at":"2026-01-02T00:00:00Z"}}""",
            ),
        )
        assertEquals("g1", room.groupId)
        assertEquals(4, room.unreadChat)
        assertEquals(0, room.unreadPrayer)
        assertEquals("https://cdn.example/g.png", room.imgUrl)
        assertEquals(12, room.memberCount)
        assertEquals("metta", room.lastMessage?.body)
        assertEquals(Instant.parse("2026-01-02T00:00:00Z"), room.lastMessage?.createdAt)
    }

    @Test fun `v2 reads unread per type and space_id`() {
        val room = parseChatRoom(json("""{"id":"r1","created_by":"u9","space_id":"g1","kind":"GROUP","name":"Sangha","unread":{"TEXT":3,"PRAYER":1}}"""))
        assertEquals("g1", room.groupId)
        assertEquals(3, room.unreadChat)
        assertEquals(1, room.unreadPrayer)
        assertEquals(4, room.unreadCount)
        assertTrue(room.isUnread)
    }

    @Test fun `a direct room names the other person`() {
        val room = parseChatRoom(
            json(
                """{"id":"r2","created_by":"u1","sender_id":"u1","receiver_id":"u2","kind":"PRIVATE","name":"Ada","member_count":2,
                "other_user_id":"u2","other_user_email":"ada@example.com","other_user_name":"Ada Lovelace","other_user_display_name":"  Ada  ",
                "other_user_avatar_url":"https://a"}""",
            ),
        )
        assertEquals("ada@example.com", room.otherUserEmail)
        assertEquals("Ada", room.otherUserName)
        assertEquals("https://a", room.otherUserAvatarUrl)
        assertEquals("u2", room.receiverId)
    }

    @Test fun `a numeric other_user_id still reads`() {
        assertEquals("42", parseChatRoom(json("""{"id":"r","other_user_id":42}""")).otherUserId)
    }

    @Test fun `is_official marks the WeBuddhist Team chat, and nothing else does`() {
        assertTrue(parseChatRoom(json("""{"id":"r3","kind":"PRIVATE","is_official":true}""")).isOfficial)
        assertFalse(parseChatRoom(json("""{"id":"r4","kind":"PRIVATE"}""")).isOfficial)
        assertFalse(parseChatRoom(json("""{"id":"r4","is_official":"yes"}""")).isOfficial)
        assertFalse(parseChatRoom(json("""{"id":"r4","is_official":"true"}""")).isOfficial)
    }

    @Test fun `chat times without a zone are UTC`() {
        val room = parseChatRoom(json("""{"id":"r","updated_at":"2026-01-03T10:00:00","last_activity_at":"2026-01-03T11:00:00.123456"}"""))
        assertEquals(Instant.parse("2026-01-03T10:00:00Z"), room.updatedAt)
        assertEquals(Instant.parse("2026-01-03T11:00:00.123456Z"), room.lastActivityAt)
    }

    @Test fun `the preview names the sender and keeps deletion and media`() {
        val message = parseChatMessagePreview(
            json(
                """{"id":"m","sender_name":"Tenzin Dorje","sender_display_name":" ","body":"","deleted_at":"2026-01-03T00:00:00Z",
                "media":[{"id":"x","media_type":"IMAGE","thumbnail_url":"https://t"}]}""",
            ),
        )
        assertEquals("Tenzin Dorje", message.senderName)
        assertEquals(Instant.parse("2026-01-03T00:00:00Z"), message.deletedAt)
        assertEquals("IMAGE", message.media.single().mediaType)
        assertEquals(ChatMessageType.TEXT, message.messageType)
        assertNull(parseChatMessagePreview(json("""{"id":"m"}""")).senderName)
    }

    @Test fun `last_activity_at orders the room when sent`() {
        val room = parseChatRoom(
            json("""{"id":"r","updated_at":"2026-01-05T00:00:00Z","last_activity_at":"2026-01-04T00:00:00Z","last_message":{"created_at":"2026-01-06T00:00:00Z"}}"""),
        )
        assertEquals(Instant.parse("2026-01-04T00:00:00Z"), room.sortKey)
    }

    @Test fun `the page reads its rooms and counts`() {
        val page = parseChatRoomsPage(json("""{"rooms":[{"id":"a"},{"id":"b"}],"skip":0,"limit":2,"total":5}"""))
        assertEquals(listOf("a", "b"), page.rooms.map { it.id })
        assertTrue(page.hasMore)
    }
}
