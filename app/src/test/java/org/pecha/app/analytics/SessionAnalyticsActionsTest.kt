package org.pecha.app.analytics

import org.junit.Assert.assertEquals
import org.junit.Test
import org.pecha.app.analytics.SessionAnalyticsAction.Identify
import org.pecha.app.analytics.SessionAnalyticsAction.MarkGuest
import org.pecha.app.analytics.SessionAnalyticsAction.Reset
import org.pecha.app.core.auth.SessionState

class SessionAnalyticsActionsTest {
    @Test
    fun `a restored session identifies without person properties`() {
        assertEquals(listOf(Identify("u1", isGuest = false, login = false)), sessionAnalyticsActions(SessionState.Loading, SessionState.SignedIn("u1")))
        assertEquals(listOf(Identify("g1", isGuest = true, login = false)), sessionAnalyticsActions(SessionState.Loading, SessionState.GuestAccount("g1")))
    }

    @Test
    fun `signing in identifies as a login`() {
        assertEquals(listOf(Identify("u1", isGuest = false, login = true)), sessionAnalyticsActions(SessionState.SignedOut, SessionState.SignedIn("u1")))
        assertEquals(listOf(Identify("u1", isGuest = false, login = true)), sessionAnalyticsActions(SessionState.LocalGuest, SessionState.SignedIn("u1")))
    }

    @Test
    fun `a guest account signing into another account resets before identifying`() {
        assertEquals(listOf(Reset, Identify("u1", isGuest = false, login = true)), sessionAnalyticsActions(SessionState.GuestAccount("g1"), SessionState.SignedIn("u1")))
        assertEquals(listOf(Reset, Identify("u2", isGuest = false, login = true)), sessionAnalyticsActions(SessionState.SignedIn("u1"), SessionState.SignedIn("u2")))
    }

    @Test
    fun `a guest account upgraded under the same id is identified without a reset`() {
        assertEquals(listOf(Identify("g1", isGuest = false, login = true)), sessionAnalyticsActions(SessionState.GuestAccount("g1"), SessionState.SignedIn("g1")))
    }

    @Test
    fun `the same session again does nothing`() {
        assertEquals(emptyList<SessionAnalyticsAction>(), sessionAnalyticsActions(SessionState.SignedIn("u1"), SessionState.SignedIn("u1")))
    }

    @Test
    fun `an account without a known user id is not identified`() {
        assertEquals(emptyList<SessionAnalyticsAction>(), sessionAnalyticsActions(SessionState.Loading, SessionState.SignedIn(null)))
    }

    @Test
    fun `signing out resets, and a local guest is marked`() {
        assertEquals(listOf(Reset), sessionAnalyticsActions(SessionState.SignedIn("u1"), SessionState.SignedOut))
        assertEquals(listOf(Reset, MarkGuest), sessionAnalyticsActions(SessionState.SignedIn("u1"), SessionState.LocalGuest))
        assertEquals(listOf(MarkGuest), sessionAnalyticsActions(SessionState.Loading, SessionState.LocalGuest))
    }

    @Test
    fun `nobody signed in, before or after, does nothing`() {
        assertEquals(emptyList<SessionAnalyticsAction>(), sessionAnalyticsActions(SessionState.Loading, SessionState.SignedOut))
        assertEquals(emptyList<SessionAnalyticsAction>(), sessionAnalyticsActions(null, SessionState.Loading))
    }
}
