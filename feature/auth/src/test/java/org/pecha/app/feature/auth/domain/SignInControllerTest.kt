package org.pecha.app.feature.auth.domain

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.auth.AuthException
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.PhoneResendToken
import org.pecha.app.core.auth.SignInHost

@OptIn(ExperimentalCoroutinesApi::class)
class SignInControllerTest {
    private object Host : SignInHost

    private class Backend : SignInBackend {
        var googleResult: suspend () -> Unit = {}
        var guestResult: suspend (String?) -> Unit = {}
        var last: String? = null
        var merged = false
        var localGuest = false

        override suspend fun signInWithGoogle(host: SignInHost) {
            googleResult()
            last = "google"
        }

        override suspend fun requestPhoneCode(host: SignInHost, phoneNumber: String, resendToken: PhoneResendToken?) =
            PhoneCodeStart.CodeSent("v", null, null)

        override suspend fun verifyPhoneCode(verificationId: String, code: String) {
            if (code != "123456") throw AuthException("bad", "invalid-verification-code")
            last = "phone"
        }

        override fun cancelPhoneSignIn() = Unit

        override suspend fun startGuestAccount(name: String?) = guestResult(name)

        override suspend fun continueAsGuest() {
            localGuest = true
        }

        override suspend fun lastSignInMethod() = last

        override fun takeGuestMergedIntoAccount() = merged.also { merged = false }
    }

    private val backend = Backend()

    @Test
    fun `google shows the spinner, then the last used method`() = runTest(UnconfinedTestDispatcher()) {
        val c = SignInController(backend, backgroundScope)
        val gate = CompletableDeferred<Unit>()
        backend.googleResult = { gate.await() }
        val job = async { c.signInWithGoogle(Host) }
        assertTrue(c.signingIn.value)
        gate.complete(Unit)
        job.await()
        assertFalse(c.signingIn.value)
        assertNull(c.loginError.value)
        assertEquals("google", c.lastSignInMethod.value)
    }

    @Test
    fun `a failed google sign-in says why, a cancelled one says nothing`() = runTest(UnconfinedTestDispatcher()) {
        val c = SignInController(backend, backgroundScope)
        backend.googleResult = { throw AuthException("x", AuthService.NETWORK) }
        c.signInWithGoogle(Host)
        assertEquals(LoginFailureReason.Network, c.loginError.value)
        backend.googleResult = { throw AuthException("x", AuthService.CANCELLED) }
        c.signInWithGoogle(Host)
        assertNull(c.loginError.value)
    }

    @Test
    fun `a wrong code is the screen's to show, the right one signs in`() = runTest(UnconfinedTestDispatcher()) {
        val c = SignInController(backend, backgroundScope)
        assertEquals(LoginFailureReason.InvalidCode, c.verifyPhoneCode("v", "000000"))
        assertNull(c.verifyPhoneCode("v", "123456"))
        assertEquals("phone", c.lastSignInMethod.value)
    }

    @Test
    fun `a cancelled sign-in never leaves the spinner up`() = runTest(UnconfinedTestDispatcher()) {
        val c = SignInController(backend, backgroundScope)
        backend.guestResult = { CompletableDeferred<Unit>().await() }
        val guest = async { c.startGuestAccount() }
        assertTrue(c.signingIn.value)
        guest.cancel()
        assertFalse(c.signingIn.value)
        backend.googleResult = { CompletableDeferred<Unit>().await() }
        val google = async { c.signInWithGoogle(Host) }
        assertTrue(c.signingIn.value)
        google.cancel()
        assertFalse(c.signingIn.value)
    }

    @Test
    fun `a guest needs a name the first time`() = runTest(UnconfinedTestDispatcher()) {
        val c = SignInController(backend, backgroundScope)
        backend.guestResult = { if (it == null) throw AuthException("x", AuthService.GUEST_NAME_REQUIRED_CODE) }
        assertEquals(LoginFailureReason.GuestNameRequired, c.startGuestAccount())
        assertFalse(c.signingIn.value)
        assertNull(c.startGuestAccount("Tenzin"))
    }

    @Test
    fun `a guest merged into an existing account is told once`() = runTest(UnconfinedTestDispatcher()) {
        val c = SignInController(backend, backgroundScope)
        var notes = 0
        backgroundScope.async { c.guestMerged.collect { notes++ } }
        backend.merged = true
        c.signInWithGoogle(Host)
        c.signInWithGoogle(Host)
        assertEquals(1, notes)
    }

    @Test
    fun `failure reasons follow Flutter's codes`() {
        fun r(code: String?) = LoginFailureReason.of(AuthException("x", code))
        assertEquals(LoginFailureReason.InvalidPhoneNumber, r("invalid-phone-number"))
        assertEquals(LoginFailureReason.CodeExpired, r("session-expired"))
        assertEquals(LoginFailureReason.TooManyRequests, r("quota-exceeded"))
        assertEquals(LoginFailureReason.Network, r("network-request-failed"))
        assertEquals(LoginFailureReason.EmailNotVerified, r("http_403"))
        assertEquals(LoginFailureReason.TooManyGuestSignups, r(AuthService.TOO_MANY_GUEST_SIGNUPS_CODE))
        assertEquals(LoginFailureReason.NotConfigured, r("not-configured"))
        assertEquals(LoginFailureReason.Unknown, r("http_500"))
        assertEquals(LoginFailureReason.Unknown, LoginFailureReason.of(IllegalStateException()))
    }

    @Test
    fun `last used matches by method`() {
        assertTrue(SignInMethod.isLastUsed("phone", SignInMethod.PHONE))
        assertFalse(SignInMethod.isLastUsed(null, SignInMethod.GOOGLE))
        assertFalse(SignInMethod.isLastUsed("apple", SignInMethod.GOOGLE))
    }
}
