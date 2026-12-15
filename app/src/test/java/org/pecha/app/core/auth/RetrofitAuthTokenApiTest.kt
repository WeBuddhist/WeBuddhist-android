package org.pecha.app.core.auth

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.network.NetworkModule

class RetrofitAuthTokenApiTest {
    private val server = MockWebServer()
    private lateinit var api: AuthTokenApi

    @Before
    fun start() {
        server.start()
        api = RetrofitAuthTokenApi(NetworkModule.retrofit(server.url("/api/v1/").toString(), OkHttpClient(), Json { ignoreUnknownKeys = true }))
    }

    @After fun stop() = server.close()

    private fun reply(code: Int, body: String, retryAfter: String? = null) = server.enqueue(
        MockResponse.Builder().code(code).body(body).apply { if (retryAfter != null) addHeader("Retry-After", retryAfter) }.build(),
    )

    private suspend fun expectApiError(block: suspend () -> Unit): AuthApiException {
        try { block() } catch (e: AuthApiException) { return e }
        fail("expected AuthApiException")
        throw AssertionError()
    }

    @Test
    fun `refresh sends the token and reads the new access token`() = runTest {
        reply(200, """{"access_token":"new","token_type":"bearer"}""")
        assertEquals("new", api.refreshAccessToken("r1"))
        val request = server.takeRequest()
        assertEquals("/api/v1/auth/refresh-token", request.url.encodedPath)
        assertEquals("""{"token":"r1"}""", request.body?.utf8())
    }

    @Test
    fun `a refused refresh carries its status and detail`() = runTest {
        reply(401, """{"detail":"Invalid refresh token"}""")
        val e = expectApiError { api.refreshAccessToken("r1") }
        assertEquals(401 to "Invalid refresh token", e.statusCode to e.detail)
    }

    @Test
    fun `a malformed answer is reported as such`() = runTest {
        reply(200, """{"nope":1}""")
        assertEquals(200, expectApiError { api.refreshAccessToken("r1") }.statusCode)
    }

    @Test
    fun `a guest answer is read, name and all`() = runTest {
        reply(200, """{"user_id":"g-1","is_new":true,"user":{"name":"Tashi"},"auth":{"access_token":"a","refresh_token":"r","token_type":"bearer"}}""")
        val guest = api.loginGuest("k".repeat(40), "  Tashi ")
        assertEquals(GuestSession("g-1", true, SessionTokens("a", "r"), "Tashi"), guest)
        assertEquals("""{"device_key":"${"k".repeat(40)}","name":"Tashi"}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `a guest without a name sends none`() = runTest {
        reply(200, """{"user_id":"g-1","is_new":false,"auth":{"access_token":"a","refresh_token":"r"}}""")
        assertFalse(api.loginGuest("k".repeat(40)).isNew)
        assertEquals("""{"device_key":"${"k".repeat(40)}"}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `too many guests carries Retry-After`() = runTest {
        reply(429, """{"detail":"TOO_MANY_GUEST_SIGNUPS"}""", retryAfter = "3600")
        val e = expectApiError { api.loginGuest("k".repeat(40), "T") }
        assertEquals(3600L, e.retryAfterSeconds)
        assertEquals(AuthTokenApi.TOO_MANY_GUEST_SIGNUPS, e.detail)
    }

    @Test
    fun `an exchange asking for names says so`() = runTest {
        reply(422, """{"detail":"First name and last name are required for a new phone profile"}""")
        try {
            api.exchangeFirebaseToken("fb")
            fail()
        } catch (_: ProfileNamesRequiredException) {
        }
    }

    @Test
    fun `an exchange sends only the names and guest token it has`() = runTest {
        reply(200, """{"user_id":"u","auth":{"access_token":"a","refresh_token":"r"}}""")
        assertEquals(SessionTokens("a", "r"), api.exchangeFirebaseToken("fb", " Tenzin ", "", "gt"))
        assertEquals("""{"firebase_token":"fb","first_name":"Tenzin","guest_token":"gt"}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `any other 422 is an API error`() = runTest {
        reply(422, """{"detail":[{"msg":"bad"}]}""")
        assertEquals(422, expectApiError { api.exchangeFirebaseToken("fb") }.statusCode)
    }
}
