package org.pecha.app.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.pecha.app.core.auth.SessionEvent
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.auth.SignInHost
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.theme.WbSnackbar
import org.pecha.app.core.theme.wb
import org.pecha.app.feature.auth.domain.SignInController
import org.pecha.app.feature.auth.ui.GuestNameSheet
import org.pecha.app.feature.auth.ui.LocalSignInUi
import org.pecha.app.feature.auth.ui.LoginDrawer
import org.pecha.app.feature.auth.ui.LoginPage
import org.pecha.app.feature.auth.ui.PhoneLoginOverlay
import org.pecha.app.feature.auth.ui.SignInUi
import org.pecha.app.feature.onboarding.domain.Onboarding
import org.pecha.app.feature.onboarding.domain.OnboardingStatus

/** What the app's navigation needs from the activity. */
class AppDeps(
    val signIn: SignInController,
    val session: StateFlow<SessionState>,
    val sessionEvents: Flow<SessionEvent>,
    val onboarding: OnboardingStatus,
    val host: SignInHost,
    val signOut: suspend () -> Unit,
    val learnEnabled: Boolean,
    /** The theme and auth debug screens, in debug builds. */
    val debugScreens: (@Composable () -> Unit)?,
)

/**
 * Opens routes through the guard. Flutter's `context.push` / `context.go`:
 * [open] pushes a location, [go] replaces the whole stack with it.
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

/** A route pattern as Navigation Compose writes it: `/home/series/:id` → `home/series/{id}`. */
internal fun navRouteOf(pattern: String) = pattern.removePrefix("/").replace(Regex(":(\\w+)"), "{$1}")

/** A location as Navigation Compose navigates to it: no leading slash, no query (feature screens read theirs once ported). */
internal fun navPathOf(location: String) = AppRoutes.pathOf(location).removePrefix("/")

private val routesByNavRoute = AppRoutes.all.associateBy { navRouteOf(it.pattern) }

/**
 * The app: every route, the guard that decides between them, the bottom bar,
 * and the sign-in sheets over all of it. Flutter `appRouterProvider` and
 * `HomeShellScaffold`.
 *
 * The guard runs before each [AppNavigator] navigation, and again on the
 * current route whenever the session or the onboarding status changes, as
 * go_router's `refreshListenable` does. While a full account's onboarding
 * status is being fetched nothing moves, so a new account never flashes Home
 * before onboarding. [onLeftSplash] tells the activity to drop the system
 * splash.
 */
