package org.pecha.app.core.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Light, dark, or follow the phone. The order matches Flutter's `ThemeMode`,
 * whose index the Flutter app saved as `theme_mode` in shared_preferences
 * (0 system, 1 light, 2 dark); the data migration reads that.
 */
enum class ThemeMode {
    System,
    Light,
    Dark,
    ;

    /**
     * Whether this mode shows the dark theme when the phone is dark or not.
     * Never compare with [Dark] directly: that misses [System] on a dark phone.
     */
    fun isDark(systemDark: Boolean): Boolean = this == Dark || (this == System && systemDark)

    companion object {
        /** The mode for a saved index, or null when it is out of range. */
        fun fromIndex(index: Int?): ThemeMode? = index?.let { entries.getOrNull(it) }
    }
}

/** Where the chosen mode is kept. A fake replaces it in tests. */
interface ThemeModeStore {
    suspend fun read(): Int?

    suspend fun write(index: Int)
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class DataStoreThemeModeStore(context: Context) : ThemeModeStore {
    private val store = context.applicationContext.settingsDataStore

    override suspend fun read(): Int? = store.data.first()[KEY]

    override suspend fun write(index: Int) {
        store.edit { it[KEY] = index }
    }

    private companion object {
        val KEY = intPreferencesKey("theme_mode")
    }
}

/**
 * Hands the in-app theme to Android 12+, which keeps it per app and draws the
 * system launch screen in it on the next cold start. Without this, a phone in
 * dark mode shows a dark launch screen for an app set to light. Older
 * versions have no equivalent. Flutter: `native_night_mode.dart` and
 * `MainActivity.setAppNightMode`.
 */
object NativeNightMode {
    fun uiModeFor(mode: ThemeMode): Int = when (mode) {
        ThemeMode.Light -> UiModeManager.MODE_NIGHT_NO
        ThemeMode.Dark -> UiModeManager.MODE_NIGHT_YES
        ThemeMode.System -> UiModeManager.MODE_NIGHT_AUTO
    }

    /** Best effort: a failure only means the launch screen keeps following the phone. */
    fun apply(context: Context, mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        runCatching {
            context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(uiModeFor(mode))
        }
    }
}

/**
 * The app's theme mode. Starts on [ThemeMode.System], then loads the saved
 * mode; ported from Flutter `ThemeModeNotifier`.
 */
class ThemeModeController(
    private val store: ThemeModeStore,
    private val scope: CoroutineScope,
    private val applyNative: (ThemeMode) -> Unit,
    /**
     * Where the saved mode is read. Off the main thread, so
     * `runBlocking { ensureInitialized() }` on it cannot deadlock.
     */
    loadDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _mode = MutableStateFlow(ThemeMode.System)
    val mode: StateFlow<ThemeMode> = _mode.asStateFlow()

    // Lazy: read when startup asks, after the Flutter move-over has copied
    // the Flutter theme, not as soon as this is created.
    private val loaded: Deferred<Unit> = scope.async(loadDispatcher, start = CoroutineStart.LAZY) {
        val saved = try {
            ThemeMode.fromIndex(store.read())
        } catch (_: Exception) {
            null // unreadable storage: keep following the phone
        }
        if (saved != null) _mode.value = saved
        // Also covers a mode saved before the platform was told about it.
        applyNative(_mode.value)
    }

    /** Reads the saved mode (once); completes when it is read. */
    suspend fun ensureInitialized() = loaded.await()

    fun setTheme(mode: ThemeMode) {
        _mode.value = mode
        applyNative(mode)
        scope.launch { runCatching { store.write(mode.ordinal) } }
    }

    /** Light ↔ dark. Pass [currentlyDark] from [ThemeMode.isDark] so System resolves. */
    fun toggleTheme(currentlyDark: Boolean) = setTheme(if (currentlyDark) ThemeMode.Light else ThemeMode.Dark)
}
