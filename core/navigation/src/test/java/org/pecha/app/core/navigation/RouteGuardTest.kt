package org.pecha.app.core.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Flutter `RouteGuard` branch by branch, and `app_routes_test`. */
class RouteGuardTest {
    private var pending: String? = null

    private fun go(path: String, state: GuardState, location: String = path) =
        RouteGuard.redirect(path, state, { pending }, { pending = it }, location)

    private val loading = GuardState(loading = true, loggedIn = false, guestAccount = false, guest = false, onboarded = null)
    private val signedOut = loading.copy(loading = false)
    private val localGuest = signedOut.copy(guest = true)
    private val account = signedOut.copy(loggedIn = true, onboarded = true)
    private val guestAccount = signedOut.copy(loggedIn = true, guestAccount = true)

    @Test
    fun `loading shows the splash wherever you were going`() {
        assertEquals(AppRoutes.SPLASH, go(AppRoutes.HOME, loading))
        assertEquals(AppRoutes.SPLASH, go(AppRoutes.LOGIN, loading))
    }

    @Test
    fun `signed out goes from the splash to login, and remembers where it was going`() {
        assertEquals(AppRoutes.LOGIN, go(AppRoutes.SPLASH, signedOut))
        assertNull(go(AppRoutes.LOGIN, signedOut))
        assertNull(pending)
        assertEquals(AppRoutes.LOGIN, go("/home/series/:id", signedOut, "/home/series/42"))
        assertEquals("/home/series/42", pending)
        assertNull(go(AppRoutes.GET_APP, signedOut))
    }

    @Test
    fun `signing in resumes the pending route once, then home`() {
        pending = "/home/series/42"
        assertEquals("/home/series/42", go(AppRoutes.LOGIN, account))
        assertNull(pending)
        assertEquals(AppRoutes.HOME, go(AppRoutes.LOGIN, account))
        assertEquals(AppRoutes.HOME, go(AppRoutes.SPLASH, account))
        assertNull(go(AppRoutes.MALA, account))
    }

    @Test
    fun `an account that has not been onboarded goes to onboarding, except from login`() {
        val new = account.copy(onboarded = false)
        assertEquals(AppRoutes.ONBOARDING, go(AppRoutes.HOME, new))
        assertEquals(AppRoutes.ONBOARDING, go(AppRoutes.SPLASH, new))
        assertNull(go(AppRoutes.ONBOARDING, new))
        // From login the pending route or home, which then redirects to onboarding.
        assertEquals(AppRoutes.HOME, go(AppRoutes.LOGIN, new))
    }

    @Test
    fun `unknown onboarding fails open, and onboarding leads home once done or unknown`() {
        val unknown = account.copy(onboarded = null)
        assertNull(go(AppRoutes.HOME, unknown))
        assertEquals(AppRoutes.HOME, go(AppRoutes.ONBOARDING, unknown))
        assertEquals(AppRoutes.HOME, go(AppRoutes.ONBOARDING, account))
    }

    @Test
    fun `a guest account skips onboarding and is not limited to guest routes`() {
        assertNull(go(AppRoutes.HOME, guestAccount.copy(onboarded = false)))
        assertEquals(AppRoutes.HOME, go(AppRoutes.ONBOARDING, guestAccount))
        assertNull(go(AppRoutes.MALA, guestAccount))
    }

    @Test
    fun `a local guest skips onboarding and login, and is sent home from account routes`() {
        assertEquals(AppRoutes.HOME, go(AppRoutes.LOGIN, localGuest))
        assertEquals(AppRoutes.HOME, go(AppRoutes.SPLASH, localGuest))
        assertEquals(AppRoutes.HOME, go(AppRoutes.ONBOARDING, localGuest))
        assertEquals(AppRoutes.HOME, go(AppRoutes.MALA, localGuest))
        assertEquals(AppRoutes.HOME, go(AppRoutes.TIMERS, localGuest))
        assertNull(go("/home/series/:id", localGuest))
        assertNull(go("/practice/edit-routine", localGuest))
    }

    @Test
    fun `settings and its information screens are open to guests`() {
        listOf("/home/settings", AppRoutes.ABOUT, AppRoutes.LEGAL, AppRoutes.TERMS_OF_SERVICE, AppRoutes.PRIVACY_POLICY)
            .forEach { assertTrue(it, AppRoutes.isGuestAccessible(it)) }
    }

