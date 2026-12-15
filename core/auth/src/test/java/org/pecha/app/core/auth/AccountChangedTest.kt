package org.pecha.app.core.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.auth.SessionState.GuestAccount
import org.pecha.app.core.auth.SessionState.Loading
import org.pecha.app.core.auth.SessionState.LocalGuest
import org.pecha.app.core.auth.SessionState.SignedIn
import org.pecha.app.core.auth.SessionState.SignedOut

/** When the signed-in responses in the HTTP cache must go (Flutter `user_session_bootstrap`). */
class AccountChangedTest {
    @Test
    fun `signing in or out changes the account`() {
        assertTrue(accountChanged(SignedOut, SignedIn("u1")))
        assertTrue(accountChanged(SignedIn("u1"), SignedOut))
        assertTrue(accountChanged(LocalGuest, GuestAccount("g")))
        assertTrue(accountChanged(Loading, SignedIn("u1")))
    }

    @Test
    fun `a guest account becoming a full one, or another account, changes it`() {
        assertTrue(accountChanged(GuestAccount("g"), SignedIn("g")))
        assertTrue(accountChanged(SignedIn("u1"), SignedIn("u2")))
    }

    @Test
    fun `nothing signed in on either side, or the same account, does not`() {
        assertFalse(accountChanged(SignedOut, LocalGuest))
        assertFalse(accountChanged(Loading, SignedOut))
        assertFalse(accountChanged(SignedIn("u1"), SignedIn("u1")))
    }
}
