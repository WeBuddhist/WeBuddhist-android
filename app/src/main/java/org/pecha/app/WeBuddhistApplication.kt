package org.pecha.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.pecha.app.core.theme.DataStoreThemeModeStore
import org.pecha.app.core.theme.NativeNightMode
import org.pecha.app.core.theme.ThemeModeController

/**
 * App-wide objects. Hand-wired until the dependency injection choice is
 * confirmed; then these move to the DI graph.
 */
class WeBuddhistApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val themeMode: ThemeModeController by lazy {
        ThemeModeController(
            store = DataStoreThemeModeStore(this),
            scope = appScope,
            applyNative = { NativeNightMode.apply(this, it) },
        )
    }
}
