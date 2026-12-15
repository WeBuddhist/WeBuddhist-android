package org.pecha.app.core.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavHostController

/**
 * Opens routes through the guard. Flutter's `context.push` / `context.go`:
 * [open] pushes a location, [go] replaces the whole stack with it.
 *
 * Features navigate with this and an [AppRoutes] location, never by calling
 * another feature's screen.
 */
@Stable
class AppNavigator internal constructor(
    private val nav: NavHostController,
    private val guard: (pattern: String, location: String) -> String?,
) {
    fun open(location: String) = navigate(location, replace = false)

    fun go(location: String) = navigate(location, replace = true)

    fun back() {
        nav.popBackStack()
    }

    internal fun navigate(location: String, replace: Boolean) {
        var target = location
        var redirected = false
        // A redirect can lead to another (login → pending → onboarding); a few hops at most.
        repeat(MAX_REDIRECTS) {
            val route = AppRoutes.routeOf(target) ?: return@repeat
            val next = guard(route.pattern, target) ?: return@repeat
            if (next == target) return@repeat
            target = next
            redirected = true
        }
        if (AppRoutes.routeOf(target) == null) target = AppRoutes.HOME
        nav.navigate(navPathOf(target)) {
            if (replace || redirected) popUpTo(nav.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    private companion object {
        const val MAX_REDIRECTS = 5
    }
}

val LocalAppNavigator = staticCompositionLocalOf<AppNavigator> { error("No AppNavigator") }

/** Holds the navigator across recompositions while its guard reads the latest state. */
class AppNavigatorHolder {
    private var guard: (String, String) -> String? = { _, _ -> null }
    private var navigator: AppNavigator? = null

    fun update(nav: NavHostController, guard: (String, String) -> String?): AppNavigator {
        this.guard = guard
        return navigator ?: AppNavigator(nav) { p, l -> this.guard(p, l) }.also { navigator = it }
    }
}

/** A route pattern as Navigation Compose writes it: `/home/series/:id` → `home/series/{id}`. */
fun navRouteOf(pattern: String) = pattern.removePrefix("/").replace(Regex(":(\\w+)"), "{$1}")

/** A location as Navigation Compose navigates to it: no leading slash, no query (feature screens read theirs once ported). */
fun navPathOf(location: String) = AppRoutes.pathOf(location).removePrefix("/")
