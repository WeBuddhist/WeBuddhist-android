package org.pecha.app.core.practice

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule

/** Ported from Flutter `my_recitation_collections_list_test.dart` (WeBuddhist-app d3a07e671): routes, queries and bodies on v2. */
class ChantBooksRemoteTest {
    private val server = MockWebServer()
    private lateinit var remote: ChantBooksRemote

    @Before
    fun start() {
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(ErrorInterceptor()).build()
        val api = NetworkModule.retrofit(server.url("/api/v2/").toString(), client, Json { ignoreUnknownKeys = true }).create(ChantBooksApi::class.java)
        remote = ApiChantBooksRemote(api)
    }

    @After fun stop() = server.close()

    private fun reply(body: String = "{}", code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun RecordedRequest.json() = Json.parseToJsonElement(body!!.utf8()).jsonObject

    private fun RecordedRequest.queries(): Map<String, String?> = url.queryParameterNames.associateWith { url.queryParameter(it) }

    private fun RecordedRequest.route() = method to url.encodedPath

    private val emptyPage = """{"collections":[],"skip":0,"limit":20,"total":0}"""

    @Test
    fun `lists the user's own books`() = runTest {
        reply("""{"collections":[{"id":"c1","name":"the","item_count":1}],"skip":0,"limit":20,"total":1}""")

        val page = remote.list(skip = 0, limit = 20)

        val request = server.takeRequest()
        assertEquals("/api/v2/chant-collections", request.url.encodedPath)
        assertEquals(mapOf("owner_type" to "user", "owner_id" to "me", "skip" to "0", "limit" to "20"), request.queries())
        assertEquals("c1", page.collections.single().id)
    }

    @Test
    fun `adds imports and search, and caps the limit at 50`() = runTest {
        reply(emptyPage)

        remote.list(skip = 50, limit = 200, scope = RecitationCollectionScope.WITH_IMPORTS, search = " refuge ")

        assertEquals(
            mapOf("owner_type" to "user", "owner_id" to "me", "skip" to "50", "limit" to "50", "include" to "imports", "search" to "refuge"),
            server.takeRequest().queries(),
        )
    }

    @Test
    fun `creating sends owner_type user`() = runTest {
        reply("""{"id":"c1","name":"Refuge"}""")

        remote.create("Refuge", "")

        val request = server.takeRequest()
        assertEquals("POST" to "/api/v2/chant-collections", request.route())
        assertEquals(json("""{"owner_type":"user","name":"Refuge","img_url":""}"""), request.json())
    }

    @Test
    fun `creating for a space sends owner_type space`() = runTest {
        reply("""{"id":"c1","name":"Refuge","group_id":"s1","status":"DRAFT"}""")

        val book = remote.create("Refuge", "", ChantBookOwner.Space("s1"))

        assertEquals(json("""{"owner_type":"space","owner_id":"s1","name":"Refuge","img_url":""}"""), server.takeRequest().json())
        assertEquals(ChantBookStatus.DRAFT, book.status)
    }

    @Test
    fun `a space's list and detail ask for the admin view`() = runTest {
        reply(emptyPage)
        remote.list(owner = ChantBookOwner.Space("s1"))
        assertEquals(
            mapOf("owner_type" to "space", "owner_id" to "s1", "view" to "manage", "skip" to "0", "limit" to "20"),
            server.takeRequest().queries(),
        )

        reply()
        remote.detailJson("c1", manage = true)
        val detail = server.takeRequest()
        assertEquals("/api/v2/chant-collections/c1", detail.url.encodedPath)
        assertEquals(mapOf("view" to "manage"), detail.queries())

        reply()
        remote.detailJson("c1")
        assertTrue(server.takeRequest().queries().isEmpty())
    }

    @Test
    fun `status, reorder and audio send their bodies`() = runTest {
        reply("""{"id":"c1","name":"Refuge"}""")
        remote.update("c1", UpdateCollectionRequest(status = ChantBookStatus.PRIVATE))
        assertEquals(json("""{"status":"PRIVATE"}"""), server.takeRequest().json())

        val detail = """{"id":"c1","group_id":"s1","name":"R","items":[]}"""
        reply(detail)
        remote.reorderItems("c1", listOf("i2", "i1"))
        val order = server.takeRequest()
        assertEquals("PUT" to "/api/v2/chant-collections/c1/items/order", order.route())
        assertEquals(json("""{"item_ids":["i2","i1"]}"""), order.json())

        reply(detail)
        remote.setItemAudio("c1", "i1", listOf("a2", "a1"))
        val audio = server.takeRequest()
        assertEquals("PUT" to "/api/v2/chant-collections/c1/items/i1/audio", audio.route())
        assertEquals(json("""{"asset_ids":["a2","a1"]}"""), audio.json())
    }

    @Test
    fun `every chant book call goes to its v2 route`() = runTest {
        val routes = mutableListOf<Pair<String, String>>()
        suspend fun route(body: String = "{}", code: Int = 200, call: suspend () -> Unit) {
            reply(body, code)
            call()
            routes += server.takeRequest().route()
        }

        route { remote.detailJson("c1") }
        route("""{"id":"c1","name":"New"}""") { remote.update("c1", UpdateCollectionRequest(name = "New")) }
        route(code = 204, body = "") { remote.delete("c1") }
        route("""{"collection_id":"c1","added_count":1,"items":[]}""") { remote.addItems("c1", listOf("t1")) }
        route("""{"id":"i1","text_id":"t1"}""") { remote.updateItemDisplayOrder("c1", "i1", 2.5) }
        route(code = 204, body = "") { remote.deleteItem("c1", "i1") }
        route("""{"completed_chant_ids":[],"date":"2026-11-29"}""") { remote.todayCompletions("c1") }
        route { remote.complete("c1", "i1") }
        route("""{"collection_id":"c1","day_count":3}""") { remote.completionDaysJson("c1") }

        val base = "/api/v2/chant-collections/c1"
        assertEquals(
            listOf(
                "GET" to base,
                "PATCH" to base,
                "DELETE" to base,
                "POST" to "$base/items",
                "PATCH" to "$base/items/i1",
                "DELETE" to "$base/items/i1",
                "GET" to "$base/completions",
                "POST" to "$base/completions",
                "GET" to "$base/completions/days",
            ),
            routes,
        )
    }

    @Test
    fun `adding chants sends one request, trimmed and without repeats`() = runTest {
        reply("""{"collection_id":"c1","added_count":2,"items":[]}""")

        remote.addItems("c1", listOf(" t1 ", "", "t2", "t1"))

        assertEquals(json("""{"text_ids":["t1","t2"]}"""), server.takeRequest().json())
    }

    @Test
    fun `adding no chants sends nothing`() = runTest {
        val added = remote.addItems("c1", listOf(" ", ""))

        assertEquals(AddedCollectionItems("c1", 0), added)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a chant already completed today counts as done`() = runTest {
        reply("""{"detail":"already completed"}""", code = 409)

        remote.complete("c1", "i1")

        assertEquals(json("""{"chant_id":"i1"}"""), server.takeRequest().json())
    }

    @Test
    fun `an item's display order is sent as a number`() = runTest {
        reply("""{"id":"i1","text_id":"t1","display_order":2.5}""")

        val item = remote.updateItemDisplayOrder("c1", "i1", 2.5)

        assertEquals(json("""{"display_order":2.5}"""), server.takeRequest().json())
        assertEquals(2.5, item.displayOrder, 0.0)
    }

    @Test
    fun `a cover upload is a multipart file`() = runTest {
        reply("""{"key":"images/k.webp","image":{"medium":"m"}}""")

        val upload = remote.uploadImage(byteArrayOf(1, 2, 3), "cover.jpg", "image/jpeg")

        val request = server.takeRequest()
        assertEquals("POST" to "/api/v2/chant-collections/images", request.route())
        assertTrue(request.headers["Content-Type"]!!.startsWith("multipart/form-data"))
        assertTrue(request.body!!.utf8().contains("""name="file"; filename="cover.jpg""""))
        assertEquals("images/k.webp", upload.key)
    }
}
