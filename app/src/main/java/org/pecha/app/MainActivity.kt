package org.pecha.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.pecha.app.core.theme.ThemeMode
import org.pecha.app.core.theme.ThemeModeController
import org.pecha.app.core.theme.WeBuddhistTheme
import org.pecha.app.core.theme.wb
import org.pecha.app.debug.ThemePreviewScreen

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var theme: ThemeModeController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // One small DataStore read, so the first frame already uses the saved
        // theme rather than the phone's (Flutter awaits it in main() too).
        runBlocking { theme.ensureInitialized() }
        setContent {
            val mode by theme.mode.collectAsState()
            val dark = mode.isDark(isSystemInDarkTheme())
            LaunchedEffect(dark) { applySystemBars(dark) }
            if (BuildConfig.DEBUG) {
                ThemePreviewScreen(themeMode = mode, onThemeMode = theme::setTheme)
            } else {
                Placeholder(mode)
            }
        }
    }

    /** Status and navigation bar icons follow the in-app theme, not the phone's. */
    private fun applySystemBars(dark: Boolean) {
        val style = if (dark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
}

@Composable
private fun Placeholder(mode: ThemeMode) {
    WeBuddhistTheme(themeMode = mode) {
        Scaffold(containerColor = MaterialTheme.wb.pageBackground) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("WeBuddhist", style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
}
