package org.pecha.app.core.practice

import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.error.AppException
import org.pecha.app.core.error.ValidationException
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule

/** Paths, queries and bodies as the server sees them, and Flutter's datasource special cases. */
class PracticeRemoteTest {
    private val server = MockWebServer()
    private lateinit var routine: RoutineRemote
    private lateinit var bookmarks: BookmarksRemote

    @Before
    fun start() {
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(ErrorInterceptor()).build()
        val v1 = NetworkModule.retrofit(server.url("/api/v1/").toString(), client, Json { ignoreUnknownKeys = true }).create(PracticeV1Api::class.java)
        routine = ApiRoutineRemote(v1)
        bookmarks = ApiBookmarksRemote(v1)
    }

    @After fun stop() = server.close()

    private fun reply(body: String = "{}", code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun RecordedRequest.query(name: String) = url.queryParameter(name)

    private fun RecordedRequest.json() = Json.parseToJsonElement(body!!.utf8()).jsonObject

    private suspend fun expectFailure(block: suspend () -> Unit): AppException {
        try {
            block()
        } catch (e: AppException) {
            return e
        }
        fail("expected a failure")
        error("unreachable")
    }

    // Routine

    @Test
    fun `reads the routine with its language and page`() = runTest {
        reply("""{"id":"r-1","time_blocks":[],"skip":0,"limit":20,"total":0}""")

        val json = routine.userRoutine("bo")

        val request = server.takeRequest()
        assertEquals("/api/v1/users/me/routine", request.url.encodedPath)
        assertEquals("bo", request.query("language"))
        assertEquals("0", request.query("skip"))
        assertEquals("20", request.query("limit"))
        assertEquals("r-1", RoutineResponse.fromJson(json!!)?.id)
    }

    @Test
    fun `no routine yet is null, from a 404 or the 400 the backend sends`() = runTest {
        reply("""{"detail":"Not found"}""", 404)
        assertNull(routine.userRoutine("en"))

        reply("""{"detail":{"error":"BAD_REQUEST","message":"No routine found for user"}}""", 400)
        assertNull(routine.userRoutine("en"))
    }

    @Test
    fun `another 400 is still a failure`() = runTest {
        reply("""{"detail":"Invalid language"}""", 400)

        assertTrue(expectFailure { routine.userRoutine("xx") } is ValidationException)
    }

    @Test
    fun `creates the routine and a block with the block's body`() = runTest {
        val block = routineBlockToRequest(
            RoutineBlock(time = LocalTime.of(6, 30), items = listOf(RoutineItem("plan-1", "Lojong", RoutineItemType.PLAN))),
        )
        reply("""{"id":"r-1","time_blocks":[]}""")
        reply("""{"id":"tb-2","time":"06:30","time_int":630,"notification_enabled":true,"sessions":[]}""")

        routine.createRoutine(block)
        routine.createTimeBlock("r-1", block)

        val create = server.takeRequest()
        assertEquals("POST", create.method)
        assertEquals("/api/v1/routines", create.url.encodedPath)
        assertEquals(block.toJson(), create.json())
        val add = server.takeRequest()
        assertEquals("/api/v1/routines/r-1/time-blocks", add.url.encodedPath)
        assertEquals(block.toJson(), add.json())
    }

    @Test
    fun `updates and deletes a block by its ids`() = runTest {
        val block = routineBlockToRequest(RoutineBlock(time = LocalTime.of(20, 0)))
        reply("""{"id":"tb-1","time":"20:00","time_int":2000,"notification_enabled":true,"sessions":[]}""")
        reply(code = 204, body = "")

        routine.updateTimeBlock("r-1", "tb-1", block)
        routine.deleteTimeBlock("r-1", "tb-1")

        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/api/v1/routines/r-1/time-blocks/tb-1", put.url.encodedPath)
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/api/v1/routines/r-1/time-blocks/tb-1", delete.url.encodedPath)
    }

    @Test
    fun `a block at a taken time is a conflict`() = runTest {
        reply("""{"detail":{"error":"CONFLICT","message":"Time block with this time already exists"}}""", 409)

        val e = expectFailure { routine.createTimeBlock("r-1", routineBlockToRequest(RoutineBlock(time = LocalTime.of(6, 0)))) }

        assertEquals(409, (e as ValidationException).statusCode)
    }

    // Bookmarks

    private fun row(i: Int) = """{"id":"b-$i","type":"TIMER","source_id":"t-$i","created_at":"2026-09-01T08:00:00Z"}"""

    private fun page(from: Int, count: Int, total: Int) =
        """{"bookmarks":[${(from until from + count).joinToString(",") { row(it) }}],"total":$total,"skip":$from,"limit":50}"""

    @Test
    fun `reads every page of bookmarks in the content language`() = runTest {
        reply(page(0, 50, 70))
        reply(page(50, 20, 70))

        val rows = bookmarks.bookmarks("bo")

        assertEquals(70, rows.size)
        val first = server.takeRequest()
        assertEquals("/api/v1/users/me/bookmarks", first.url.encodedPath)
        assertEquals("0" to "50", first.query("skip") to first.query("limit"))
        assertEquals("bo", first.query("language"))
        assertEquals("50", server.takeRequest().query("skip"))
    }

    @Test
    fun `stops at the reported total and leaves out an empty language`() = runTest {
        reply(page(0, 50, 50))

        assertEquals(50, bookmarks.bookmarks("").size)
        assertNull(server.takeRequest().query("language"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `bookmarks with its type, source and name`() = runTest {
        reply(code = 201, body = row(1))

        bookmarks.create(BookmarkType.RECITATION_COLLECTION, "collection-1", "Daily chants")

        assertEquals(
            Json.parseToJsonElement("""{"type":"RECITATION_COLLECTION","source_id":"collection-1","name":"Daily chants"}"""),
            server.takeRequest().json(),
        )
    }

    @Test
    fun `an empty name is left out`() = runTest {
        reply(code = 201, body = row(1))

        bookmarks.create(BookmarkType.TIMER, "t-1", "")

        assertEquals(Json.parseToJsonElement("""{"type":"TIMER","source_id":"t-1"}"""), server.takeRequest().json())
    }

    @Test
    fun `already bookmarked counts as saved, another refusal does not`() = runTest {
        reply("""{"detail":"Bookmark already exists"}""", 409)
        bookmarks.create(BookmarkType.TEXT, "text-1")

        reply("""{"detail":"Invalid source"}""", 400)
        assertTrue(expectFailure { bookmarks.create(BookmarkType.TEXT, "text-1") } is ValidationException)
    }

    @Test
    fun `checks a bookmark by source and type, and deletes by id`() = runTest {
        reply("""{"exists":true,"id":"b-9"}""")
        reply(code = 204, body = "")

        val result = bookmarks.exists("seg-1", BookmarkType.VERSE)
        bookmarks.delete("b-9")

        assertEquals(BookmarkExistsResult(true, "b-9"), result)
        val check = server.takeRequest()
        assertEquals("/api/v1/users/me/bookmarks/exists", check.url.encodedPath)
        assertEquals("seg-1" to "VERSE", check.query("source_id") to check.query("type"))
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/api/v1/users/me/bookmarks/b-9", delete.url.encodedPath)
    }

    @Test
    fun `routine info is read, and no routine yet is null`() = runTest {
        reply("""{"series_count":2,"recitation_count":3}""")
        assertEquals("""{"series_count":2,"recitation_count":3}""", routine.routineInfo().toString())
        assertEquals("/api/v1/users/me/routine/info", server.takeRequest().url.encodedPath)

        reply("""{"detail":{"error":"BAD_REQUEST","message":"No routine found for user"}}""", 400)
        assertNull(routine.routineInfo())
    }
}
