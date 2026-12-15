package org.pecha.app.feature.auth.domain

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.auth.AuthApiException
import org.pecha.app.core.auth.AuthPrefs
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.AuthTokenApi
import org.pecha.app.core.auth.FakeAuthPrefs
import org.pecha.app.core.auth.FakeGuestKeys
import org.pecha.app.core.auth.FakeSessionTokenStore
import org.pecha.app.core.auth.FakeTokenApi
import org.pecha.app.core.auth.GuestSession
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.auth.SessionTokens
import org.pecha.app.core.auth.jwt
import org.pecha.app.core.error.Outcome

/** The launch restore, sign-out and delete. Behaviour from Flutter `AuthNotifier._runRestoreLoginState`, `logout` and `deleteAccount`. */
class AuthControllerTest {
    private val store = FakeSessionTokenStore()
    private val api = FakeTokenApi()
    private val keys = FakeGuestKeys()
    private val prefs = FakeAuthPrefs().apply { putBoolean(AuthPrefs.FIRST_LAUNCH, true) }
    private val auth = AuthService(store, api, keys, prefs)
    private val online = MutableSharedFlow<Unit>()
    private val calls = mutableListOf<String>()
    private var deleteError: Exception? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun controller(hooks: Set<SignOutHook> = emptySet()) = AuthController(
        auth, prefs,
        deleter = { calls += "delete"; deleteError?.let { throw it } },
        hooks = hooks,
        connectivity = { online },
        liveUpdates = null,
        scope = scope,
        stepBudgetMillis = 200,
        hookBudgetMillis = 100,
    )

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(5_000) { block() } }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `nothing stored - signed out, and ready`() = test {
        val c = controller()
        c.restore()
        assertEquals(SessionState.SignedOut, auth.state.value)
        assertTrue(c.ready.value)
    }

    @Test
    fun `a local guest stays one`() = test {
        prefs.isGuestMode = true
        controller().restore()
        assertEquals(SessionState.LocalGuest, auth.state.value)
    }

    @Test
    fun `a stored account is signed in under its local id`() = test {
        store.tokens = SessionTokens(jwt(), "r")
        controller().restore()
        assertEquals(SessionState.SignedIn("user-1"), auth.state.value)
        assertEquals("user-1", prefs.currentUserId)
    }

    @Test
    fun `an expired account renews at launch`() = test {
        store.tokens = SessionTokens(jwt(-60), "r")
        api.refreshResults += jwt(tag = "new")
        controller().restore()
        assertEquals(SessionState.SignedIn("user-1"), auth.state.value)
        assertEquals(jwt(tag = "new"), store.tokens?.accessToken)
    }

    @Test
    fun `offline at launch keeps the account`() = test {
        store.tokens = SessionTokens(jwt(-60), "r")
        prefs.currentUserId = "user-1"
        api.refreshResults += IOException("offline")
        controller().restore()
        assertEquals(SessionState.SignedIn("user-1"), auth.state.value)
        assertTrue(store.tokens != null)
    }

    @Test
    fun `a session the server refuses falls back to the guest check`() = test {
        store.tokens = SessionTokens(jwt(-60), "r")
        prefs.isGuestMode = true
        api.refreshResults += AuthApiException(401, "revoked")
        controller().restore()
        assertEquals(SessionState.LocalGuest, auth.state.value)
        assertNull(store.tokens)
    }

    @Test
    fun `a guest account is renewed from its device key`() = test {
        store.tokens = SessionTokens(jwt(sub = "g-1"), "r")
        prefs.isGuestAccount = true
        prefs.isGuestMode = true
        api.guestResults += GuestSession("g-1", false, SessionTokens(jwt(sub = "g-1", tag = "renewed"), "r2"))
        controller().restore()
        assertEquals(SessionState.GuestAccount("g-1"), auth.state.value)
        assertEquals("r2", store.tokens?.refreshToken)
    }

    @Test
    fun `a guest the backend no longer knows goes on as a local guest`() = test {
        store.tokens = SessionTokens(jwt(sub = "g-1"), "r")
        prefs.isGuestAccount = true
        prefs.isGuestMode = true
        api.guestResults += AuthApiException(400, AuthTokenApi.GUEST_NAME_REQUIRED)
        controller().restore()
        assertEquals(SessionState.LocalGuest, auth.state.value)
        assertNull(store.tokens)
    }

    @Test
    fun `a guest renewal offline keeps the stored guest`() = test {
        store.tokens = SessionTokens(jwt(sub = "g-1"), "r")
        prefs.isGuestAccount = true
        prefs.isGuestMode = true
        api.guestResults += IOException("offline")
        controller().restore()
        assertEquals(SessionState.GuestAccount("g-1"), auth.state.value)
    }

    @Test
    fun `a fresh install clears what a backup left, then marks the launch`() = test {
        prefs.stored.remove(AuthPrefs.FIRST_LAUNCH)
        store.tokens = SessionTokens(jwt(), "r")
        prefs.isGuestMode = true
        controller().restore()
        assertEquals(SessionState.SignedOut, auth.state.value)
        assertNull(store.tokens)
        assertEquals(true, prefs.boolean(AuthPrefs.FIRST_LAUNCH))
    }

    @Test
    fun `a store that cannot be read still ends the splash`() = test {
        store.readError = IllegalStateException("keystore")
        val c = controller()
        c.restore()
        assertTrue(c.ready.value)
        assertFalse(auth.state.value == SessionState.Loading)
    }

    @Test
    fun `back online re-runs the restore for a guest, not for an account`() = test {
        val c = controller()
        c.start()
        while (!c.ready.value) delay(5)
        assertEquals(SessionState.SignedOut, auth.state.value)
        // A session became readable meanwhile.
        store.tokens = SessionTokens(jwt(), "r")
        online.emit(Unit)
        while (auth.state.value != SessionState.SignedIn("user-1")) delay(5)
        store.tokens = null
        online.emit(Unit)
        delay(50)
        assertEquals(SessionState.SignedIn("user-1"), auth.state.value)
    }

    @Test
    fun `sign-out runs every hook while the token works, even one that fails or hangs`() = test {
        store.tokens = SessionTokens(jwt(), "r")
        val c = controller(
            setOf(
                SignOutHook { calls += "push:${store.tokens != null}" },
                SignOutHook { throw IOException("offline") },
                SignOutHook { delay(10_000) },
                SignOutHook { deleted -> calls += "mala:$deleted" },
            ),
        )
        c.restore()
        c.logout()
        assertEquals(listOf("push:true", "mala:false"), calls)
        assertNull(store.tokens)
        assertEquals(SessionState.SignedOut, auth.state.value)
    }

    @Test
    fun `delete account signs out only once the backend deleted it`() = test {
        store.tokens = SessionTokens(jwt(), "r")
        val c = controller(setOf(SignOutHook { deleted -> calls += "hook:$deleted" }))
        c.restore()
        deleteError = IOException("offline")
        assertTrue(c.deleteAccount() is Outcome.Error)
        assertEquals(SessionState.SignedIn("user-1"), auth.state.value)
        deleteError = null
        assertTrue(c.deleteAccount() is Outcome.Success)
        assertEquals(listOf("delete", "delete", "hook:true"), calls)
        assertEquals(SessionState.SignedOut, auth.state.value)
    }
}
