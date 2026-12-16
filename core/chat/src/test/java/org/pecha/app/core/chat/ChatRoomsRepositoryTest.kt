package org.pecha.app.core.chat

import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule
import org.pecha.app.core.realtime.FakeRealtimeSession
import org.pecha.app.core.realtime.FakeRealtimeSignals
import org.pecha.app.core.realtime.LiveSignals
import org.pecha.app.core.realtime.SignalFields
import org.pecha.app.core.realtime.SignalPaths

class ChatRoomsRepositoryTest {
    private val remote = FakeChatRoomsRemote()
    private val dao = FakeScreenCacheDao()
    private val signals = FakeRealtimeSignals()
    private var userId: String? = "u1"

    private fun TestScope.repository() =
        ChatRoomsRepository(remote, ScreenCacheStore(dao, backgroundScope), LiveSignals(signals, FakeRealtimeSession(signedIn = true)), currentUserId = { userId })

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    private val key = "v1:u:u1::chat_rooms"

    @Test fun `a guest has no rooms and the server is not asked`() = runTest {
        userId = null
        val repository = repository()
        assertTrue((repository.watchRooms().first() as Outcome.Error).failure is AuthenticationFailure)
        assertTrue((repository.refreshRooms() as Outcome.Error).failure is AuthenticationFailure)
        assertTrue((repository.rooms(skip = 20, limit = 20) as Outcome.Error).failure is AuthenticationFailure)
        assertTrue(remote.calls.isEmpty())
    }

    @Test fun `a burst of changes across listed rooms costs one refetch`() = runTest {
        remote.onRooms = { _, _ -> json("""{"rooms":[{"id":"r1","space_id":"g"},{"id":"r2","space_id":"g"}],"total":2}""") }
        val job = launch { repository().watchRooms().collect {} }
        runCurrent()
        assertEquals(1, remote.calls.size)
        // Baselines, then one change in each room.
        signals.emit(SignalPaths.chatRoom("r1"), mapOf(SignalFields.MESSAGES_CHANGED_AT to Instant.ofEpochSecond(1)))
        signals.emit(SignalPaths.chatRoom("r2"), mapOf(SignalFields.PRAYERS_CHANGED_AT to Instant.ofEpochSecond(1)))
        runCurrent()
        signals.emit(SignalPaths.chatRoom("r1"), mapOf(SignalFields.MESSAGES_CHANGED_AT to Instant.ofEpochSecond(2)))
        signals.emit(SignalPaths.chatRoom("r2"), mapOf(SignalFields.PRAYERS_CHANGED_AT to Instant.ofEpochSecond(2)))
        runCurrent()
        assertEquals(1, remote.calls.size)
        advanceTimeBy(600)
        runCurrent()
        assertEquals(listOf("rooms 0 20", "rooms 0 20"), remote.calls)
        job.cancel()
    }

    @Test fun `only listed rooms are listened to`() = runTest {
        remote.onRooms = { _, _ -> json("""{"rooms":[{"id":"r1","space_id":"g"}],"total":1}""") }
        val job = launch { repository().watchRooms().collect {} }
        runCurrent()
        assertEquals(1, signals.listeners(SignalPaths.chatRoom("r1")))
        assertEquals(1, signals.totalListeners)
        job.cancel()
        runCurrent()
        assertEquals(0, signals.totalListeners)
    }

    @Test fun `marking a room read clears its stored badge at once`() = runTest {
        dao.put(key, """{"rooms":[{"id":"r1","space_id":"g","unread":{"TEXT":3,"PRAYER":1}},{"id":"r2","space_id":"g","unread":{"TEXT":1,"PRAYER":0}}],"total":2}""")
        val repository = repository()
        assertTrue(repository.markRead("r1", ChatMessageType.TEXT) is Outcome.Success)
        val rooms = repository.firstPage()!!.read()!!.rooms
        assertEquals(listOf(0 to 1, 1 to 0), rooms.map { it.unreadChat to it.unreadPrayer })
        assertEquals(listOf("markRead r1 TEXT"), remote.calls)
        assertTrue(repository.hasStoredUnreadChat())
        repository.markRead("r2")
        assertFalse(repository.hasStoredUnreadChat())
    }

    @Test fun `a refresh that lands while marking read is not overwritten by the older page`() = runTest {
        dao.put(key, """{"rooms":[{"id":"r1","space_id":"g","unread":{"TEXT":3,"PRAYER":0}}],"total":1}""")
        val repository = repository()
        val newer = """{"rooms":[{"id":"r2","space_id":"g"},{"id":"r1","space_id":"g","unread":{"TEXT":4,"PRAYER":0}}],"total":2}"""
        val store = repository.firstPage()!!.store
        var slipped = false
        // The first read of the page lets a refresh's save start before mark-read writes.
        dao.afterRead = { k ->
            if (k == key && !slipped) {
                slipped = true
                launch(UnconfinedTestDispatcher(testScheduler)) { store.save(key, newer) }
            }
        }
        repository.markRead("r1", ChatMessageType.TEXT)
        runCurrent()
        assertEquals(listOf("r2", "r1"), repository.firstPage()!!.read()!!.rooms.map { it.id })
    }

    @Test fun `a v1 stored count clears too, and a failed mark leaves it`() = runTest {
        dao.put(key, """{"rooms":[{"id":"r1","group_id":"g","unread_count":2}],"total":1}""")
        val repository = repository()
        remote.onMarkRead = { _, _ -> throw ServerException("down") }
        assertTrue(repository.markRead("r1") is Outcome.Error)
        assertEquals(2, repository.firstPage()!!.read()!!.rooms.single().unreadChat)
        remote.onMarkRead = { _, _ -> }
        repository.markRead("r1", ChatMessageType.TEXT)
        assertEquals(0, repository.firstPage()!!.read()!!.rooms.single().unreadChat)
    }

    @Test fun `the API asks v2 for rooms and marks one type read`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val client = OkHttpClient.Builder().addInterceptor(ErrorInterceptor()).build()
            val api = NetworkModule.retrofit(server.url("/api/v2/").toString(), client, Json { ignoreUnknownKeys = true }).create(ChatRoomsApi::class.java)
            val remote = ApiChatRoomsRemote(api)
            server.enqueue(MockResponse.Builder().body("""{"rooms":[],"total":0}""").build())
            server.enqueue(MockResponse.Builder().code(204).build())
            server.enqueue(MockResponse.Builder().code(204).build())
            remote.rooms(skip = 0, limit = 20)
            remote.markRead("r1", ChatMessageType.PRAYER)
            remote.markRead("r1")
            server.takeRequest().let {
                assertEquals("/api/v2/chat/rooms", it.url.encodedPath)
                assertEquals("skip=0&limit=20", it.url.encodedQuery)
            }
            server.takeRequest().let {
                assertEquals("POST", it.method)
                assertEquals("/api/v2/chat/rooms/r1/read", it.url.encodedPath)
                assertEquals("PRAYER", it.url.queryParameter("message_type"))
            }
            assertEquals(null, server.takeRequest().url.encodedQuery)
        } finally {
            server.close()
        }
    }
}