@Composable
fun AppNavHost(deps: AppDeps, onLeftSplash: () -> Unit) {
    val nav = rememberNavController()
    val session by deps.session.collectAsState()
    val onboarding by deps.onboarding.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val appScope = rememberCoroutineScope()
    val signInUi = remember(deps) { SignInUi(deps.signIn, deps.session, deps.host, snackbar, appScope) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val guardState = guardStateOf(session, onboarding)
    val holding = session is SessionState.SignedIn && onboarding.checking
    val guard: (String, String) -> String? = { pattern, location ->
        if (holding) null else RouteGuard.redirect(pattern, guardState, { pending }, { pending = it }, location)
    }
    val navigator = remember(nav) { AppNavigatorHolder() }.update(nav, guard)

    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route?.let(routesByNavRoute::get)

    // The guard on the route showing, as the session and onboarding change.
    LaunchedEffect(guardState, holding, current) {
        val route = current ?: return@LaunchedEffect
        if (route.pattern != AppRoutes.SPLASH) onLeftSplash()
        if (holding) return@LaunchedEffect
        deps.onboarding.refreshIfNeeded()
        val location = entry?.let { locationOf(route.pattern, it.arguments) } ?: route.pattern
        val target = RouteGuard.redirect(route.pattern, guardState, { pending }, { pending = it }, location) ?: return@LaunchedEffect
        navigator.go(target)
    }

    val strings = LocalWbStrings.current
    LaunchedEffect(signInUi) { deps.signIn.guestMerged.collect { snackbar.showSnackbar(strings.guest_activity_added_to_account) } }
    // The backend keeps what was asked for to full accounts: ask the guest to sign in.
    LaunchedEffect(signInUi) { deps.sessionEvents.collect { if (it == SessionEvent.GuestNotAllowed) signInUi.showLoginDrawer("guest_not_allowed") } }

    var tab by rememberSaveable { mutableStateOf(MainTab.Home) }
    if (!deps.learnEnabled && tab == MainTab.Learn) tab = MainTab.Home

    CompositionLocalProvider(LocalSignInUi provides signInUi, LocalAppNavigator provides navigator) {
        Scaffold(
            containerColor = MaterialTheme.wb.pageBackground,
            snackbarHost = { SnackbarHost(snackbar) { WbSnackbar(it) } },
            bottomBar = {
                if (AppRoutes.showsBottomBar(current)) {
                    BottomBar(tab, deps.learnEnabled, connectHasUnread = false) { picked ->
                        // Flutter: pop the shell stack and go to /home, then show the tab.
                        if (current?.pattern != AppRoutes.HOME && !nav.popBackStack(navRouteOf(AppRoutes.HOME), inclusive = false)) navigator.go(AppRoutes.HOME)
                        tab = picked
                    }
                }
            },
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                NavHost(nav, startDestination = navRouteOf(AppRoutes.SPLASH)) {
                    AppRoutes.all.forEach { route ->
                        composable(navRouteOf(route.pattern)) { backStack ->
                            Screen(route, deps, tab, onTab = { tab = it }, args = backStack.arguments)
                        }
                    }
                }
            }
        }
        // Android back (Flutter HomeShellScaffold): a pushed page pops first;
        // then a tab other than Home goes back to Home; only Home at /home exits.
        val atHome = current?.pattern == AppRoutes.HOME
        BackHandler(enabled = atHome && tab != MainTab.Home) { tab = MainTab.Home }
        BackHandler(enabled = current?.layer == AppRoutes.Layer.Shell && !atHome && nav.previousBackStackEntry == null) { navigator.go(AppRoutes.HOME) }

        LoginDrawer()
        GuestNameSheet()
        PhoneLoginOverlay()
    }
}

@Composable
private fun Screen(route: AppRoutes.Route, deps: AppDeps, tab: MainTab, onTab: (MainTab) -> Unit, args: android.os.Bundle?) {
    when (route.pattern) {
        AppRoutes.SPLASH -> Box(Modifier.fillMaxSize().background(MaterialTheme.wb.pageBackground))
        AppRoutes.LOGIN -> LoginPage()
        AppRoutes.ONBOARDING -> OnboardingPlaceholder(onContinue = deps.onboarding::markCompleted)
        AppRoutes.HOME -> TabPlaceholder(tab, deps)
        else -> FeaturePlaceholder(route, args)
    }
}

/** Holds the navigator across recompositions while its guard reads the latest state. */
private class AppNavigatorHolder {
    private var guard: (String, String) -> String? = { _, _ -> null }
    private var navigator: AppNavigator? = null

    fun update(nav: NavHostController, guard: (String, String) -> String?): AppNavigator {
        this.guard = guard
        return navigator ?: AppNavigator(nav) { p, l -> this.guard(p, l) }.also { navigator = it }
    }
}

/** The guard's view of the session. A guest account is "logged in" and skips onboarding, as in Flutter. */
internal fun guardStateOf(session: SessionState, onboarding: Onboarding) = GuardState(
    loading = session == SessionState.Loading,
    loggedIn = session is SessionState.SignedIn || session is SessionState.GuestAccount,
    guestAccount = session is SessionState.GuestAccount,
    guest = session == SessionState.LocalGuest,
    onboarded = if (session is SessionState.SignedIn) onboarding.done else null,
)

/** The concrete location of a back-stack entry: its pattern with the arguments filled in. */
private fun locationOf(pattern: String, args: android.os.Bundle?): String =
    pattern.replace(Regex(":(\\w+)")) { m -> args?.getString(m.groupValues[1]) ?: m.value }
