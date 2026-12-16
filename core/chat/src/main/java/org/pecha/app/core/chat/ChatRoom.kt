package org.pecha.app.core.chat

import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.pecha.app.core.json.parseApiInstant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * A chat room as the rooms list shows it. Ported from Flutter
 * `group_chat/data/models/chat_room_dto.dart`, the preview fields of
 * `chat_message_dto.dart` and `chat_visible_name.dart` (WeBuddhist-app
 * d3a07e671); checked against v2 `ChatRoomV2` and `ChatMessageDTO`. The
 * room's `mantra` belongs to the room screen and is not read here.
 */

/** Message types, as `unread` and `message_type` name them. */
object ChatMessageType {
    /** Chat: the Chats list's badge. */
    const val TEXT = "TEXT"

    /** Prayer requests. */
    const val PRAYER = "PRAYER"
}

/** One attachment of the last message, enough to say "Photo" or "Video" in the preview. */
data class ChatMessageMediaPreview(val id: String, val mediaType: String, val thumbnailUrl: String? = null)

/** The room's newest chat message the caller can see: never a prayer request. */
data class ChatMessagePreview(
    val id: String,
    val senderId: String,
    val senderEmail: String,
    /** The sender's display name, else the name the backend built; null with neither. */
    val senderName: String?,
    val body: String,
    val createdAt: Instant?,
    val deletedAt: Instant? = null,
    val media: List<ChatMessageMediaPreview> = emptyList(),
    val messageType: String = ChatMessageType.TEXT,
)

data class ChatRoom(
    val id: String,
    val createdBy: String,
    /** The space of a space room (`space_id`, v1 `group_id`). */
    val groupId: String? = null,
    /** Set on an `EVENT` room, in place of [groupId]. */
    val eventId: String? = null,
    val senderId: String? = null,
    val receiverId: String? = null,
    val kind: String,
    val name: String,
    val imgUrl: String? = null,
    val memberCount: Int = 0,
    /** Moves on each new chat message and on a rename or new picture; prayer requests leave it alone. */
    val updatedAt: Instant? = null,
    /** When the room's chat last changed; the spec says to date and sort the Chats list by it. */
    val lastActivityAt: Instant? = null,
    val lastMessage: ChatMessagePreview? = null,
    /** Unread chat messages (`TEXT`). */
    val unreadChat: Int = 0,
    /** Unread prayer requests (`PRAYER`). */
    val unreadPrayer: Int = 0,
    val otherUserId: String? = null,
    val otherUserEmail: String? = null,
    /** The other person's display name, else their name, in a direct chat. */
    val otherUserName: String? = null,
    val otherUserAvatarUrl: String? = null,
    /** The direct chat with the WeBuddhist Team (Help & contact). Not in the spec yet; absent is false. */
    val isOfficial: Boolean = false,
) {
    /** Everything unread, chat and prayer requests together. */
    val unreadCount get() = unreadChat + unreadPrayer

    /**
     * Whether the room has unread chat: the Chats list's badge and dot.
     * Prayer requests are left out, because opening the chat marks only the
     * chat read, so a prayer count there would never clear.
     */
    val isUnread get() = unreadChat > 0

    /**
     * When the room last changed, for ordering: `last_activity_at` when
     * sent; else, as Flutter does, the last message when it is newer than
     * `updated_at`, which also moves on room edits.
     */
    val sortKey: Instant
        get() {
            lastActivityAt?.let { return it }
            val updated = updatedAt ?: Instant.EPOCH
            val sent = lastMessage?.createdAt ?: return updated
            return if (sent.isAfter(updated)) sent else updated
        }

    fun withUnread(chat: Int = unreadChat, prayer: Int = unreadPrayer) = copy(unreadChat = chat, unreadPrayer = prayer)
}

data class ChatRoomsPage(val rooms: List<ChatRoom>, val skip: Int, val limit: Int, val total: Int) {
    val hasMore get() = skip + rooms.size < total
}

/**
 * A room from v2 (`unread: {TEXT, PRAYER}`, `space_id`) or v1
 * (`unread_count`, `group_id`) alike; v1's one count stands for the chat.
 */
fun parseChatRoom(json: JsonObject): ChatRoom {
    val byType = json.obj("unread")
    return ChatRoom(
        id = json.string("id").orEmpty(),
        createdBy = json.string("created_by").orEmpty(),
        groupId = json.string("space_id") ?: json.string("group_id"),
        eventId = json.string("event_id"),
        senderId = json.string("sender_id"),
        receiverId = json.string("receiver_id"),
        kind = json.string("kind").orEmpty(),
        name = json.string("name").orEmpty(),
        imgUrl = json.string("img_url"),
        memberCount = json.int("member_count") ?: 0,
        updatedAt = json.chatInstant("updated_at"),
        lastActivityAt = json.chatInstant("last_activity_at"),
        lastMessage = json.obj("last_message")?.let(::parseChatMessagePreview),
        unreadChat = if (byType != null) byType.int(ChatMessageType.TEXT) ?: 0 else json.int("unread_count") ?: 0,
        unreadPrayer = byType?.int(ChatMessageType.PRAYER) ?: 0,
        // Some rooms send the id as a number.
        otherUserId = (json["other_user_id"] as? JsonPrimitive)?.contentOrNull,
        otherUserEmail = json.string("other_user_email"),
        otherUserName = chatVisibleName(json.string("other_user_display_name"), json.string("other_user_name")),
        otherUserAvatarUrl = json.string("other_user_avatar_url"),
        // Only a JSON true counts; "yes" or "true" as text do not.
        isOfficial = (json["is_official"] as? JsonPrimitive)?.let { !it.isString && it.content == "true" } == true,
    )
}

fun parseChatMessagePreview(json: JsonObject) = ChatMessagePreview(
    id = json.string("id").orEmpty(),
    senderId = json.string("sender_id").orEmpty(),
    senderEmail = json.string("sender_email").orEmpty(),
    senderName = chatVisibleName(json.string("sender_display_name"), json.string("sender_name")),
    body = json.string("body").orEmpty(),
    createdAt = json.chatInstant("created_at"),
    deletedAt = json.chatInstant("deleted_at"),
    media = json.objects("media").map {
        ChatMessageMediaPreview(id = it.string("id").orEmpty(), mediaType = it.string("media_type").orEmpty(), thumbnailUrl = it.string("thumbnail_url"))
    },
    messageType = json.string("message_type") ?: ChatMessageType.TEXT,
)

/** `{rooms, skip, limit, total}`. */
fun parseChatRoomsPage(json: JsonObject): ChatRoomsPage =
    ChatRoomsPage(json.objects("rooms").map(::parseChatRoom), json.int("skip") ?: 0, json.int("limit") ?: 0, json.int("total") ?: 0)

/**
 * The name to show for a person in a chat payload: the display name they
 * picked in Edit profile, trimmed, then the name the backend builds from
 * their first and last name. Null when there is neither.
 */
fun chatVisibleName(displayName: String?, name: String?): String? = displayName?.trim()?.ifEmpty { null } ?: name

/** Chat times without a zone are UTC (Flutter `parseChatTimestamp` appends `Z`), unlike the API's other dates. */
private fun JsonObject.chatInstant(key: String): Instant? = string(key)?.let { parseApiInstant(it, ZoneOffset.UTC) }
