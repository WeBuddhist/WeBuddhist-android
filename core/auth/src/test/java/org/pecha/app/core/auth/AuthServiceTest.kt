package org.pecha.app.core.auth

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Ported from the session, refresh and guest groups of Flutter test/features/auth/auth_service_test.dart. */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthServiceTest {
    private val store = FakeSessionTokenStore()
    private val api = FakeTokenApi()
    private val keys = FakeGuestKeys()
    private val prefs = FakeAuthPrefs()
    private val auth = AuthService(store, api, keys, prefs)

    private suspend fun expectAuthError(code: String?, block: suspend () -> Unit): AuthException {
        try {
            block()
        } catch (e: AuthException) {
            assertEquals(e.message, code, e.code)
            return e
        }
        fail("expected AuthException($code)")
        throw AssertionError()
    }

    // ---- the API bearer

    @Test
    fun `is the stored access token while it is fresh`() = runTest {
        val fresh = jwt()
        store.tokens = SessionTokens(fresh, "r")
        assertEquals(fresh, auth.getValidAccessToken())
        assertEquals(0, api.refreshCalls)
    }

    @Test
    fun `is renewed ahead of the request when about to expire`() = runTest {
        store.tokens = SessionTokens(jwt(60), "r")
        val renewed = jwt(tag = "renewed")
        api.refreshResults += renewed
        assertEquals(renewed, auth.getValidAccessToken())
        assertEquals(SessionTokens(renewed, "r"), store.tokens)
    }

    @Test
    fun `a forced refresh asks even while the token looks fresh`() = runTest {
        store.tokens = SessionTokens(jwt(), "r")
        api.refreshResults += "new"
        assertEquals("new", auth.forceRefreshAccessToken())
        assertEquals(1, api.refreshCalls)
    }

    @Test
    fun `concurrent callers share one refresh`() = runBlocking {
        store.tokens = SessionTokens(jwt(), "r")
        api.refreshResults += "shared"
        api.refreshGate = CompletableDeferred()
        val first = async(Dispatchers.Default) { auth.forceRefreshAccessToken() }
        api.refreshStarted.await()
        val others = List(3) { async(Dispatchers.Default) { auth.forceRefreshAccessToken() } }
        delay(100)
        api.refreshGate!!.complete(Unit)
        assertEquals(List(4) { "shared" }, (listOf(first) + others).awaitAll())
        assertEquals(1, api.refreshCalls)
    }

    @Test
    fun `with nothing stored there is no session`() = runTest {
        expectAuthError(AuthService.NO_SESSION) { auth.getValidAccessToken() }
        assertNull(auth.token())
    }

    // ---- a refresh that fails

    @Test
    fun `401 ends the session - tokens cleared, never asked again`() = runTest {
        store.tokens = SessionTokens(jwt(60), "r")
        api.refreshResults += AuthApiException(401, "expired")
        expectAuthError(AuthService.REFRESH_REJECTED) { auth.getValidAccessToken() }
        assertNull(store.tokens)
        expectAuthError(AuthService.NO_SESSION) { auth.getValidAccessToken() }
        assertEquals(1, api.refreshCalls)
    }

    @Test
    fun `another 4xx is a refusal, and keeps the tokens`() = runTest {
        store.tokens = SessionTokens(jwt(60), "r")
        api.refreshResults += AuthApiException(403, null)
        expectAuthError(AuthService.REFRESH_REFUSED) { auth.getValidAccessToken() }
        assertNotNull(store.tokens)
    }

    @Test
    fun `a 5xx or no connection keeps the session`() = runTest {
        store.tokens = SessionTokens(jwt(60), "r")
        api.refreshResults += AuthApiException(503, "down")
        api.refreshResults += IOException("offline")
        try { auth.forceRefreshAccessToken(); fail() } catch (e: AuthApiException) { assertEquals(503, e.statusCode) }
        try { auth.forceRefreshAccessToken(); fail() } catch (e: IOException) { }
        assertNotNull(store.tokens)
    }

    @Test
    fun `a refresh that hangs times out as transient`() = runTest {
        val slow = AuthService(store, api, keys, prefs, refreshTimeoutMillis = 50)
        store.tokens = SessionTokens(jwt(60), "r")
        api.refreshGate = CompletableDeferred()
        val e = expectAuthError(null) { slow.forceRefreshAccessToken() }
        assertTrue(!AuthService.isSessionPermanentlyLost(e) && !AuthService.isTokenRenewalFailed(e))
        assertNotNull(store.tokens)
    }

    @Test
    fun `a 401 that lands after a new sign-in leaves the new session alone`() = runBlocking {
        store.tokens = SessionTokens(jwt(), "old")
        api.refreshResults += AuthApiException(401, "expired")
        api.refreshGate = CompletableDeferred()
        val refresh = async(Dispatchers.Default) { runCatching { auth.forceRefreshAccessToken() } }
        api.refreshStarted.await()
        prefs.isGuestMode = false
        api.guestResults += GuestSession("g", true, SessionTokens(jwt(tag = "new"), "new"))
        auth.loginAsGuest("Tashi")
        api.refreshGate!!.complete(Unit)
        val error = refresh.await().exceptionOrNull() as AuthException
        assertNotEquals(AuthService.REFRESH_REJECTED, error.code)
        assertEquals("new", store.tokens?.refreshToken)
    }

    @Test
    fun `a token that arrives after sign-out is not stored`() = runBlocking {
        store.tokens = SessionTokens(jwt(), "r")
        api.refreshResults += "late"
        api.refreshGate = CompletableDeferred()
        val refresh = async(Dispatchers.Default) { runCatching { auth.forceRefreshAccessToken() } }
        api.refreshStarted.await()
        auth.localLogout()
        api.refreshGate!!.complete(Unit)
        assertTrue(refresh.await().isFailure)
        assertNull(store.tokens)
    }

    // ---- the stored session

    @Test
    fun `hasValidCredentials follows the store, and an unreadable store is no without ending anything`() = runTest {
        assertEquals(false, auth.hasValidCredentials())
        store.tokens = SessionTokens(jwt(), "r")
        assertEquals(true, auth.hasValidCredentials())
        store.readError = IllegalStateException("keystore")
        assertEquals(false, auth.hasValidCredentials())
        store.readError = null
        assertNotNull(store.tokens)
    }

    @Test
    fun `getCredentials renews an expiring access token first`() = runTest {
        store.tokens = SessionTokens(jwt(60), "r")
        api.refreshResults += "renewed"
        assertEquals(SessionTokens("renewed", "r"), auth.getCredentials())
    }

    @Test
    fun `logout clears the tokens and every identity marker`() = runTest {
        store.tokens = SessionTokens(jwt(), "r")
        prefs.isGuestMode = true
        prefs.currentUserId = "u"
        auth.localLogout()
        assertNull(store.tokens)
        assertEquals(false, prefs.isGuestMode)
        assertNull(prefs.currentUserId)
        assertEquals(SessionState.SignedOut, auth.state.value)
    }

    @Test
    fun `initialize reads who is signed in`() = runTest {
        store.tokens = SessionTokens(jwt(sub = "u-7"), "r")
        auth.initialize()
        assertEquals(SessionState.SignedIn("u-7"), auth.state.value)
    }

    @Test
    fun `initialize runs the move-over first`() = runTest {
        var moved = 0
        val withMigration = AuthService(store, api, keys, prefs, migration = { moved++; prefs.isGuestMode = true })
        withMigration.initialize()
        withMigration.initialize()
        assertEquals(1, moved)
        assertEquals(SessionState.LocalGuest, withMigration.state.value)
    }

    // ---- the reactive path

    @Test
    fun `a refused refresh after a rejected request ends the session and says so`() = runTest {
        store.tokens = SessionTokens(jwt(), "r")
        auth.initialize()
        api.refreshResults += AuthApiException(401, "expired")
        val events = mutableListOf<SessionEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { auth.events.toList(events) }
        assertNull(auth.refreshAfterRejection())
        assertEquals(listOf(SessionEvent.Expired), events)
        assertEquals(SessionState.SignedOut, auth.state.value)
    }

    @Test
    fun `a transient failure after a rejected request keeps the session`() = runTest {
        store.tokens = SessionTokens(jwt(), "r")
        auth.initialize()
        api.refreshResults += IOException("offline")
        assertNull(auth.refreshAfterRejection())
        assertNotNull(store.tokens)
        assertEquals(SessionState.SignedIn("user-1"), auth.state.value)
    }

    @Test
    fun `a guest without an account is never bounced out of guest mode`() = runTest {
        prefs.isGuestMode = true
        auth.initialize()
        assertNull(auth.refreshAfterRejection())
        assertEquals(true, prefs.isGuestMode)
        assertEquals(SessionState.LocalGuest, auth.state.value)
    }

    @Test
    fun `a guest account whose session is gone goes on as a guest`() = runTest {
        api.guestResults += GuestSession("g-1", true, SessionTokens(jwt(), "gr"))
        auth.loginAsGuest("Tashi")
        api.refreshResults += AuthApiException(401, "expired")
        api.guestResults += AuthApiException(400, AuthTokenApi.GUEST_NAME_REQUIRED)
        assertNull(auth.refreshAfterRejection())
        assertEquals(SessionState.LocalGuest, auth.state.value)
        assertEquals(true, prefs.isGuestMode)
        assertEquals(false, prefs.isGuestAccount)
    }

    // ---- guest accounts

    private val guestTokens = SessionTokens(jwt(tag = "guest"), "guest-refresh")

    private fun guest(isNew: Boolean = true) = GuestSession("g-1", isNew, guestTokens)

    @Test
    fun `a guest with a name gets an account whose tokens are the session`() = runTest {
        api.guestResults += guest()
        val result = auth.loginAsGuest("Tashi")
        assertTrue(result.isNew)
        assertEquals(keys.key to "Tashi", api.guestCalls.single())
        assertEquals(guestTokens, store.tokens)
        assertTrue(prefs.isGuestMode && prefs.isGuestAccount)
        assertEquals(SessionState.GuestAccount("g-1"), auth.state.value)
    }

    @Test
    fun `a new guest without a name is asked for one`() = runTest {
        api.guestResults += AuthApiException(400, AuthTokenApi.GUEST_NAME_REQUIRED)
        expectAuthError(AuthService.GUEST_NAME_REQUIRED_CODE) { auth.loginAsGuest() }
        assertNull(store.tokens)
        assertEquals(false, prefs.isGuestAccount)
    }

    @Test
    fun `too many guests from one network says when to try again`() = runTest {
        api.guestResults += AuthApiException(429, AuthTokenApi.TOO_MANY_GUEST_SIGNUPS, 3600)
        val e = expectAuthError(AuthService.TOO_MANY_GUEST_SIGNUPS_CODE) { auth.loginAsGuest("Tashi") }
        assertEquals(3600L, e.retryAfterSeconds)
    }

    @Test
    fun `a device key the backend refuses is replaced once`() = runTest {
        api.guestResults += AuthApiException(422, null)
        api.guestResults += guest()
        auth.loginAsGuest("Tashi")
        assertEquals(1, keys.replaced)
        assertEquals(listOf("k".repeat(40), "r".repeat(40)), api.guestCalls.map { it.first })
    }

    @Test
    fun `a refused refresh brings the guest back from the device key`() = runTest {
        api.guestResults += guest()
        auth.loginAsGuest("Tashi")
        val renewed = SessionTokens(jwt(tag = "renewed"), "guest-refresh-2")
        api.guestResults += GuestSession("g-1", false, renewed)
        api.refreshResults += AuthApiException(401, "expired")
        assertEquals(renewed.accessToken, auth.forceRefreshAccessToken())
        assertEquals("guest-refresh-2", store.tokens?.refreshToken)
        assertEquals(keys.key to null, api.guestCalls.last())
    }

    @Test
    fun `a guest the backend no longer knows ends like any session`() = runTest {
        api.guestResults += guest()
        auth.loginAsGuest("Tashi")
        api.guestResults += AuthApiException(400, AuthTokenApi.GUEST_NAME_REQUIRED)
        api.refreshResults += AuthApiException(401, "expired")
        expectAuthError(AuthService.REFRESH_REJECTED) { auth.forceRefreshAccessToken() }
        assertNull(store.tokens)
    }

    @Test
    fun `a guest renewal answered 500 or 429 keeps the session`() = runTest {
        for (status in listOf(500, 429)) {
            api.guestResults += guest()
            auth.loginAsGuest("Tashi")
            api.guestResults += AuthApiException(status, "unwell")
            try { auth.renewGuestSession(); fail() } catch (_: AuthApiException) { }
            assertEquals(guestTokens, store.tokens)
            api.guestResults += AuthApiException(status, "unwell")
            api.refreshResults += AuthApiException(401, "expired")
            try { auth.forceRefreshAccessToken(); fail() } catch (e: Exception) {
                assertTrue(!(e is AuthException && e.code == AuthService.REFRESH_REJECTED))
            }
            assertNotNull(store.tokens)
            assertTrue(prefs.isGuestAccount)
        }
    }

    @Test
    fun `a guest renewal is lost only when the backend asks for a name`() = runTest {
        api.guestResults += guest()
        auth.loginAsGuest("Tashi")
        api.guestResults += AuthApiException(400, AuthTokenApi.GUEST_NAME_REQUIRED)
        assertNull(auth.renewGuestSession())
    }
}
