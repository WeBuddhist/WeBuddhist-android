package org.pecha.app.core.chat

import kotlinx.serialization.json.JsonObject

/** A [ChatRoomsRemote] the test scripts; calls are recorded in [calls] before they answer. Throw from a function to fail it. */
class FakeChatRoomsRemote : ChatRoomsRemote {
    val calls = mutableListOf<String>()

    var onRooms: (skip: Int, limit: Int) -> JsonObject = { _, _ -> JsonObject(emptyMap()) }
    var onMarkRead: (roomId: String, messageType: String?) -> Unit = { _, _ -> }

    override suspend fun rooms(skip: Int, limit: Int): JsonObject {
        calls += "rooms $skip $limit"
        return onRooms(skip, limit)
    }

    override suspend fun markRead(roomId: String, messageType: String?) {
        calls += "markRead $roomId $messageType"
        onMarkRead(roomId, messageType)
    }
}
