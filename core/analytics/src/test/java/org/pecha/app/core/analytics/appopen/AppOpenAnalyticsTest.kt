package org.pecha.app.core.analytics.appopen

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.analytics.appopen.AppVisibility.BACKGROUND
import org.pecha.app.core.analytics.appopen.AppVisibility.FOREGROUND

// Ported from Flutter test/core/analytics/app_open_analytics_test.dart. Flutter's resumed /
// paused are the process lifecycle's ON_START / ON_STOP here; its inactive / hidden states
// (a dialog, the notification shade) do not reach the process lifecycle at all.
class AppOpenAnalyticsTest {
    private class MemoryStore : AppOpenStore {
        val values = mutableMapOf<String, Any>()

        override suspend fun getString(key: String) = values[key] as String?

        override suspend fun getBool(key: String) = values[key] as Boolean?

        override suspend fun setString(key: String, value: String) {
            values[key] = value
        }

        override suspend fun setBool(key: String, value: Boolean) {
            values[key] = value
        }

        override suspend fun remove(key: String) {
            values.remove(key)
        }
    }

    private class Harness(val store: MemoryStore = MemoryStore(), version: String = "2.0.0", build: String = "42") {
        val events = mutableListOf<Pair<String, Map<String, Any>>>()
        var firstOpens = 0
        val tracker = AppOpenAnalytics(
            store = store,
            current = AppBuildInfo(version, build),
            capture = { event, props -> events += event to props },
            onFirstOpen = { firstOpens++ },
        )

        suspend fun states(vararg changes: AppVisibility) {
            for (change in changes) tracker.handle(change)
        }
    }

    private val coldOpen = "Application Opened" to mapOf<String, Any>("from_background" to false, "version" to "2.0.0", "build" to 42L)

    @Test
    fun `a fresh install sends Installed, then Opened`() = runTest {
        val h = Harness()

        h.states(FOREGROUND)

        assertEquals(listOf("Application Installed" to mapOf<String, Any>("version" to "2.0.0", "build" to 42L), coldOpen), h.events)
        assertEquals(1, h.firstOpens)
        assertEquals("42", h.store.values[AppOpenAnalytics.BUILD_KEY])
        assertEquals("2.0.0", h.store.values[AppOpenAnalytics.VERSION_KEY])
    }

    @Test
    fun `a start with no screen sends nothing and keeps the gate shut`() = runTest {
        val h = Harness()

        // A push or an alarm starts the process; the process lifecycle never reaches STARTED.
        h.states(BACKGROUND)

        assertTrue(h.events.isEmpty())
        assertEquals(0, h.firstOpens)
        assertTrue("next UI open is the install", h.store.values.isEmpty())
    }

    @Test
    fun `a start with no screen opened later counts the install then`() = runTest {
        val store = MemoryStore()
        Harness(store).states(BACKGROUND)

        val h = Harness(store)
        h.states(FOREGROUND)

        assertEquals("Application Installed", h.events.first().first)
    }

    @Test
    fun `the same build again sends only Opened`() = runTest {
        val store = MemoryStore()
        Harness(store).states(FOREGROUND)

        val h = Harness(store)
        h.states(FOREGROUND)

        assertEquals(listOf(coldOpen), h.events)
    }

    @Test
    fun `a new build sends Updated with the previous one`() = runTest {
        val store = MemoryStore()
        Harness(store, version = "1.9.0", build = "40").states(FOREGROUND)

        val h = Harness(store)
        h.states(FOREGROUND)

        assertEquals(
            listOf(
                "Application Updated" to mapOf<String, Any>("previous_version" to "1.9.0", "previous_build" to 40L, "version" to "2.0.0", "build" to 42L),
                coldOpen,
            ),
            h.events,
        )
    }

    @Test
    fun `a non-numeric build is sent as text`() = runTest {
        val h = Harness(build = "42-beta")

        h.states(FOREGROUND)

        assertEquals("42-beta", h.events.first().second["build"])
    }

