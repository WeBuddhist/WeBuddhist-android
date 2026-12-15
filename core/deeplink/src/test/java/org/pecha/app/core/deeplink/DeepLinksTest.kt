package org.pecha.app.core.deeplink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Flutter `airbridge_deep_link_service_test`, `app_links_launch_hold_test`
 * and `app_links_open_in_app_test`.
 */
class DeepLinksTest {
    private var now = 1_000_000L
    private val links = DeepLinks(clock = { now })
    private val nav = FakeNavigation()

    private val eventId = "aca119ee-4fb8-4c50-a99d-982cb2d3da6d"
    private val eventPage = "/home/events/$eventId?from=deep_link"

    /** The Airbridge web link a tap on the website's QR page opened, as handed to the app. */
    private val webLink = "https://webuddhist.airbridge.io/events/$eventId" +
        "?space=2232d8ed-1ef7-406b-ab15-17c38a526649&lang=bo" +
        "&airbridge_referrer=airbridge%3Dtrue%26app%3Dwebuddhist%26channel%3Dwebsite" +
        "&tracking_template_id=01m910hy8806q1jdqqpcx57dyt&ad_type=click" +
        "&deeplink_url=webuddhist%3A%2F%2Fevents%2F$eventId" +
        "%3Fspace%3D2232d8ed-1ef7-406b-ab15-17c38a526649%26lang%3Dbo" +
        "&https_deeplink=true"

    /** The SDK's copy of the same link, with its tracking added. */
    private val sdkCopy = "webuddhist://events/$eventId?space=2232d8ed-1ef7-406b-ab15-17c38a526649&lang=bo&airbridge_referrer=airbridge%3Dtrue"

    private fun ready() {
        links.attach(nav)
        links.setReady(true)
    }

    private fun eventPages() = nav.stack.count { it == eventPage }

    @Test
    fun `a link that arrives while the splash holds opens after it, on top`() {
        links.attach(nav)
        links.onAirbridgeLink("webuddhist://practice")
        links.onAppLink("https://webuddhist.com/open/series/s1")
        assertEquals(listOf("/home"), nav.stack)
        links.setReady(true)
        assertEquals(listOf("/home/series/s1"), nav.stack.drop(1).takeLast(1))
        assertEquals("/practice", nav.stack.first())
    }

    @Test
    fun `a link before the navigation exists waits for it`() {
        links.onAppLink("https://webuddhist.com/open/events/e1")
        links.setReady(true)
        assertEquals(listOf("/home"), nav.stack)
        links.attach(nav)
        assertEquals("/home/events/e1?from=deep_link", nav.top)
    }

    @Test
    fun `the carried deep link is read from deeplink_url`() {
        assertEquals(
            "webuddhist://events/$eventId?space=2232d8ed-1ef7-406b-ab15-17c38a526649&lang=bo",
            DeepLinks.carriedDeepLink(Link.parse(webLink)!!)?.raw,
        )
    }

    @Test
    fun `other links carry none`() {
        listOf(
            "https://webuddhist.airbridge.io/events/e1?lang=bo",
            "https://example.com/x?deeplink_url=webuddhist%3A%2F%2Fhome",
            "https://webuddhist.abr.ge/x?deeplink_url=https%3A%2F%2Fexample.com",
            "webuddhist://events/e1?deeplink_url=webuddhist%3A%2F%2Fhome",
        ).forEach { assertNull(it, DeepLinks.carriedDeepLink(Link.parse(it)!!)) }
    }

    @Test
    fun `a web link opens without waiting for the SDK, and only once`() {
        ready()
        links.onAppLink(webLink)
        assertEquals(eventPage, nav.top)
        links.onAirbridgeLink(sdkCopy)
        assertEquals(1, eventPages())
    }

    @Test
    fun `a second tap opens again, and each SDK copy is skipped`() {
        ready()
        links.onAppLink(webLink)
        now += 20_000
        // Backed out and tapped the website's button again.
        links.onAppLink(webLink)
        now += 5_000
        links.onAirbridgeLink(sdkCopy)
        links.onAirbridgeLink(sdkCopy)
        assertEquals(2, eventPages())
    }

    @Test
    fun `the same link opens again once the window has passed`() {
        ready()
        links.onAppLink(webLink)
        now += DeepLinks.SAME_LINK_WINDOW_MS
        links.onAppLink(webLink)
        assertEquals(2, eventPages())
    }

    @Test
    fun `the same OS link within seconds is one delivery`() {
        ready()
        links.onAppLink("https://webuddhist.com/open/events/e1")
        links.onAppLink("https://webuddhist.com/open/events/e1")
        assertEquals(1, nav.stack.count { it.startsWith("/home/events/e1") })
        now += DeepLinks.DUPLICATE_DISPATCH_WINDOW_MS
        links.onAppLink("https://webuddhist.com/open/events/e1")
        assertEquals(2, nav.stack.count { it.startsWith("/home/events/e1") })
    }

    @Test
    fun `links that are not the app's are ignored`() {
        ready()
        links.onAppLink("https://example.com/open/series/1")
        links.onAirbridgeLink("https://example.com/x")
        links.onAirbridgeLink(null)
        assertEquals(listOf("/home"), nav.stack)
    }

    @Test
    fun `a space entry link opens as the base when its handler says so`() {
        ready()
        nav.push("/home/group/g1")
        var seen: SpaceEntryLink? = null
        links.spaceEntryHandler = { seen = it; true }
        links.onAirbridgeLink("webuddhist://events/ev-5?space=s1&lang=bo")
        assertEquals(SpaceEntryLink("ev-5", "s1", "bo"), seen)
        assertEquals(listOf("/home/events/ev-5?from=deep_link"), nav.stack)
    }

    @Test
    fun `a link tapped in the app opens on top, again on a second tap`() {
        ready()
        assertTrue(links.openInApp("https://webuddhist.com/open/events/ev-1"))
        nav.stack.removeAt(nav.stack.lastIndex)
        assertTrue(links.openInApp("https://webuddhist.com/open/events/ev-1"))
        assertEquals(listOf("/home", "/home/events/ev-1?from=deep_link"), nav.stack)
    }

    @Test
    fun `an in-app plan link uses the in-app opener, not the OS one`() {
        ready()
        var os = 0
        var inApp: String? = null
        links.planOpener = PlanOpener { _, _, _ -> os++ }
        links.inAppPlanOpener = PlanOpener { id, _, _ -> inApp = id }
        links.openInApp("https://webuddhist.com/open/plan/p-1")
        assertEquals("p-1", inApp)
        assertEquals(0, os)
    }

    @Test
    fun `third-party and shortener links are left to the browser`() {
        ready()
        assertFalse(links.openInApp("https://example.com/open/events/1"))
        assertFalse(links.openInApp("https://webuddhist.airbridge.io/x"))
        assertFalse(links.openInApp("webuddhist://events/1"))
    }
}
