package org.pecha.app.core.deeplink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Flutter `deep_link_router_test` and `deep_link_router_analytics_test`. */
class DeepLinkRouterTest {
    private val nav = FakeNavigation()
    private val events = mutableListOf<DeepLinkOpened>()

    private fun route(
        url: String,
        source: String = "test",
        baseLocation: String? = null,
        planOpener: PlanOpener? = null,
        reelOpener: ((String) -> Unit)? = null,
        openAsBase: Boolean = false,
    ) = DeepLinkRouter.route(Link.parse(url)!!, nav, source, { events += it }, baseLocation, planOpener, reelOpener, openAsBase)

    @Test
    fun `an accumulator link puts its group beneath it and selects Connect`() {
        assertTrue(route("https://webuddhist.com/open/group-accumulator/acc-1?group=grp-1", baseLocation = "/home"))
        assertEquals(listOf("/home", "/home/group/grp-1?from=deep_link_parent", "/home/group-accumulator/acc-1"), nav.stack)
        assertEquals(DeepLinkRouter.CONNECT_TAB, nav.tab)
    }

    @Test
    fun `an accumulator link without its group opens on the base`() {
        route("https://webuddhist.com/open/group-accumulator/acc-2", baseLocation = "/home")
        assertEquals(listOf("/home", "/home/group-accumulator/acc-2"), nav.stack)
    }

    @Test
    fun `the space beneath a collection link is its parent`() {
        route("https://webuddhist.com/open/group/grp-1/recitation-collections/c1", baseLocation = "/home")
        assertEquals(listOf("/home", "/home/group/grp-1?from=deep_link_parent", "/home/group/grp-1/recitation-collections/c1"), nav.stack)
    }

    @Test
    fun `a group link opens the group page`() {
        assertTrue(route("https://webuddhist.com/open/group/grp-9", baseLocation = "/home"))
        assertEquals(listOf("/home", "/home/group/grp-9?from=deep_link"), nav.stack)
    }

    @Test
    fun `an event link pushes the event on top of the current screen`() {
        nav.push("/home/group/g1")
        route("https://webuddhist.com/open/events/ev-3")
        assertEquals(listOf("/home", "/home/group/g1", "/home/events/ev-3?from=deep_link"), nav.stack)
    }

    @Test
    fun `a webuddhist events link opens the event on top`() {
        assertTrue(route("webuddhist://events/ev-4?airbridge_referrer=x", source = "airbridge"))
        assertEquals(listOf("/home", "/home/events/ev-4?from=deep_link"), nav.stack)
    }

    @Test
    fun `openAsBase opens the event as the location, not on top`() {
        nav.push("/home/group/g1")
        route("webuddhist://events/ev-5?space=s1&lang=bo", source = "airbridge", openAsBase = true)
        assertEquals(listOf("/home/events/ev-5?from=deep_link"), nav.stack)
    }

    @Test
    fun `a webuddhist events link without an id opens home`() {
        assertTrue(route("webuddhist://events", source = "airbridge"))
        assertEquals(listOf("/home"), nav.stack)
    }

    @Test
    fun `a plan link hands the plan to the plan opener and pushes nothing`() {
        var opened: Triple<String, Int?, String?>? = null
        assertTrue(route("https://webuddhist.com/open/plan/plan-5", planOpener = { id, day, lang -> opened = Triple(id, day, lang) }))
        assertEquals(Triple("plan-5", null, null), opened)
        assertEquals(listOf("/home"), nav.stack)
    }

    @Test
    fun `a plan day link carries its day and language`() {
        var opened: Triple<String, Int?, String?>? = null
        route("https://webuddhist.com/open/plan/p-1/day/3?lang=bo", planOpener = { id, day, lang -> opened = Triple(id, day, lang) })
        assertEquals(Triple("p-1", 3, "bo"), opened)
    }

    @Test
    fun `without a plan opener a plan link opens My Practices`() {
        route("https://webuddhist.com/open/plan/p-1")
        assertEquals("/practice/my-practices", nav.top)
    }

