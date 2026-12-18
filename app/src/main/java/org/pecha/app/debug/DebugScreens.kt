package org.pecha.app.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.statusBarsPadding
import org.pecha.app.core.auth.SignInHost
import org.pecha.app.core.theme.ThemeMode

/** Debug builds only: the theme preview, the auth, notifications and analytics screens, side by side in tabs. */
@Composable
fun DebugScreens(themeMode: ThemeMode, onThemeMode: (ThemeMode) -> Unit, onLanguage: (String) -> Unit, host: SignInHost) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Drawn over the Me tab: an opaque background, so no tab shows the screen beneath.
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PrimaryTabRow(selectedTabIndex = tab, modifier = Modifier.statusBarsPadding()) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Theme") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Auth") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Notifications") })
            Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Analytics") })
        }
        when (tab) {
            0 -> ThemePreviewScreen(themeMode = themeMode, onThemeMode = onThemeMode, onLanguage = onLanguage)
            1 -> AuthDebugScreen(host = host)
            2 -> NotificationDebugScreen()
            else -> AnalyticsDebugScreen()
        }
    }
}
