package org.pecha.app.core.network

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NotFoundException

class InterceptorsTest {
    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    /** Refreshes to [fresh] (or fails with null), counting calls. */
    private class FakeReactive(val fresh: String?) : ReactiveAuth {
        var refreshes = 0
        var guestNotAllowed = 0

        override suspend fun refreshAfterRejection(): String? = fresh.also { refreshes++ }

        override fun guestNotAllowed() {
            guestNotAllowed++
        }
    }

    private fun client(
        tokens: TokenProvider = TokenProvider { "tok" },
        vararg inner: Interceptor,
        reactive: ReactiveAuth = NoReactiveAuth,
    ) = OkHttpClient.Builder()
        .addInterceptor(ErrorInterceptor())
        .addInterceptor(TimezoneInterceptor { "Asia/Kolkata" })
        .addInterceptor(AuthInterceptor(tokens, reactive))
        .addInterceptor(NetworkRetryInterceptor(sleep = {}))
        .apply { inner.forEach { addInterceptor(it) } }
        .build()

    private fun get(client: OkHttpClient, path: String, flags: RequestFlags? = null) {
        val request = Request.Builder().url(server.url(path)).apply { if (flags != null) tag(RequestFlags::class.java, flags) }.build()
        client.newCall(request).execute().close()
    }

    private fun ok() = server.enqueue(MockResponse.Builder().code(200).body("{}").build())

    @Test
    fun `protected route gets the bearer and every request the timezone`() {
        ok()
        get(client(), "/api/v1/users/me")
        val r = server.takeRequest()
        assertEquals("Bearer tok", r.headers["Authorization"])
        assertEquals("Asia/Kolkata", r.headers["X-Timezone"])
    }

    @Test
    fun `optional route gets the bearer only when there is one`() {
        ok(); ok()
        get(client(), "/api/v2/spaces")
        assertEquals("Bearer tok", server.takeRequest().headers["Authorization"])
        get(client(tokens = NoTokens), "/api/v2/spaces")
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `public routes and anonymous requests go without the token`() {
        ok(); ok()
        get(client(), "/api/v1/poems/p1")
        assertNull(server.takeRequest().headers["Authorization"])
        get(client(), "/api/v1/users/me", RequestFlags(anonymous = true))
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `a protected route without a session still goes out, bare`() {
        ok()
        get(client(tokens = NoTokens), "/api/v1/users/me")
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `error responses arrive typed`() {
        server.enqueue(MockResponse.Builder().code(404).body("""{"detail":"room gone"}""").build())
        val e = assertThrows(NotFoundException::class.java) { get(client(), "/api/v1/chat/rooms/r1") }
        assertEquals("room gone", e.message)
    }

    /** Fails [times] with [error] before letting the request through. */
    private class Flaky(var times: Int, val error: IOException) : Interceptor {
        var calls = 0
        override fun intercept(chain: Interceptor.Chain) = (++calls).let {
            if (times-- > 0) throw error else chain.proceed(chain.request())
        }
    }

    @Test
    fun `connection errors are retried up to three times`() {
        ok()
        val flaky = Flaky(3, ConnectException("refused"))
        get(client(inner = arrayOf(flaky)), "/api/v1/poems")
        assertEquals(4, flaky.calls)
    }

    @Test
    fun `a fourth failure reaches the caller as a network failure`() {
        val flaky = Flaky(4, SocketTimeoutException("timeout"))
        val e = assertThrows(NetworkException::class.java) { get(client(inner = arrayOf(flaky)), "/api/v1/poems") }
        assertEquals("Connection timeout", e.message)
        assertEquals(4, flaky.calls)
    }

    @Test
    fun `a request marked no_retry fails at once`() {
        val flaky = Flaky(1, ConnectException("refused"))
        val e = assertThrows(NetworkException::class.java) {
            get(client(inner = arrayOf(flaky)), "/api/v1/poems", RequestFlags(noRetry = true))
        }
        assertEquals("No internet connection", e.message)
        assertEquals(1, flaky.calls)
    }

    @Test
    fun `HTTP errors are not retried`() {
        server.enqueue(MockResponse.Builder().code(500).body("{}").build())
        val counter = Flaky(0, IOException())
        assertThrows(org.pecha.app.core.error.ServerException::class.java) { get(client(inner = arrayOf(counter)), "/api/v1/poems") }
        assertEquals(1, counter.calls)
        assertTrue(server.requestCount == 1)
    }

    private fun status(code: Int, body: String = "{}") = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun `a 401 gets one refresh and a replay with the new token`() {
        status(401); ok()
        val reactive = FakeReactive("fresh")
        get(client(reactive = reactive), "/api/v1/users/me")
        assertEquals("Bearer tok", server.takeRequest().headers["Authorization"])
        assertEquals("Bearer fresh", server.takeRequest().headers["Authorization"])
        assertEquals(1, reactive.refreshes)
    }

    @Test
    fun `a failed refresh hands the 401 to the caller`() {
        status(401)
        val reactive = FakeReactive(null)
        assertThrows(org.pecha.app.core.error.AuthenticationException::class.java) {
            get(client(reactive = reactive), "/api/v1/users/me")
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a bare 403 on a protected route is treated as a missing token`() {
        status(403); ok()
        val reactive = FakeReactive("fresh")
        get(client(tokens = NoTokens, reactive = reactive), "/api/v1/users/me")
        assertNull(server.takeRequest().headers["Authorization"])
        assertEquals("Bearer fresh", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `a 403 that carried a bearer, or on a public route, is a real refusal`() {
        status(403); status(403)
        val reactive = FakeReactive("fresh")
        assertThrows(org.pecha.app.core.error.AuthorizationException::class.java) { get(client(reactive = reactive), "/api/v1/users/me") }
        assertThrows(org.pecha.app.core.error.AuthorizationException::class.java) {
            get(client(tokens = NoTokens, reactive = reactive), "/api/v1/poems/p1")
        }
        assertEquals(0, reactive.refreshes)
    }

    @Test
    fun `GUEST_NOT_ALLOWED tells the app, and the caller still gets the 403 with its code`() {
        status(403, """{"detail":"GUEST_NOT_ALLOWED"}""")
        val reactive = FakeReactive("fresh")
        val e = assertThrows(org.pecha.app.core.error.AuthorizationException::class.java) {
            get(client(reactive = reactive), "/api/v1/chat/rooms")
        }
        assertEquals("GUEST_NOT_ALLOWED", e.code)
        assertEquals(1 to 0, reactive.guestNotAllowed to reactive.refreshes)
    }

    @Test
    fun `no_auth_refresh and anonymous requests get their 401 as it is`() {
        status(401); status(401)
        val reactive = FakeReactive("fresh")
        assertThrows(org.pecha.app.core.error.AuthenticationException::class.java) {
            get(client(reactive = reactive), "/api/v1/users/me", RequestFlags(noAuthRefresh = true))
        }
        assertThrows(org.pecha.app.core.error.AuthenticationException::class.java) {
            get(client(reactive = reactive), "/api/v1/users/me", RequestFlags(anonymous = true))
        }
        assertEquals(0, reactive.refreshes)
    }

    @Test
    fun `v2 base url is derived from the v1 one`() {
        assertEquals("https://api.webuddhist.com/api/v2/", NetworkModule.apiBaseV2("https://api.webuddhist.com/api/v1"))
        assertEquals("https://api.webuddhist.com/api/v1/", NetworkModule.apiBaseV1("https://api.webuddhist.com/api/v1/"))
    }
}
