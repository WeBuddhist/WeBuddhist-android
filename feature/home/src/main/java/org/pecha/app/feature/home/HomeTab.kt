package org.pecha.app.feature.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.navigation.AppRoutes
import org.pecha.app.core.navigation.LocalAppNavigator
import org.pecha.app.core.navigation.LocalSignInPrompt
import org.pecha.app.core.theme.WbOutlinedButton
import org.pecha.app.core.ui.PlaceholderPage

/** The Home tab (Flutter `HomeScreen`). Not ported yet. */
@Composable
fun HomeTab(debug: Boolean) {
    PlaceholderPage(LocalWbStrings.current.nav_home, "Home is not built yet.") { if (debug) GuardLinks() }
}

/** Debug: routes that show what the guard does for each kind of user. */
@Composable
private fun GuardLinks() {
    val navigator = LocalAppNavigator.current
    val signIn = LocalSignInPrompt.current
    Text("Guard checks", style = MaterialTheme.typography.titleSmall)
    listOf(
        "/home/series/42" to "Series (guests may)",
        AppRoutes.MALA to "Mala (accounts only)",
        AppRoutes.TIMERS to "Timers (blocked for guests)",
        AppRoutes.ABOUT to "About (shell page)",
        "/reader/abc" to "Reader (root page)",
    ).forEach { (location, label) -> WbOutlinedButton(onClick = { navigator.open(location) }, modifier = Modifier.fillMaxWidth()) { Text(label) } }
    WbOutlinedButton(onClick = { signIn.showLoginDrawer("debug") }, modifier = Modifier.fillMaxWidth()) { Text("Show the sign-in sheet") }
}
