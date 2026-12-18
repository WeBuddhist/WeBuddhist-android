package org.pecha.app.core.analytics.screens

import javax.inject.Inject
import javax.inject.Singleton

/** A backend told each change of the visible screen: PostHog sends `$screen`, Clarity groups heatmaps by it. */
fun interface ScreenListener {
    fun onScreenChanged(name: String)
}

/**
 * Names the visible screen and reports every change to the [listeners]
 * (Flutter `ClarityScreenTracker`). The name is the route's Flutter go_router
 * name (`AppRoutes.Route.name`); on the tab shell (`home`) it is
 * `tab-<tab>`, since bottom tabs are not routes. Sheets and dialogs are not
 * destinations, so their taps count toward the screen underneath, as in
 * Flutter. Call from the main thread.
 */
@Singleton
class ScreenNameTracker @Inject constructor(
    private val listeners: Set<@JvmSuppressWildcards ScreenListener>,
) {
    var currentScreen: String? = null
        private set

    /** The route now on top ([routeName] null while none is), and the selected bottom tab (Flutter `MainTab` name). */
    fun update(routeName: String?, tab: String) {
        val next = resolve(routeName, tab) ?: return
        if (next == currentScreen) return
        currentScreen = next
        for (listener in listeners) listener.onScreenChanged(next)
    }

    companion object {
        /** The route whose screen name is replaced by the selected bottom tab. */
        const val TAB_HOST_ROUTE = "home"

        /** Prefix of the screen name reported while the tab shell is on top. */
        const val TAB_SCREEN_PREFIX = "tab-"

        fun resolve(routeName: String?, tab: String): String? =
            if (routeName == TAB_HOST_ROUTE) "$TAB_SCREEN_PREFIX$tab" else routeName
    }
}
