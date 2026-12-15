package org.pecha.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.navigation.navDestinationOf
import org.pecha.app.core.navigation.navPathOf
import org.pecha.app.core.navigation.navTargetOf
import org.pecha.app.core.navigation.parseQuery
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
    fun `a location's query reaches its screen`() {
        assertEquals("reader/{textId}?wbQuery={wbQuery}", navDestinationOf("/reader/:textId"))
        assertEquals("reader/t1", navTargetOf("/reader/t1"))
        val target = navTargetOf("/reader/t1?segment=s9&from=deep_link")
        assertEquals("reader/t1?wbQuery=segment%3Ds9%26from%3Ddeep_link", target)
        // Navigation decodes the argument once; the screen reads the pairs.
        val arrived = java.net.URLDecoder.decode(target.substringAfter("wbQuery="), "UTF-8")
        assertEquals(mapOf("segment" to "s9", "from" to "deep_link"), parseQuery(arrived))
        assertEquals(mapOf("poemId" to "a b"), parseQuery("poemId=a%20b"))
        assertEquals(emptyMap<String, String>(), parseQuery(null))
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
