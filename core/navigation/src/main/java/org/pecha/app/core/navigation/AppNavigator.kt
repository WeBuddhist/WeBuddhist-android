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
        nav.navigate(navTargetOf(target)) {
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

/** A location's path as Navigation Compose writes it: no leading slash, no query. */
fun navPathOf(location: String) = AppRoutes.pathOf(location).removePrefix("/")

/**
 * The argument that carries a location's query (`segment`, `presetId`,
 * `poemId`, `from`, …) to its screen: routes are declared by path only, so
 * the whole query travels as one optional argument. Read it with [queryOf].
 */
const val QUERY_ARG = "wbQuery"

/** The destination [pattern] is registered under: its path, and the optional [QUERY_ARG]. */
fun navDestinationOf(pattern: String) = navRouteOf(pattern) + "?$QUERY_ARG={$QUERY_ARG}"

/** Where Navigation Compose goes for [location]: its path, and its query (if any) in [QUERY_ARG]. */
fun navTargetOf(location: String): String {
    val path = navPathOf(location)
    val query = location.substringBefore('#').substringAfter('?', "")
    return if (query.isEmpty()) path else "$path?$QUERY_ARG=${encodeComponent(query)}"
}

/** The query parameters of the location a screen was opened with: `/reader/t1?segment=s9` → `{segment=s9}`. */
fun queryOf(args: android.os.Bundle?): Map<String, String> = parseQuery(args?.getString(QUERY_ARG))

/** `a=1&b=x%20y` → `{a=1, b=x y}`; the first value of a repeated key wins. */
fun parseQuery(query: String?): Map<String, String> {
    if (query.isNullOrEmpty()) return emptyMap()
    val out = linkedMapOf<String, String>()
    for (part in query.split('&')) {
        if (part.isEmpty()) continue
        val key = decodeComponent(part.substringBefore('='))
        if (key.isNotEmpty() && key !in out) out[key] = decodeComponent(part.substringAfter('=', ""))
    }
    return out
}

/** Percent-encodes everything but unreserved characters (spaces as `%20`, never `+`, which Navigation would keep). */
private fun encodeComponent(value: String) = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

private fun decodeComponent(value: String) = runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
