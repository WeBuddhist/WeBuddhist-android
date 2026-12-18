package org.pecha.app.core.analytics.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// After Flutter test/core/analytics/clarity_screen_tracker_test.dart. Flutter's tracker
// rebuilt the visible screen from navigator observers; here the NavHost says which route is
// on top, so only the naming and the change detection are left to test.
class ScreenNameTrackerTest {
    private val sent = mutableListOf<String>()
    private val tracker = ScreenNameTracker(setOf(ScreenListener { sent += it }, ScreenListener { sent += "2:$it" }))

    @Test
    fun `the tab shell is named after the selected tab`() {
        tracker.update("home", "home")
        tracker.update("home", "practice")

        assertEquals(listOf("tab-home", "2:tab-home", "tab-practice", "2:tab-practice"), sent)
    }

    @Test
    fun `a pushed route is named by its Flutter route name, whatever the tab`() {
        tracker.update("home", "connect")
        tracker.update("home-group-profile", "connect")

        assertEquals("home-group-profile", tracker.currentScreen)
        assertEquals("home-group-profile", sent[sent.size - 2])
    }

    @Test
    fun `a tab change under a pushed route is not a new screen`() {
        tracker.update("reader", "home")
        sent.clear()

        tracker.update("reader", "practice")

        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `the same screen again is not reported`() {
        tracker.update("home-series-detail", "home")
        tracker.update("home-series-detail", "home")

        assertEquals(listOf("home-series-detail", "2:home-series-detail"), sent)
    }

    @Test
    fun `back on the tab shell reports the tab again`() {
        tracker.update("home", "me")
        tracker.update("about", "me")
        tracker.update("home", "me")

        assertEquals(listOf("tab-me", "about", "tab-me"), sent.filterNot { it.startsWith("2:") })
    }

    @Test
    fun `nothing is reported while no route is on top`() {
        tracker.update(null, "home")

        assertEquals(emptyList<String>(), sent)
        assertNull(tracker.currentScreen)
    }
}
