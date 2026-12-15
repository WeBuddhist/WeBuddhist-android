package org.pecha.app.core.theme

import android.app.UiModeManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter test/core/theme/theme_notifier_test.dart. */
@OptIn(ExperimentalCoroutinesApi::class)
class ThemeModeControllerTest {
    private class FakeStore(var value: Int? = null, val throwOnRead: Boolean = false) : ThemeModeStore {
        override suspend fun read(): Int? {
            if (throwOnRead) error("storage unavailable")
            return value
        }

        override suspend fun write(index: Int) {
            value = index
        }
    }

    private fun TestScope.controller(store: FakeStore, native: MutableList<ThemeMode> = mutableListOf()) =
        ThemeModeController(store, this, { native += it }, StandardTestDispatcher(testScheduler))

    @Test
    fun `ensureInitialized resolves to the saved theme mode`() = runTest {
        val c = controller(FakeStore(ThemeMode.Dark.ordinal))
        c.ensureInitialized()
        assertEquals(ThemeMode.Dark, c.mode.value)
    }

    @Test
    fun `nothing is read before ensureInitialized, so the Flutter theme moved at startup is found`() = runTest {
        val store = FakeStore()
        val c = controller(store)
        testScheduler.advanceUntilIdle()
        store.value = ThemeMode.Dark.ordinal // the move-over writes it after the controller exists
        c.ensureInitialized()
        assertEquals(ThemeMode.Dark, c.mode.value)
    }

    @Test
    fun `stays on system with nothing saved`() = runTest {
        val c = controller(FakeStore())
        c.ensureInitialized()
        assertEquals(ThemeMode.System, c.mode.value)
    }

    @Test
    fun `ignores an out-of-range saved value`() = runTest {
        listOf(-1, 3, 99).forEach {
            val c = controller(FakeStore(it))
            c.ensureInitialized()
            assertEquals("$it", ThemeMode.System, c.mode.value)
        }
    }

    @Test
    fun `tells the platform the saved theme once loaded`() = runTest {
        val native = mutableListOf<ThemeMode>()
        controller(FakeStore(ThemeMode.Light.ordinal), native).ensureInitialized()
        assertEquals(listOf(ThemeMode.Light), native)
    }

    @Test
    fun `tells the platform system when nothing is saved`() = runTest {
        val native = mutableListOf<ThemeMode>()
        controller(FakeStore(), native).ensureInitialized()
        assertEquals(listOf(ThemeMode.System), native)
    }

    @Test
    fun `tells the platform each theme the user picks, and saves it`() = runTest {
        val native = mutableListOf<ThemeMode>()
        val store = FakeStore()
        val c = controller(store, native)
        c.ensureInitialized()
        c.setTheme(ThemeMode.Dark)
        c.setTheme(ThemeMode.Light)
        advanceUntilIdle()
        assertEquals(listOf(ThemeMode.System, ThemeMode.Dark, ThemeMode.Light), native)
        assertEquals(ThemeMode.Light.ordinal, store.value)
        assertEquals(ThemeMode.Light, c.mode.value)
    }

    @Test
    fun `stays on system when storage cannot be read`() = runTest {
        val c = controller(FakeStore(throwOnRead = true))
        c.ensureInitialized()
        assertEquals(ThemeMode.System, c.mode.value)
    }

    @Test
    fun `toggle goes light to dark and back, resolving system`() = runTest {
        val c = controller(FakeStore())
        c.ensureInitialized()
        c.toggleTheme(currentlyDark = ThemeMode.System.isDark(systemDark = true))
        assertEquals(ThemeMode.Light, c.mode.value)
        c.toggleTheme(currentlyDark = c.mode.value.isDark(systemDark = true))
        assertEquals(ThemeMode.Dark, c.mode.value)
    }

    @Test
    fun `isDark resolves system from the phone`() {
        assertTrue(ThemeMode.System.isDark(systemDark = true))
        assertFalse(ThemeMode.System.isDark(systemDark = false))
        assertTrue(ThemeMode.Dark.isDark(systemDark = false))
        assertFalse(ThemeMode.Light.isDark(systemDark = true))
    }

    @Test
    fun `indices match the ones Flutter saved`() {
        assertEquals(ThemeMode.System, ThemeMode.fromIndex(0))
        assertEquals(ThemeMode.Light, ThemeMode.fromIndex(1))
        assertEquals(ThemeMode.Dark, ThemeMode.fromIndex(2))
    }

    @Test
    fun `NativeNightMode maps each theme to its UiModeManager mode`() {
        assertEquals(UiModeManager.MODE_NIGHT_NO, NativeNightMode.uiModeFor(ThemeMode.Light))
        assertEquals(UiModeManager.MODE_NIGHT_YES, NativeNightMode.uiModeFor(ThemeMode.Dark))
        assertEquals(UiModeManager.MODE_NIGHT_AUTO, NativeNightMode.uiModeFor(ThemeMode.System))
    }
}