    @Test
    fun `a poem link opens the poems viewer on the shared poem`() {
        route("https://webuddhist.com/open/poem/poem-7", baseLocation = "/home")
        assertEquals(listOf("/home", "/home/poems?poemId=poem-7"), nav.stack)
    }

    @Test
    fun `a reel link opens Home, then hands the reel to the opener, without picking a tab`() {
        var opened: String? = null
        assertTrue(route("https://webuddhist.com/open/reels/reel-9", baseLocation = "/home", reelOpener = { opened = it }))
        assertEquals(listOf("/home"), nav.stack)
        assertEquals("reel-9", opened)
        assertNull(nav.tab)
    }

    @Test
    fun `without a reel opener a reel link only opens Home`() {
        assertTrue(route("https://webuddhist.com/open/reels/reel-9"))
        assertEquals(listOf("/home"), nav.stack)
    }

    @Test
    fun `reader links open the text at the segment`() {
        route("https://webuddhist.com/open/reader/t1?segment=s9")
        assertEquals("/reader/t1?segment=s9&from=deep_link", nav.top)
        route("https://webuddhist.com/open/reader?textId=t2&segmentId=s3")
        assertEquals("/reader/t2?segment=s3&from=deep_link", nav.top)
        // Without a text it is Home.
        route("https://webuddhist.com/open/reader")
        assertEquals(listOf("/home"), nav.stack)
    }

    @Test
    fun `the more link and the scheme's more open the Me tab`() {
        route("https://webuddhist.com/open/more")
        assertEquals(DeepLinkRouter.ME_TAB, nav.tab)
        nav.tab = null
        route("webuddhist://more")
        assertEquals(DeepLinkRouter.ME_TAB, nav.tab)
        assertEquals(listOf("/home"), nav.stack)
    }

    @Test
    fun `scheme hosts open their pages, unknown ones Home`() {
        route("webuddhist://practice")
        assertEquals(listOf("/practice"), nav.stack)
        route("webuddhist://profile")
        assertEquals(listOf("/profile"), nav.stack)
        route("webuddhist://notifications")
        assertEquals(listOf("/notifications"), nav.stack)
        route("webuddhist://something")
        assertEquals(listOf("/home"), nav.stack)
    }

    @Test
    fun `other first-party paths open Home, Airbridge hosts too`() {
        route("https://webuddhist.com/open/unknown/1")
        assertEquals(listOf("/home"), nav.stack)
        assertTrue(route("https://webuddhist.airbridge.io/x"))
        assertTrue(route("https://join.webuddhist.com/x"))
    }

    @Test
    fun `mala, timer and series links`() {
        route("https://webuddhist.com/open/mala/p1")
        assertEquals("/mala?presetId=p1&from=deep_link", nav.top)
        route("https://webuddhist.com/open/timer/t1")
        assertEquals("/home/timers", nav.top)
        route("https://webuddhist.com/open/series/a%20b")
        assertEquals("/home/series/a%20b", nav.top)
    }

    @Test
    fun `a routed link fires deep_link_opened with its kind and id`() {
        route("https://webuddhist.com/open/series/s-1", source = "app_links")
        assertEquals(listOf(DeepLinkOpened("app_links", "series", "s-1", null, null, null)), events)
    }

    @Test
    fun `a plan link handed to the plan opener still counts`() {
        route("https://webuddhist.com/open/plan/p-1/day/3", source = "airbridge", planOpener = { _, _, _ -> })
        assertEquals(listOf(DeepLinkOpened("airbridge", "plan", "p-1", null, null, null)), events)
    }

    @Test
    fun `an Airbridge event link counts as an event with its UTMs`() {
        route("webuddhist://events/ev-1?utm_source=website&utm_campaign=live_event", source = "airbridge")
        assertEquals(listOf(DeepLinkOpened("airbridge", "event", "ev-1", "website", null, "live_event")), events)
    }

    @Test
    fun `an unhandled link fires nothing`() {
        assertFalse(route("https://example.com/open/series/s-1", source = "app_links"))
        assertTrue(events.isEmpty())
        assertEquals(listOf("/home"), nav.stack)
    }
}
