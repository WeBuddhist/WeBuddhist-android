package org.pecha.app.core.chat

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.outcome
import org.pecha.app.core.realtime.LiveSignals
import org.pecha.app.core.realtime.SignalFields
import org.pecha.app.core.realtime.SignalPaths

/**
 * The caller's chat rooms and what is unread in each. Ported from Flutter's
 * `listRooms` / `markRoomRead`, `GroupChatFirstPages.rooms` and
 * `chatRoomsSignalsProvider` (WeBuddhist-app d3a07e671).
 *
 * Chat needs an account: for a guest every call answers "Not
 * authenticated" without asking the server.
 */
class ChatRoomsRepository(
    private val remote: ChatRoomsRemote,
    private val store: ScreenCacheStore,
    private val live: LiveSignals,
    private val currentUserId: () -> String?,
) {
    /** The first page, stored per account. Null for a guest. */
    fun firstPage(): CachedResource<ChatRoomsPage>? {
        val userId = currentUserId()?.ifEmpty { null } ?: return null
        return CachedResource(
            store = store,
            key = ScreenCacheKey.user("chat_rooms", userId, ""),
            fetchJson = { remote.rooms(skip = 0, limit = FIRST_PAGE_LIMIT) },
            fromJson = { parseChatRoomsPage(it.jsonObject) },
            failureMessage = "Failed to load chat rooms",
        )
    }

    /**
     * The rooms' first page: the stored copy, then the network's, fetched
     * again when any listed room's chat or prayer requests move (its
     * `chat_rooms/{id}` signal). A burst across rooms costs one refetch,
     * [COALESCE_MILLIS] after the first change. Up to [MAX_WATCHED_ROOMS]
     * rooms are listened to, and none while Firebase is signed out.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun watchRooms(): Flow<Outcome<ChatRoomsPage>> {
        val rooms = firstPage() ?: return flowOf(Outcome.Error(NOT_SIGNED_IN))
        return channelFlow {
            val listed = MutableStateFlow<List<String>>(emptyList())
            val pending = Channel<Unit>(Channel.CONFLATED)
            launch {
                listed
                    .flatMapLatest { ids ->
                        if (ids.isEmpty()) {
                            emptyFlow()
                        } else {
                            merge(*ids.take(MAX_WATCHED_ROOMS).map { live.changes(SignalPaths.chatRoom(it), ROOM_FIELDS) }.toTypedArray())
                        }
                    }
                    .collect { pending.trySend(Unit) }
            }
            launch {
                for (change in pending) {
                    delay(COALESCE_MILLIS)
                    pending.tryReceive()
                    rooms.refresh()
                }
            }
            rooms.watch().collect { result ->
                if (result is Outcome.Success) listed.value = result.value.rooms.map { it.id }.sorted()
                send(result)
            }
        }
    }

    suspend fun refreshRooms(): Outcome<ChatRoomsPage> = firstPage()?.refresh() ?: Outcome.Error(NOT_SIGNED_IN)

    /** Any page from the network. */
    suspend fun rooms(skip: Int, limit: Int): Outcome<ChatRoomsPage> {
        if (currentUserId().isNullOrEmpty()) return Outcome.Error(NOT_SIGNED_IN)
        return outcome("Failed to load chat rooms") { parseChatRoomsPage(remote.rooms(skip, limit)) }
    }

    /**
     * Marks [messageType] read in [roomId] ([ChatMessageType.TEXT] the chat,
     * [ChatMessageType.PRAYER] the prayer requests), or everything when null.
     * The stored list is updated at once, so its badge clears before the
     * next fetch.
     */
    suspend fun markRead(roomId: String, messageType: String? = null): Outcome<Unit> {
        val result = outcome("Failed to mark room read") { remote.markRead(roomId, messageType) }
        if (result is Outcome.Success) clearStoredUnread(roomId, messageType)
        return result
    }

    /** Whether any stored room has unread chat: the Chats tab's dot before the list is opened. */
    suspend fun hasStoredUnreadChat(): Boolean = firstPage()?.read()?.rooms?.any { it.isUnread } == true

    private suspend fun clearStoredUnread(roomId: String, messageType: String?) {
        val resource = firstPage() ?: return
        // In one step, so a refresh that lands meanwhile is not overwritten by the older page.
        resource.store.update(resource.key) { clearUnread(it, roomId, messageType) }
    }

    companion object {
        /** The size of the stored first page; ask for later pages from `skip = page size`. */
        const val FIRST_PAGE_LIMIT = 20
        private const val MAX_WATCHED_ROOMS = 100
        private const val COALESCE_MILLIS = 500L
        private val ROOM_FIELDS = setOf(SignalFields.MESSAGES_CHANGED_AT, SignalFields.PRAYERS_CHANGED_AT)
        private val NOT_SIGNED_IN = AuthenticationFailure("Not authenticated")
    }
}
