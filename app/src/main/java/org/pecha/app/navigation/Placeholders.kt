package org.pecha.app.navigation

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.pecha.app.BuildConfig
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.theme.WbButton
import org.pecha.app.core.theme.WbOutlinedButton
import org.pecha.app.core.theme.wb
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhosphorIcon
import org.pecha.app.feature.auth.ui.LocalSignInUi

/*
 * Stand-ins until each feature is ported: they show which route opened, and
 * (debug builds) give the sign-in flows and the guard something to drive.
 * The words are not translated: no user sees these in a release.
 */

/** The content of the Home route: the selected tab. */
@Composable
internal fun TabPlaceholder(tab: MainTab, deps: AppDeps) {
    when (tab) {
        MainTab.Me -> MePlaceholder(deps)
        MainTab.Home -> Page(LocalWbStrings.current.nav_home, "Home is not built yet.") { if (BuildConfig.DEBUG) GuardLinks() }
        MainTab.Practice -> Page(LocalWbStrings.current.nav_practice, "Practice is not built yet.")
        MainTab.Connect -> Page(LocalWbStrings.current.nav_connect, "Connect is not built yet.")
        MainTab.Learn -> Page(LocalWbStrings.current.nav_learn, "Learn is not built yet.")
    }
}

/** Debug: routes that show what the guard does for each kind of user. */
@Composable
private fun GuardLinks() {
    val navigator = LocalAppNavigator.current
    val ui = LocalSignInUi.current
    Text("Guard checks", style = MaterialTheme.typography.titleSmall)
    listOf(
        "/home/series/42" to "Series (guests may)",
        AppRoutes.MALA to "Mala (accounts only)",
        AppRoutes.TIMERS to "Timers (blocked for guests)",
        AppRoutes.ABOUT to "About (shell page)",
        "/reader/abc" to "Reader (root page)",
    ).forEach { (location, label) -> WbOutlinedButton(onClick = { navigator.open(location) }, modifier = Modifier.fillMaxWidth()) { Text(label) } }
    WbOutlinedButton(onClick = { ui.showLoginDrawer("debug") }, modifier = Modifier.fillMaxWidth()) { Text("Show the sign-in sheet") }
}

@Composable
private fun MePlaceholder(deps: AppDeps) {
    val ui = LocalSignInUi.current
    val s = LocalWbStrings.current
    val scope = rememberCoroutineScope()
    val session by ui.session.collectAsState()
    var debugOpen by remember { mutableStateOf(false) }
    val who = when (val now = session) {
        is SessionState.SignedIn -> "Signed in (${now.userId ?: "no id"})"
        is SessionState.GuestAccount -> "Guest with an account (${now.userId ?: "no id"})"
        SessionState.LocalGuest -> "Guest without an account"
        SessionState.SignedOut -> "Signed out"
        SessionState.Loading -> "…"
    }
    Page(s.nav_me, "The Me tab is not built yet. $who.") {
        if (session !is SessionState.SignedIn) {
            WbButton(onClick = { ui.showLoginDrawer("me") }, modifier = Modifier.fillMaxWidth()) { Text(s.sign_in) }
        }
        if (session is SessionState.SignedIn || session is SessionState.GuestAccount || session == SessionState.LocalGuest) {
            WbOutlinedButton(onClick = { scope.launch { deps.signOut() } }, modifier = Modifier.fillMaxWidth()) { Text(s.logout) }
        }
        if (deps.debugScreens != null) {
            WbOutlinedButton(onClick = { debugOpen = true }, modifier = Modifier.fillMaxWidth()) { Text("Debug screens") }
        }
    }
    if (debugOpen && deps.debugScreens != null) {
        Dialog(onDismissRequest = { debugOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            deps.debugScreens.invoke()
        }
    }
}

/** A feature route that is not ported yet. */
@Composable
internal fun FeaturePlaceholder(route: AppRoutes.Route, args: Bundle?) {
    val navigator = LocalAppNavigator.current
    val params = args?.keySet()?.filter { route.pattern.contains(":$it") }?.joinToString { "$it = ${args.getString(it)}" }.orEmpty()
    Column(Modifier.fillMaxSize().background(MaterialTheme.wb.pageBackground).statusBarsPadding()) {
        IconButton(onClick = navigator::back, modifier = Modifier.padding(4.dp)) { PhosphorIcon(Ph.arrowLeft, contentDescription = null) }
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(route.name, style = MaterialTheme.typography.headlineSmall)
            Text(route.pattern, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.wb.textSecondary)
            if (params.isNotEmpty()) Text(params, style = MaterialTheme.typography.bodyMedium)
            Text("Not built yet.", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Where a new account goes until the onboarding screens are ported. */
@Composable
internal fun OnboardingPlaceholder(onContinue: () -> Unit) {
    Page("Onboarding", "Onboarding is not built yet.") {
        if (BuildConfig.DEBUG) WbButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue to Home") }
    }
}

@Composable
private fun Page(title: String, body: String, actions: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.wb.pageBackground).statusBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text(title, style = MaterialTheme.typography.headlineMedium) }
        Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.wb.textSecondary)
        Spacer(Modifier.height(8.dp))
        actions()
    }
}
