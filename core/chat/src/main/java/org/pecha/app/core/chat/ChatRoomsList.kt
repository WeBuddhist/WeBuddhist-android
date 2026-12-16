package org.pecha.app.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.string

/*
 * Which rooms the Chats list shows, in what order, what is unread, and
 * clearing a room once it was read. Ported from Flutter
 * `group_chat/presentation/utils/chat_rooms_list.dart` (WeBuddhist-app
 * d3a07e671): pure rules the chat list, the bottom bar's badge and the
 * space screen's dots all share.
 */

/**
 * Whether [room] is a direct chat between two people: no space or event,
 * and it names the other person, whose id a reply is sent to. Decided by
 * what the room carries, since the spec types `kind` as a bare string.
 */
fun isDirectChatRoom(room: ChatRoom) = room.groupId.isNullOrEmpty() && room.eventId.isNullOrEmpty() && !room.otherUserId.isNullOrEmpty()

/** The name to show: a direct room is named after the other person when the server says who that is. */
fun chatRoomTitle(room: ChatRoom): String {
    if (isDirectChatRoom(room)) room.otherUserName?.trim()?.ifEmpty { null }?.let { return it }
    return room.name
}

/**
 * The rooms the Chats list shows, most recently active first: space rooms
 * and direct chats. Event rooms hold an event's prayer requests and open
 * from the event, so they are left out; a room with no id cannot be opened.
 * Sorted here because the endpoint documents no order; ties break by id so
 * rooms do not swap between refreshes.
 */
fun chatListRooms(rooms: List<ChatRoom>): List<ChatRoom> = rooms
    .filter { it.id.isNotEmpty() && (!it.groupId.isNullOrEmpty() || isDirectChatRoom(it)) }
    .sortedWith(compareByDescending<ChatRoom> { it.sortKey }.thenBy { it.id })

/** Whether any listed room has unread chat. */
fun hasUnreadChatRooms(rooms: List<ChatRoom>) = chatListRooms(rooms).any { it.isUnread }

/** What is unread in a space's room, which holds its chat and its prayer requests: each a dot on its own button, never a count. */
data class SpaceUnread(val chat: Boolean = false, val prayer: Boolean = false) {
    val any get() = chat || prayer
}

fun spaceUnreadOf(room: ChatRoom) = SpaceUnread(chat = room.unreadChat > 0, prayer = room.unreadPrayer > 0)

/** Unread spaces among [rooms], by space id. Only loaded rooms count, so a space past the first page shows no dot. */
fun unreadSpaces(rooms: List<ChatRoom>): Map<String, SpaceUnread> = buildMap {
    for (room in chatListRooms(rooms)) {
        val groupId = room.groupId.orEmpty()
        val unread = spaceUnreadOf(room)
        if (groupId.isNotEmpty() && unread.any) put(groupId, unread)
    }
}

/** [rooms] with [roomId]'s [messageType] read (`TEXT` or `PRAYER`), or every type when null; [rooms] itself when nothing changes. */
fun roomsWithRoomRead(rooms: List<ChatRoom>, roomId: String, messageType: String? = null): List<ChatRoom> {
    val chat = messageType == null || messageType == ChatMessageType.TEXT
    val prayer = messageType == null || messageType == ChatMessageType.PRAYER
    fun clears(room: ChatRoom) = room.id == roomId && ((chat && room.unreadChat > 0) || (prayer && room.unreadPrayer > 0))
    if (rooms.none(::clears)) return rooms
    return rooms.map { if (clears(it)) it.withUnread(chat = if (chat) 0 else it.unreadChat, prayer = if (prayer) 0 else it.unreadPrayer) else it }
}

/**
 * The stored rooms page [raw] with [roomId]'s [messageType] read, keeping
 * every other field as the server sent it; null when nothing changes or
 * [raw] is not a rooms page.
 */
internal fun clearUnread(raw: String, roomId: String, messageType: String?): String? {
    val page = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
    val rooms = page["rooms"] as? JsonArray ?: return null
    val chat = messageType == null || messageType == ChatMessageType.TEXT
    val prayer = messageType == null || messageType == ChatMessageType.PRAYER
    var changed = false
    val updated = rooms.map { element ->
        val room = element as? JsonObject
        if (room == null || room.string("id") != roomId) return@map element
        val fields = room.toMutableMap()
        val unread = room.obj("unread")
        if (unread != null) {
            val counts = unread.toMutableMap()
            if (chat && (unread.int(ChatMessageType.TEXT) ?: 0) > 0) counts[ChatMessageType.TEXT] = JsonPrimitive(0)
            if (prayer && (unread.int(ChatMessageType.PRAYER) ?: 0) > 0) counts[ChatMessageType.PRAYER] = JsonPrimitive(0)
            if (counts != unread) fields["unread"] = JsonObject(counts)
        } else if (chat && (room.int("unread_count") ?: 0) > 0) {
            fields["unread_count"] = JsonPrimitive(0)
        }
        if (fields != room) changed = true
        JsonObject(fields)
    }
    if (!changed) return null
    return JsonObject(page + ("rooms" to JsonArray(updated))).toString()
}