    @Test
    fun `returning from background is Opened from_background`() = runTest {
        val h = Harness()

        h.states(FOREGROUND, BACKGROUND, FOREGROUND)

        assertEquals(
            listOf("Application Backgrounded" to emptyMap<String, Any>(), "Application Opened" to mapOf<String, Any>("from_background" to true)),
            h.events.drop(2),
        )
        assertEquals(1, h.firstOpens)
    }

    @Test
    fun `a repeated change is counted once`() = runTest {
        val h = Harness()

        h.states(FOREGROUND, FOREGROUND, BACKGROUND, BACKGROUND)

        assertEquals(listOf("Application Installed", "Application Opened", "Application Backgrounded"), h.events.map { it.first })
    }

    @Test
    fun `PostHog's stored build makes the update an Updated`() = runTest {
        val store = MemoryStore()
        AppOpenAnalytics.migrate(store) { LegacyInstall(version = "1.9.0", build = "40") }

        val h = Harness(store)
        h.states(FOREGROUND)

        assertEquals(
            "Application Updated" to mapOf<String, Any>("previous_version" to "1.9.0", "previous_build" to 40L, "version" to "2.0.0", "build" to 42L),
            h.events.first(),
        )
    }

    @Test
    fun `app data alone makes it an Updated without previous`() = runTest {
        val store = MemoryStore()
        AppOpenAnalytics.migrate(store) { LegacyInstall() }

        val h = Harness(store)
        h.states(FOREGROUND)
        assertEquals("Application Updated" to mapOf<String, Any>("version" to "2.0.0", "build" to 42L), h.events.first())

        // Only that once.
        val again = Harness(store)
        again.states(FOREGROUND)
        assertEquals(listOf(coldOpen), again.events)
    }

    @Test
    fun `nothing found is a fresh install`() = runTest {
        val store = MemoryStore()
        AppOpenAnalytics.migrate(store) { null }

        val h = Harness(store)
        h.states(FOREGROUND)

        assertEquals("Application Installed", h.events.first().first)
    }

    @Test
    fun `runs once, so PostHog's later writes are never read`() = runTest {
        val store = MemoryStore()
        AppOpenAnalytics.migrate(store) { null }

        var probed = false
        AppOpenAnalytics.migrate(store) {
            probed = true
            LegacyInstall(version = "2.0.0", build = "42")
        }

        assertFalse(probed)
        assertNull(store.values[AppOpenAnalytics.BUILD_KEY])
    }

    @Test
    fun `a failed probe is retried on the next start`() = runTest {
        val store = MemoryStore()
        AppOpenAnalytics.migrate(store) { throw IllegalStateException("prefs unavailable") }

        assertNull(store.values[AppOpenAnalytics.MIGRATED_KEY])
    }

    @Test
    fun `an update from a Flutter build with this tracking needs no probe`() = runTest {
        // What Flutter 2.52.0+105 left in the shared DataStore.
        val store = MemoryStore()
        store.values[AppOpenAnalytics.MIGRATED_KEY] = true
        store.values[AppOpenAnalytics.BUILD_KEY] = "105"
        store.values[AppOpenAnalytics.VERSION_KEY] = "2.52.0"
        AppOpenAnalytics.migrate(store) { error("must not probe") }

        val h = Harness(store, version = "3.0.0", build = "106")
        h.states(FOREGROUND)

        assertEquals(
            "Application Updated" to mapOf<String, Any>("previous_version" to "2.52.0", "previous_build" to 105L, "version" to "3.0.0", "build" to 106L),
            h.events.first(),
        )
    }

    @Test
    fun `PostHog's stored build is read as an int or a string`() {
        assertEquals(LegacyInstall("1.9.0", "40"), fromPostHogPrefs("1.9.0", 40))
        assertEquals(LegacyInstall("1.9.0", "40"), fromPostHogPrefs("1.9.0", "40"))
        assertEquals(LegacyInstall(null, "40"), fromPostHogPrefs(null, 40))
        assertNull(fromPostHogPrefs(null, null))
    }
}