    @Test
    fun `login-gated settings destinations stay closed`() {
        assertFalse(AppRoutes.isGuestAccessible(AppRoutes.PROFILE))
        assertFalse(AppRoutes.isGuestAccessible(AppRoutes.DELETE_ACCOUNT))
    }

    @Test
    fun `timers are blocked although under home, by segment only`() {
        assertFalse(AppRoutes.isGuestAccessible(AppRoutes.TIMERS))
        assertFalse(AppRoutes.isGuestAccessible("${AppRoutes.TIMERS}/new"))
        assertTrue(AppRoutes.isGuestAccessible("/home/timersx"))
        assertTrue(AppRoutes.isGuestAccessible(AppRoutes.CALENDAR))
    }

    @Test
    fun `group chat is not for guests`() {
        assertFalse(AppRoutes.isGuestAccessible(AppRoutes.GROUP_CHAT))
        assertFalse(AppRoutes.isGuestAccessible(AppRoutes.groupChatPath("abc")))
    }

    @Test
    fun `locations resolve to their route, literal segments first`() {
        assertEquals("/home/series/:id", AppRoutes.routeOf("/home/series/42?x=1")?.pattern)
        assertEquals("/home/group-events", AppRoutes.routeOf("/home/group-events")?.pattern)
        assertEquals("/home/group/:groupId", AppRoutes.routeOf("/home/group/g1")?.pattern)
        assertEquals(AppRoutes.GROUP_EVENT, AppRoutes.routeOf("/home/events/e1")?.pattern)
        assertEquals("/home/events/:eventId/collection", AppRoutes.routeOf("/home/events/e1/collection")?.pattern)
        assertNull(AppRoutes.routeOf("/nowhere"))
    }

    @Test
    fun `the bottom bar shows on shell pages but not timers or root pages`() {
        assertTrue(AppRoutes.showsBottomBar(AppRoutes.route(AppRoutes.HOME)))
        assertTrue(AppRoutes.showsBottomBar(AppRoutes.route(AppRoutes.ABOUT)))
        assertFalse(AppRoutes.showsBottomBar(AppRoutes.route(AppRoutes.TIMERS)))
        assertFalse(AppRoutes.showsBottomBar(AppRoutes.route("/home/series/:id")))
        assertFalse(AppRoutes.showsBottomBar(AppRoutes.route(AppRoutes.LOGIN)))
    }

    @Test
    fun `every pattern is unique`() {
        assertEquals(AppRoutes.all.size, AppRoutes.all.map { it.pattern }.toSet().size)
    }

    // Space entry links (#1274), from Flutter route_guard_test.
    private val entry = "/home/events/evt1?from=deep_link"

    private fun goEntry(path: String, state: GuardState, location: String = path) =
        RouteGuard.redirect(path, state, { pending }, { pending = it }, location, spaceEntryLocation = entry)

    @Test
    fun `a space entry link keeps a signed-out user on its event page`() {
        assertNull(goEntry(AppRoutes.GROUP_EVENT, signedOut, entry))
        // Without one, the event page needs an account.
        assertEquals(AppRoutes.LOGIN, go(AppRoutes.GROUP_EVENT, signedOut, entry))
    }

    @Test
    fun `a new account stays on the space entry event page, and login or onboarding lead to it`() {
        val newAccount = account.copy(onboarded = false)
        assertNull(goEntry(AppRoutes.GROUP_EVENT, newAccount, entry))
        assertEquals(entry, goEntry(AppRoutes.LOGIN, newAccount))
        assertEquals(entry, goEntry(AppRoutes.ONBOARDING, newAccount))
        assertEquals(entry, goEntry(AppRoutes.SPLASH, newAccount))
        // Elsewhere, onboarding first; from there to the event.
        assertEquals(AppRoutes.ONBOARDING, goEntry(AppRoutes.HOME, newAccount))
    }

    @Test
    fun `a guest at login is not sent to the space entry event page`() {
        assertEquals(AppRoutes.HOME, goEntry(AppRoutes.LOGIN, localGuest))
    }
}
