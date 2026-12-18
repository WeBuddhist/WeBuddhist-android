package org.pecha.app.debug

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.analytics.AnalyticsBackends
import org.pecha.app.core.analytics.AnalyticsService
import org.pecha.app.core.analytics.screens.ScreenNameTracker
import org.pecha.app.core.analytics.trackInBackground
import org.pecha.app.core.di.AppConfig
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.error.NonFatals

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AnalyticsDebugEntryPoint {
    fun analytics(): AnalyticsService

    fun backends(): AnalyticsBackends

    fun screens(): ScreenNameTracker

    fun config(): AppConfig

    @AppScope
    fun appScope(): CoroutineScope
}

private fun Context.analyticsDebug() = EntryPointAccessors.fromApplication(applicationContext, AnalyticsDebugEntryPoint::class.java)

/** Debug builds only: the device check "events show in the dashboards from a dev build", for each backend. */
@Composable
fun AnalyticsDebugScreen() {
    val deps = LocalContext.current.analyticsDebug()
    val backends = deps.backends()
    var log by remember { mutableStateOf("—") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Backends", style = MaterialTheme.typography.titleMedium)
        SelectionContainer {
            Text(
                buildString {
                    appendLine("environment: ${deps.config().environment}")
                    appendLine("posthog: ${if (backends.posthog?.acceptsPersonProperties == true) "on" else "off (no key in this env; try -PwbEnv=prod)"}")
                    appendLine("clarity: ${if (backends.clarity != null) "on" else "off (no project id in this env)"}")
                    appendLine("firebase analytics + crashlytics: on")
                    append("screen: ${deps.screens().currentScreen ?: "—"}")
                },
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Button(
            onClick = {
                deps.analytics().trackInBackground(deps.appScope(), DEBUG_TEST_EVENT, mapOf("source" to "debug_screen"))
                log = "sent $DEBUG_TEST_EVENT: PostHog Activity / Clarity custom events"
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Send test event") }

        OutlinedButton(
            onClick = {
                NonFatals.Crashlytics.record(IllegalStateException("debug non-fatal"), "AnalyticsDebugScreen")
                log = "recorded a non-fatal: Crashlytics, non-fatals, after the next start"
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Record non-fatal") }

        OutlinedButton(
            onClick = { throw RuntimeException("Debug crash from the analytics debug screen") },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Crash now") }

        Text(log, style = MaterialTheme.typography.bodySmall)
    }
}

/** Debug only; not one of Flutter's events, so not in AnalyticsEvents. */
private const val DEBUG_TEST_EVENT = "debug_test_event"
