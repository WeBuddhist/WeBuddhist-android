package org.pecha.app.core.navigation

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.composable

/**
 * Where a feature module puts its screens: each feature has a graph,
 * `fun FeatureRoutes.<feature>Graph()`, that calls [screen] for the
 * [AppRoutes] patterns it draws. `:app` calls every feature's graph inside
 * [appRoutes]; a route no feature claims yet gets the placeholder.
 *
 * Routes stay in [AppRoutes] (Flutter's one route table), not in the
 * features, so the guard and deep links see every route without depending
 * on any feature.
 */
class FeatureRoutes internal constructor(private val builder: NavGraphBuilder) {
    private val claims = RouteClaims()

    /** The patterns claimed so far, in order. */
    val patterns: Set<String> get() = claims.patterns

    /** Draws [pattern] (one of [AppRoutes.all]) with [content], which gets the route's arguments; the query is in [queryOf]. */
    fun screen(pattern: String, content: @Composable (args: Bundle?) -> Unit) {
        claims.claim(pattern)
        builder.composable(navDestinationOf(pattern), arguments = queryArgument) { entry -> content(entry.arguments) }
    }
}

/** Every route takes the location's query, optional ([QUERY_ARG]). */
private val queryArgument = listOf(
    navArgument(QUERY_ARG) {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    },
)

/** Which feature draws which route: each route of [AppRoutes.all] at most once. */
internal class RouteClaims {
    private val claimed = linkedSetOf<String>()

    val patterns: Set<String> get() = claimed

    fun claim(pattern: String) {
        require(AppRoutes.route(pattern) != null) { "$pattern is not in AppRoutes.all" }
        require(claimed.add(pattern)) { "$pattern is drawn by two graphs" }
    }

    /** The routes nobody claimed, which get the placeholder. */
    fun unclaimed(): List<AppRoutes.Route> = AppRoutes.all.filter { it.pattern !in claimed }
}

/**
 * Every route of [AppRoutes.all]: those [graphs] claim, then [placeholder]
 * for the rest. Returns the claimed patterns.
 */
fun NavGraphBuilder.appRoutes(
    placeholder: @Composable (route: AppRoutes.Route, args: Bundle?) -> Unit,
    graphs: FeatureRoutes.() -> Unit,
): Set<String> {
    val routes = FeatureRoutes(this).apply(graphs)
    AppRoutes.all.filter { it.pattern !in routes.patterns }.forEach { route ->
        composable(navDestinationOf(route.pattern), arguments = queryArgument) { entry -> placeholder(route, entry.arguments) }
    }
    return routes.patterns
}
