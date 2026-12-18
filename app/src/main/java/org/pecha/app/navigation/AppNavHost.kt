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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.pecha.app.core.analytics.screens.ScreenNameTracker
import org.pecha.app.core.auth.SessionEvent
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.auth.SignInHost
import org.pecha.app.core.deeplink.DeepLinkNavigation
import org.pecha.app.core.deeplink.DeepLinks
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.navigation.AppNavigatorHolder
import org.pecha.app.core.navigation.AppRoutes
import org.pecha.app.core.navigation.GuardState
import org.pecha.app.core.navigation.LocalAppNavigator
import org.pecha.app.core.navigation.LocalSignInPrompt
import org.pecha.app.core.navigation.LocalSlots
import org.pecha.app.core.navigation.Slots
import org.pecha.app.core.navigation.RouteGuard
import org.pecha.app.core.navigation.appRoutes
import org.pecha.app.core.navigation.navDestinationOf
import org.pecha.app.core.notifications.push.PushNavigation
import org.pecha.app.core.notifications.push.PushTaps
import org.pecha.app.core.theme.WbSnackbar
import org.pecha.app.core.theme.wb
import org.pecha.app.feature.auth.domain.SignInController
import org.pecha.app.feature.auth.ui.GuestNameSheet
import org.pecha.app.feature.auth.ui.LocalSignInUi
import org.pecha.app.feature.auth.ui.LoginDrawer
import org.pecha.app.feature.auth.ui.PhoneLoginOverlay
import org.pecha.app.feature.auth.ui.SignInUi
import org.pecha.app.feature.auth.authGraph
import org.pecha.app.feature.connect.ConnectTab
import org.pecha.app.feature.home.HomeTab
import org.pecha.app.feature.learn.LearnTab
import org.pecha.app.feature.more.MeTab
import org.pecha.app.feature.onboarding.domain.Onboarding
import org.pecha.app.feature.onboarding.domain.OnboardingStatus
import org.pecha.app.feature.onboarding.onboardingGraph
import org.pecha.app.feature.practice.PracticeTab

/** What the app's navigation needs from the activity. */
class AppDeps(
    val signIn: SignInController,
    val session: StateFlow<SessionState>,
    val sessionEvents: Flow<SessionEvent>,
    val onboarding: OnboardingStatus,
    val host: SignInHost,
    val signOut: suspend () -> Unit,
    /** Links from outside the app, opened once it is off the splash. */
    val deepLinks: DeepLinks,
    /** Tapped pushes, opened once the app is off the splash. */
    val pushTaps: PushTaps,
    /** What features draw in each other's screens. */
    val slots: Slots,
    val learnEnabled: Boolean,
    /** Debug builds: the placeholders' guard checks and shortcuts. */
    val debug: Boolean,
    /** The theme and auth debug screens, in debug builds. */
    val debugScreens: (@Composable () -> Unit)?,
    /** Tells analytics which screen is visible. */
    val screens: ScreenNameTracker,
)

private val routesByNavRoute = AppRoutes.all.associateBy { navDestinationOf(it.pattern) }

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

    // The screen analytics names: the route's Flutter name, or `tab-<tab>` on the tab shell.
    LaunchedEffect(current, tab) { deps.screens.update(current?.name, tab.name.lowercase()) }

    // Links open once the app is off the splash, on top of where it lands
    // (Flutter runWhenOffSplash), so Back returns there.
    DisposableEffect(navigator, deps.deepLinks) {
        deps.deepLinks.attach(object : DeepLinkNavigation {
            override fun go(location: String) = navigator.go(location)

            override fun push(location: String) = navigator.open(location)

            override fun selectTab(index: Int) {
                MainTab.entries.getOrNull(index)?.let { tab = it }
            }
        })
        onDispose { deps.deepLinks.detach() }
    }
    // Push taps the same way (Flutter PushMessageNavigator).
    DisposableEffect(navigator, deps.pushTaps) {
        deps.pushTaps.attach(object : PushNavigation {
            override fun go(location: String) = navigator.go(location)

            override fun push(location: String) = navigator.open(location)

            override fun selectTab(index: Int) {
                MainTab.entries.getOrNull(index)?.let { tab = it }
            }

            // A new back stack entry on every navigation: a room lookup drops its result once the user has moved.
            override fun currentLocation() = nav.currentBackStackEntry?.id
        })
        onDispose { deps.pushTaps.detach() }
    }
    val offSplash = current != null && current.pattern != AppRoutes.SPLASH
    LaunchedEffect(offSplash) {
        deps.deepLinks.setReady(offSplash)
        deps.pushTaps.setReady(offSplash)
    }

    CompositionLocalProvider(LocalSignInUi provides signInUi, LocalSignInPrompt provides signInUi, LocalAppNavigator provides navigator, LocalSlots provides deps.slots) {
        Scaffold(
            containerColor = MaterialTheme.wb.pageBackground,
            snackbarHost = { SnackbarHost(snackbar) { WbSnackbar(it) } },
            bottomBar = {
                if (AppRoutes.showsBottomBar(current)) {
                    BottomBar(tab, deps.learnEnabled, connectHasUnread = false) { picked ->
                        // Flutter: pop the shell stack and go to /home, then show the tab.
                        if (current?.pattern != AppRoutes.HOME && !nav.popBackStack(navDestinationOf(AppRoutes.HOME), inclusive = false)) navigator.go(AppRoutes.HOME)
                        tab = picked
                    }
                }
            },
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                NavHost(nav, startDestination = navDestinationOf(AppRoutes.SPLASH)) {
                    // Each feature module draws its own routes; the rest get a placeholder.
                    appRoutes(placeholder = { route, args -> FeaturePlaceholder(route, args) }) {
                        screen(AppRoutes.SPLASH) { Box(Modifier.fillMaxSize().background(MaterialTheme.wb.pageBackground)) }
                        screen(AppRoutes.HOME) { TabContent(tab, deps, session) }
                        authGraph()
                        onboardingGraph(deps.onboarding, deps.debug)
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

/** The Home route shows the selected tab, each from its feature module (Flutter `MainNavigationScreen`). */
@Composable
private fun TabContent(tab: MainTab, deps: AppDeps, session: SessionState) {
    when (tab) {
        MainTab.Home -> HomeTab(debug = deps.debug)
        MainTab.Practice -> PracticeTab()
        MainTab.Connect -> ConnectTab()
        MainTab.Me -> MeTab(session, deps.signOut, deps.debugScreens)
        MainTab.Learn -> LearnTab()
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
