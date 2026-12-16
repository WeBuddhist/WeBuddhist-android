package org.pecha.app.core.chat

import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.network.RequestFlags
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/** v2, on `@ApiV2`: each room says what is unread per type. As Flutter's `GroupChatRemoteDatasource` calls it. */
interface ChatRoomsApi {
    @GET("chat/rooms")
    suspend fun rooms(@Query("skip") skip: Int, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonObject

    /** Marks [messageType] read (`TEXT` the chat, `PRAYER` the prayer requests), or every type when null. 204. */
    @POST("chat/rooms/{roomId}/read")
    suspend fun markRead(@Path("roomId") roomId: String, @Query("message_type") messageType: String?)
}

/** What [ChatRoomsRepository] needs from the backend. Fakes implement it in tests. */
interface ChatRoomsRemote {
    /** The page as served, for the screen cache. */
    suspend fun rooms(skip: Int, limit: Int): JsonObject

    suspend fun markRead(roomId: String, messageType: String? = null)
}

class ApiChatRoomsRemote(private val api: ChatRoomsApi) : ChatRoomsRemote {
    override suspend fun rooms(skip: Int, limit: Int) = api.rooms(skip, limit, RequestFlags(noCache = true))

    override suspend fun markRead(roomId: String, messageType: String?) = api.markRead(roomId, messageType)
}
