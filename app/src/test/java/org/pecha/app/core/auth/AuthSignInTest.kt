package org.pecha.app.core.auth

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Ported from the sign-in, phone and guest-to-account groups of Flutter test/features/auth/auth_service_test.dart. */
class AuthSignInTest {
    private val store = FakeSessionTokenStore()
    private val api = FakeTokenApi()
    private val keys = FakeGuestKeys()
    private val prefs = FakeAuthPrefs()
    private val signIn = FakeFirebaseSignIn()
    private val auth = AuthService(store, api, keys, prefs, firebase = signIn)

    private val session = SessionTokens(jwt(tag = "session"), "refresh-1")
    private val other = SessionTokens(jwt(tag = "other"), "refresh-other")

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(5_000) { block() } }

    private suspend fun until(condition: () -> Boolean) {
        while (!condition()) delay(5)
    }

    private suspend fun expectCode(code: String?, block: suspend () -> Unit): AuthException {
        try {
            block()
        } catch (e: AuthException) {
            assertEquals(e.message, code, e.code)
            return e
        }
        fail("expected AuthException($code)")
        throw AssertionError()
    }

    // ---- sign-in

    @Test
    fun `Google exchanges the Firebase token and stores the session`() = test {
        api.exchangeResults += session
        assertEquals(session, auth.loginWithGoogle(TestHost))
        assertEquals(session, store.tokens)
        assertEquals(Triple("firebase-google", "Tenzin", "Dolma"), api.exchanges.single())
        assertEquals("google", prefs.string(AuthPrefs.SIGN_IN_METHOD))
        assertEquals("google", prefs.string(AuthPrefs.LAST_SIGN_IN_METHOD))
        assertEquals(SessionState.SignedIn("user-1"), auth.state.value)
        assertEquals("user-1", prefs.currentUserId)
    }

    @Test
    fun `phone records its own sign-in method`() = test {
        api.exchangeResults += session
        auth.loginWithPhoneCode("v-1", "123456")
        assertEquals("phone", prefs.string(AuthPrefs.SIGN_IN_METHOD))
        assertEquals("firebase-phone", api.exchanges.last().first)
    }

    @Test
    fun `a cancelled sign-in stores nothing`() = test {
        signIn.google = FirebaseSignInException(FirebaseSignInException.CANCELLED)
        expectCode(AuthService.CANCELLED) { auth.loginWithGoogle(TestHost) }
        assertNull(store.tokens)
        assertTrue(api.exchanges.isEmpty())
    }

    @Test
    fun `a Firebase error keeps its code for the screen to word`() = test {
        signIn.smsCode = FirebaseSignInException("invalid-verification-code")
        expectCode("invalid-verification-code") { auth.loginWithPhoneCode("v-1", "000000") }
    }

    @Test
    fun `the provider's own words are kept for the logs`() = test {
        signIn.google = FirebaseSignInException("google-reauth-failed", "[16] Account reauth failed.")
        val e = expectCode("google-reauth-failed") { auth.loginWithGoogle(TestHost) }
        assertTrue(e.message!!.contains("[16] Account reauth failed."))
    }

    @Test
    fun `a refused exchange reports its status, and offline is network`() = test {
        api.exchangeResults += AuthApiException(403, "not verified")
        expectCode("http_403") { auth.loginWithGoogle(TestHost) }
        api.exchangeResults += IOException("offline")
        expectCode(AuthService.NETWORK) { auth.loginWithGoogle(TestHost) }
        assertNull(store.tokens)
    }

    @Test
    fun `an account taken during sign-in is exchanged once more`() = test {
        api.exchangeResults += AuthApiException(409, AuthTokenApi.ACCOUNT_TAKEN_DURING_SIGN_IN)
        api.exchangeResults += session
        auth.loginWithGoogle(TestHost)
        assertEquals(2, api.exchanges.size)
        assertEquals(session, store.tokens)
    }

    // ---- a new account the provider shared no full name for

    @Test
    fun `phone - created with the placeholder, without asking`() = test {
        api.exchangeResults += ProfileNamesRequiredException()
        api.exchangeResults += session
        auth.loginWithPhoneCode("v-1", "123456")
        assertEquals(
            listOf(Triple("firebase-phone", null, null), Triple("firebase-phone", "WeBuddhist", "User")),
            api.exchanges,
        )
        assertEquals(session, store.tokens)
    }

    @Test
    fun `Google with a single name - that name stands for both`() = test {
        signIn.google = FirebaseProof("firebase-google", "Tenzin")
        api.exchangeResults += ProfileNamesRequiredException()
        api.exchangeResults += session
        auth.loginWithGoogle(TestHost)
        assertEquals(Triple("firebase-google", "Tenzin", "Tenzin"), api.exchanges.last())
    }

    @Test
    fun `an existing account is never sent a made-up name`() = test {
        signIn.google = FirebaseProof("firebase-google")
        api.exchangeResults += session
        auth.loginWithGoogle(TestHost)
        assertEquals(Triple("firebase-google", null, null), api.exchanges.single())
    }

    @Test
    fun `still refused with names filled in - a failure, not a loop`() = test {
        api.exchangeResults += ProfileNamesRequiredException()
        api.exchangeResults += ProfileNamesRequiredException()
        expectCode("http_422") { auth.loginWithGoogle(TestHost) }
        assertEquals(2, api.exchanges.size)
        assertNull(store.tokens)
    }

    // ---- a sign-in the person left

    @Test
    fun `an exchange that answers late does not replace a newer sign-in`() = test {
        val pending = CompletableDeferred<SessionTokens>()
        api.exchangeResults += pending
        val first = async(Dispatchers.Default) { runCatching { auth.loginWithGoogle(TestHost) } }
        until { api.exchanges.size == 1 }
        api.exchangeResults += other
        auth.loginWithPhoneCode("v-1", "123456")
        pending.complete(session)
        assertEquals(AuthService.CANCELLED, (first.await().exceptionOrNull() as AuthException).code)
        assertEquals(other, store.tokens)
        assertEquals("phone", prefs.string(AuthPrefs.SIGN_IN_METHOD))
    }

    @Test
    fun `nor is its retry with filled-in names sent`() = test {
        val pending = CompletableDeferred<SessionTokens>()
        api.exchangeResults += pending
        val first = async(Dispatchers.Default) { runCatching { auth.loginWithGoogle(TestHost) } }
        until { api.exchanges.size == 1 }
        api.exchangeResults += other
        auth.loginWithPhoneCode("v-1", "123456")
        pending.completeExceptionally(ProfileNamesRequiredException())
        assertEquals(AuthService.CANCELLED, (first.await().exceptionOrNull() as AuthException).code)
        assertEquals(2, api.exchanges.size)
    }

    @Test
    fun `signing out drops an exchange still on the wire`() = test {
        val pending = CompletableDeferred<SessionTokens>()
        api.exchangeResults += pending
        val login = async(Dispatchers.Default) { runCatching { auth.loginWithGoogle(TestHost) } }
        until { api.exchanges.size == 1 }
        auth.localLogout()
        pending.complete(session)
        assertTrue(login.await().exceptionOrNull() is AuthException)
        assertNull(store.tokens)
    }

    // ---- phone

    @Test
    fun `a sent code returns what the code step needs`() = test {
        val start = auth.requestPhoneCode(TestHost, "+919876543210") as AuthService.PhoneLoginStart.CodeSent
        assertEquals("v-1", start.verificationId)
        assertEquals(7, start.resendToken?.raw)
        assertEquals(listOf("+919876543210"), signIn.verified)
        assertNull(store.tokens)
    }

    @Test
    fun `a resend passes the token from the first request`() = test {
        val token = PhoneResendToken(7)
        auth.requestPhoneCode(TestHost, "+919876543210", token)
        assertSame(token, signIn.lastResendToken)
    }

    @Test
    fun `a number Android verified without a code signs in at once`() = test {
        signIn.phoneStart = PhoneVerificationStart.AutoVerified(FirebaseProof("firebase-auto"))
        api.exchangeResults += session
        val start = auth.requestPhoneCode(TestHost, "+919876543210") as AuthService.PhoneLoginStart.SignedIn
        assertEquals(session, start.tokens)
        assertNotNull(store.tokens)
    }

    @Test
    fun `Android reading the SMS signs in without a typed code`() = test {
        val sms = CompletableDeferred<FirebaseProof?>()
        signIn.phoneStart = PhoneVerificationStart.CodeSent("v-1", null, sms)
        api.exchangeResults += session
        val start = auth.requestPhoneCode(TestHost, "+919876543210") as AuthService.PhoneLoginStart.CodeSent
        assertNull(store.tokens)
        sms.complete(FirebaseProof("firebase-auto"))
        assertEquals(session, start.autoSignIn!!.await())
        assertEquals("firebase-auto", api.exchanges.single().first)
        assertEquals("phone", prefs.string(AuthPrefs.SIGN_IN_METHOD))
    }

    @Test
    fun `a code typed first wins - the late automatic sign-in is dropped`() = test {
        val sms = CompletableDeferred<FirebaseProof?>()
        signIn.phoneStart = PhoneVerificationStart.CodeSent("v-1", null, sms)
        val start = auth.requestPhoneCode(TestHost, "+919876543210") as AuthService.PhoneLoginStart.CodeSent
        api.exchangeResults += session
        auth.loginWithPhoneCode("v-1", "123456")
        sms.complete(FirebaseProof("firebase-auto"))
        assertNull(start.autoSignIn!!.await())
        assertEquals(session, store.tokens)
    }

    @Test
    fun `a code typed while Android is signing in with it joins that sign-in`() = test {
        val sms = CompletableDeferred<FirebaseProof?>()
        signIn.phoneStart = PhoneVerificationStart.CodeSent("v-1", null, sms)
        val start = auth.requestPhoneCode(TestHost, "+919876543210") as AuthService.PhoneLoginStart.CodeSent
        val held = CompletableDeferred<SessionTokens>()
        api.exchangeResults += held
        sms.complete(FirebaseProof("firebase-auto"))
        until { api.exchanges.size == 1 }
        val typed = async(Dispatchers.Default) { auth.loginWithPhoneCode("v-1", "123456") }
        delay(50)
        held.complete(session)
        assertEquals(session, typed.await())
        assertNull(start.autoSignIn!!.await())
        assertEquals("firebase-auto", api.exchanges.single().first)
        assertEquals(0, signIn.smsCodeSignIns)
    }

    @Test
    fun `a mistyped code is forgotten, so the right one is tried`() = test {
        auth.requestPhoneCode(TestHost, "+919876543210")
        signIn.smsCode = FirebaseSignInException("invalid-verification-code")
        expectCode("invalid-verification-code") { auth.loginWithPhoneCode("v-1", "000000") }
        signIn.smsCode = FirebaseProof("firebase-phone")
        api.exchangeResults += session
        assertEquals(session, auth.loginWithPhoneCode("v-1", "123456"))
        assertEquals(2, signIn.smsCodeSignIns)
    }

    @Test
    fun `leaving the code screen drops a late automatic sign-in`() = test {
        val sms = CompletableDeferred<FirebaseProof?>()
        signIn.phoneStart = PhoneVerificationStart.CodeSent("v-1", null, sms)
        val start = auth.requestPhoneCode(TestHost, "+919876543210") as AuthService.PhoneLoginStart.CodeSent
        auth.cancelPhoneSignIn()
        api.exchangeResults += session
        sms.complete(FirebaseProof("firebase-auto"))
        assertNull(start.autoSignIn!!.await())
        assertNull(store.tokens)
    }

    @Test
    fun `no SMS read - nothing happens`() = test {
        signIn.phoneStart = PhoneVerificationStart.CodeSent("v-1", null, CompletableDeferred<FirebaseProof?>().apply { complete(null) })
        val start = auth.requestPhoneCode(TestHost, "+919876543210") as AuthService.PhoneLoginStart.CodeSent
        assertNull(start.autoSignIn!!.await())
        assertTrue(api.exchanges.isEmpty())
    }

    @Test
    fun `an automatic sign-in the backend refuses leaves the code screen`() = test {
        signIn.phoneStart = PhoneVerificationStart.CodeSent("v-1", null, CompletableDeferred<FirebaseProof?>(FirebaseProof("firebase-auto")))
        api.exchangeResults += AuthApiException(503, null)
        val start = auth.requestPhoneCode(TestHost, "+919876543210") as AuthService.PhoneLoginStart.CodeSent
        assertNull(start.autoSignIn!!.await())
        assertNull(store.tokens)
    }

    @Test
    fun `a number Firebase refuses reports why`() = test {
        signIn.phoneStart = FirebaseSignInException("invalid-phone-number")
        expectCode("invalid-phone-number") { auth.requestPhoneCode(TestHost, "+1") }
    }

    // ---- a guest signing in

    private val guestTokens = SessionTokens(jwt(tag = "guest"), "guest-refresh")

    private suspend fun signInAsGuest() {
        api.guestResults += GuestSession("user-1", true, guestTokens)
        auth.loginAsGuest("Tashi")
    }

    @Test
    fun `signing in sends the guest token, and the guest flags go`() = test {
        signInAsGuest()
        api.exchangeResults += session
        auth.loginWithGoogle(TestHost)
        assertEquals(guestTokens.accessToken, api.exchangeGuestTokens.single())
        assertEquals(session, store.tokens)
        assertFalse(prefs.isGuestAccount)
        assertFalse(prefs.isGuestMode)
        assertEquals(1, keys.clears)
    }

    @Test
    fun `a sign-in without a guest sends no guest token and keeps the device key`() = test {
        api.exchangeResults += session
        auth.loginWithGoogle(TestHost)
        assertNull(api.exchangeGuestTokens.single())
        assertEquals(0, keys.clears)
    }

    @Test
    fun `a guest whose token could not be sent keeps the device key`() = test {
        api.guestResults += GuestSession("g-1", true, SessionTokens(jwt(-3600), "guest-refresh"))
        auth.loginAsGuest("Tashi")
        api.refreshResults += AuthApiException(500, "unwell")
        api.exchangeResults += session
        var sends = 0
        auth.beforeGuestSignIn = { sends++ }
        auth.loginWithGoogle(TestHost)
        assertNull(api.exchangeGuestTokens.single())
        assertEquals(0, keys.clears)
        assertEquals(0, sends)
        assertEquals(session, store.tokens)
    }

    @Test
    fun `a device key that cannot be forgotten does not stop the sign-in`() = test {
        signInAsGuest()
        keys.clearError = IllegalStateException("keystore locked")
        api.exchangeResults += session
        assertEquals(session, auth.loginWithGoogle(TestHost))
        assertEquals(session, store.tokens)
    }

    @Test
    fun `a guest sends what the phone holds before the exchange`() = test {
        signInAsGuest()
        api.exchangeResults += session
        val seen = mutableListOf<String?>()
        auth.beforeGuestSignIn = {
            seen += store.tokens?.accessToken
            assertTrue(api.exchanges.isEmpty())
        }
        auth.loginWithGoogle(TestHost)
        assertEquals(listOf(guestTokens.accessToken), seen)
    }

    @Test
    fun `the guest session ending during the send does not cancel the sign-in`() = test {
        signInAsGuest()
        api.exchangeResults += session
        auth.beforeGuestSignIn = { auth.endGuestAccount() }
        assertEquals(session, auth.loginWithGoogle(TestHost))
        assertNull(api.exchangeGuestTokens.single())
        assertEquals(0, keys.clears)
    }

    @Test
    fun `a guest session renewed during the send carries the new token`() = test {
        signInAsGuest()
        api.exchangeResults += session
        val renewed = SessionTokens(jwt(tag = "renewed"), "guest-refresh-2")
        auth.beforeGuestSignIn = { store.tokens = renewed }
        auth.loginWithGoogle(TestHost)
        assertEquals(renewed.accessToken, api.exchangeGuestTokens.single())
    }

    @Test
    fun `sending guest data that hangs does not stop the sign-in`() = test {
        signInAsGuest()
        api.exchangeResults += session
        auth.beforeGuestSignInTimeoutMillis = 50
        auth.beforeGuestSignIn = { delay(10_000) }
        assertEquals(session, auth.loginWithGoogle(TestHost))
    }

    @Test
    fun `a guest signing in to an existing account is told once`() = test {
        signInAsGuest()
        api.exchangeResults += SessionTokens(jwt(sub = "u-2"), "r-2")
        auth.loginWithGoogle(TestHost)
        assertTrue(auth.takeGuestMergedIntoAccount())
        assertFalse(auth.takeGuestMergedIntoAccount())
    }

    @Test
    fun `a guest who became a new account, or an unreadable token, tells nothing`() = test {
        signInAsGuest()
        api.exchangeResults += session
        auth.loginWithGoogle(TestHost)
        assertFalse(auth.takeGuestMergedIntoAccount())
        signInAsGuest()
        api.exchangeResults += SessionTokens("not-a-jwt", "r-2")
        auth.loginWithGoogle(TestHost)
        assertFalse(auth.takeGuestMergedIntoAccount())
    }

    @Test
    fun `the account signed in when sign-in moved from Auth0 keeps its old local id`() = test {
        prefs.putString(AuthPrefs.LEGACY_AUTH0_BACKEND_USER_ID, "user-1")
        prefs.putString(AuthPrefs.LEGACY_AUTH0_USER_ID, "auth0|abc")
        api.exchangeResults += session
        auth.loginWithGoogle(TestHost)
        assertEquals("auth0|abc", prefs.currentUserId)
        assertEquals(SessionState.SignedIn("auth0|abc"), auth.state.value)
    }

    @Test
    fun `logout forgets the Google account`() = test {
        auth.localLogout()
        until { signIn.providerSignOuts == 1 }
    }
}
