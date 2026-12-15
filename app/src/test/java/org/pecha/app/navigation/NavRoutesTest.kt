package org.pecha.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.navigation.navPathOf
import org.pecha.app.core.navigation.navRouteOf
import org.pecha.app.feature.onboarding.domain.Onboarding

class NavRoutesTest {
    @Test
    fun `patterns and locations map to Navigation Compose routes`() {
        assertEquals("home/series/{id}", navRouteOf("/home/series/:id"))
        assertEquals("home/group/{groupId}/recitation-collections/{collectionId}", navRouteOf("/home/group/:groupId/recitation-collections/:collectionId"))
        assertEquals("home/series/42", navPathOf("/home/series/42?from=push"))
    }

    @Test
    fun `the guard sees a guest account as logged in, and onboarding only for full accounts`() {
        val unknown = Onboarding(done = false, checking = false)
        val guestAccount = guardStateOf(SessionState.GuestAccount("g"), unknown)
        assertTrue(guestAccount.loggedIn && guestAccount.guestAccount)
        assertNull(guestAccount.onboarded)
        val account = guardStateOf(SessionState.SignedIn("u"), unknown)
        assertEquals(false, account.onboarded)
        assertFalse(account.guest)
        assertTrue(guardStateOf(SessionState.LocalGuest, unknown).guest)
        assertTrue(guardStateOf(SessionState.Loading, unknown).loading)
    }

    @Test
    fun `the bar lists Learn second only when it is on, and tabs keep Flutter's indexes`() {
        assertEquals(listOf(MainTab.Home, MainTab.Practice, MainTab.Connect, MainTab.Me), MainTab.barOrder(false))
        assertEquals(listOf(MainTab.Home, MainTab.Learn, MainTab.Practice, MainTab.Connect, MainTab.Me), MainTab.barOrder(true))
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(MainTab.Home, MainTab.Practice, MainTab.Connect, MainTab.Me, MainTab.Learn).map { it.ordinal })
    }
}
