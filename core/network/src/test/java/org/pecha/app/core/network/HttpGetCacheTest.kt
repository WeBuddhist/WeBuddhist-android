package org.pecha.app.core.network

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Flutter `cache_interceptor_test`, against a real OkHttp client. */
class HttpGetCacheTest {
    private val server = MockWebServer()
    private var time = 0L
    private val cache = HttpGetCache(maxEntries = 200, now = { time })
    private val client = OkHttpClient.Builder()
        .addInterceptor(HttpGetCache.Interceptor(cache) { HttpGetCache.apiPath(it, "/api") })
        .build()

    /** What the server answers next: a body, and the status for writes. */
    private var answer = ""
    private var code = 200

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.method == "GET") json(answer) else MockResponse.Builder().code(code).build()
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun json(body: String) = MockResponse.Builder().body(body).addHeader("Content-Type", "application/json").build()

    /** GETs [path] under `/api/v1`, answered with [answer] when it reaches the server; returns the body. */
    private fun get(path: String, answer: String = "fresh", authed: Boolean = false, flags: RequestFlags? = null, timezone: String? = null): String {
        this.answer = answer
        val request = Request.Builder().url(server.url("/api/v1$path")).apply {
            if (authed) header("Authorization", "Bearer token")
            if (timezone != null) header(TimezoneInterceptor.HEADER, timezone)
            if (flags != null) tag(RequestFlags::class.java, flags)
        }.build()
        return client.newCall(request).execute().use { it.body.string() }
    }

    private fun send(method: String, path: String, code: Int = 200) {
        this.code = code
        val body = if (method == "DELETE") null else "{}".toRequestBody("application/json".toMediaType())
        client.newCall(Request.Builder().url(server.url("/api/v1$path")).method(method, body).build()).execute().close()
    }

    @Test
    fun `a GET is served from the cache within five minutes, then fetched again`() {
        assertEquals("first", get("/plans", "first"))
        assertEquals("first", get("/plans", "second"))
        time += HttpGetCache.TTL_MILLIS + 1
        assertEquals("third", get("/plans", "third"))
    }

    @Test
    fun `an anonymous response is not served to an authenticated request, or the other way round`() {
        get("/series", "anon-body")
        assertEquals("authed-body", get("/series", "authed-body", authed = true))
        assertEquals("authed-body", get("/series", "other", authed = true))
        assertEquals("anon-body", get("/series", "other"))
    }

    @Test
    fun `clearUserScoped drops authenticated entries but keeps anonymous ones`() {
        get("/a", "anon")
        get("/a", "authed", authed = true)
        cache.clearUserScoped()
        assertEquals("anon", get("/a", "x"))
        assertEquals("new", get("/a", "new", authed = true))
    }

    @Test
    fun `invalidate removes entries for a path across both auth scopes`() {
        get("/plans/1", "anon")
        get("/plans/1", "authed", authed = true)
        get("/tags", "tags")
        cache.invalidate("/plans")
        assertEquals("a2", get("/plans/1", "a2"))
        assertEquals("b2", get("/plans/1", "b2", authed = true))
        assertEquals("tags", get("/tags", "x"))
    }

    @Test
    fun `keeps at most maxEntries, evicting the least recently used`() {
        val small = HttpGetCache(maxEntries = 2, now = { time })
        val c = OkHttpClient.Builder().addInterceptor(HttpGetCache.Interceptor(small) { it.encodedPath }).build()
        fun fetch(path: String, answer: String): String {
            this.answer = answer
            return c.newCall(Request.Builder().url(server.url(path)).build()).execute().use { it.body.string() }
        }
        fetch("/a", "a")
        fetch("/b", "b")
        fetch("/a", "x") // /a is now the most recent
        fetch("/c", "c") // evicts /b
        assertEquals(2, small.size)
        assertEquals("a", fetch("/a", "x"))
        assertEquals("c", fetch("/c", "x"))
        assertEquals("b2", fetch("/b", "b2"))
    }

    @Test
    fun `user-specific paths and opted-out requests are never cached`() {
        get("/users/me/plans", "one", authed = true)
        assertEquals("two", get("/users/me/plans", "two", authed = true))
        get("/tags", "one", flags = RequestFlags(noCache = true))
        assertEquals(0, cache.size)
        assertEquals("two", get("/tags", "two"))
    }

    @Test
    fun `user-specific paths on a newer API version are never cached`() {
        assertTrue(HttpGetCache.isUserSpecificPath("/users/info"))
        assertTrue(HttpGetCache.isUserSpecificPath("/../v2/users/me/stats"))
        assertTrue(HttpGetCache.isUserSpecificPath("/../v2/users/info"))
        assertFalse(HttpGetCache.isUserSpecificPath("/../v2/mala-skins"))
        assertTrue(HttpGetCache.isUserSpecificPath("/../v2/chant-collections"))
        assertTrue(HttpGetCache.isUserSpecificPath("/../v2/chant-collections/abc/items"))
    }

    @Test
    fun `the timezone and query parameters are part of the key`() {
        get("/verse?b=2&a=1", "utc", timezone = "UTC")
        assertEquals("utc", get("/verse?a=1&b=2", "x", timezone = "UTC"))
        assertEquals("kolkata", get("/verse?a=1&b=2", "kolkata", timezone = "Asia/Kolkata"))
    }

    @Test
    fun `a successful write drops the GETs it makes stale, a failed one does not`() {
        get("/author/groups", "list")
        send("POST", "/author/groups/g1/join", code = 500)
        assertEquals("list", get("/author/groups", "x"))
        send("POST", "/author/groups/g1/join")
        assertEquals("fresh", get("/author/groups"))
    }

    @Test
    fun `related paths follow Flutter's rules`() {
        assertEquals(listOf("/plans"), HttpGetCache.relatedPaths("/plans/42"))
        assertEquals(
            listOf("/users/me/tasks", "/users/me/plan", "/users/me/plans"),
            HttpGetCache.relatedPaths("/users/me/tasks/0f8fad5b-d9cb-469f-a165-70867728950e/complete"),
        )
        assertEquals(listOf("/routines", "/users/me/routine", "/users/me/plans"), HttpGetCache.relatedPaths("/routines"))
        assertEquals(
            listOf(
                "/author/groups/g1", "/author/groups/g1", "/author/groups",
                "/users/me/joined/author/groups", "/users/me/following/author/groups",
            ),
            HttpGetCache.relatedPaths("/author/groups/g1/follow"),
        )
        assertEquals(listOf("/timers", "/users/me/stats"), HttpGetCache.relatedPaths("/timers"))
    }

    @Test
    fun `API paths read as Flutter writes them`() {
        assertEquals("/plans", HttpGetCache.apiPath("https://api.x.com/api/v1/plans".toHttpUrl(), "/api"))
        assertEquals("/../v2/chat/rooms", HttpGetCache.apiPath("https://api.x.com/api/v2/chat/rooms".toHttpUrl(), "/api"))
        assertEquals("/other", HttpGetCache.apiPath("https://api.x.com/other".toHttpUrl(), "/api"))
        assertEquals("/plans", NetworkModule.apiPathOf("https://api.x.com/api/v1")("https://api.x.com/api/v1/plans".toHttpUrl()))
    }

    @Test
    fun `a cached response is marked`() {
        get("/tags", "one")
        val response = client.newCall(Request.Builder().url(server.url("/api/v1/tags")).build()).execute()
        assertEquals("HIT", response.header(HttpGetCache.CACHE_HEADER))
        response.close()
    }

    @Test
    fun `a signed-in response in flight across an account change is not kept`() {
        val before = cache.currentGeneration
        cache.clearUserScoped() // the account changed while the request was out
        cache.put("auth|host/groups", "/groups", "a".toByteArray(), null, startedIn = before)
        assertEquals(0, cache.size)
        cache.put("anon|host/groups", "/groups", "a".toByteArray(), null, startedIn = before)
        assertEquals(1, cache.size)
    }
}
