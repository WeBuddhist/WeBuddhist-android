package org.pecha.app.feature.more

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.navigation.LocalSignInPrompt
import org.pecha.app.core.theme.WbButton
import org.pecha.app.core.theme.WbOutlinedButton
import org.pecha.app.core.ui.PlaceholderPage

/**
 * The Me tab (Flutter `features/more`, `MeScreen`). Not ported yet: it
 * shows who is signed in, with sign-in and sign-out, and in debug builds
 * opens [debugScreens].
 */
@Composable
fun MeTab(session: SessionState, onSignOut: suspend () -> Unit, debugScreens: (@Composable () -> Unit)?) {
    val signIn = LocalSignInPrompt.current
    val s = LocalWbStrings.current
    val scope = rememberCoroutineScope()
    var debugOpen by remember { mutableStateOf(false) }
    val who = when (session) {
        is SessionState.SignedIn -> "Signed in (${session.userId ?: "no id"})"
        is SessionState.GuestAccount -> "Guest with an account (${session.userId ?: "no id"})"
        SessionState.LocalGuest -> "Guest without an account"
        SessionState.SignedOut -> "Signed out"
        SessionState.Loading -> "…"
    }
    PlaceholderPage(s.nav_me, "The Me tab is not built yet. $who.") {
        if (session !is SessionState.SignedIn) {
            WbButton(onClick = { signIn.showLoginDrawer("me") }, modifier = Modifier.fillMaxWidth()) { Text(s.sign_in) }
        }
        if (session is SessionState.SignedIn || session is SessionState.GuestAccount || session == SessionState.LocalGuest) {
            WbOutlinedButton(onClick = { scope.launch { onSignOut() } }, modifier = Modifier.fillMaxWidth()) { Text(s.logout) }
        }
        if (debugScreens != null) {
            WbOutlinedButton(onClick = { debugOpen = true }, modifier = Modifier.fillMaxWidth()) { Text("Debug screens") }
        }
    }
    if (debugOpen && debugScreens != null) {
        Dialog(onDismissRequest = { debugOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            debugScreens()
        }
    }
}
