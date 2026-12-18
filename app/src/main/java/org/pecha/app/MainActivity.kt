package org.pecha.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.pecha.app.core.analytics.PushAppState
import org.pecha.app.core.analytics.screens.ScreenNameTracker
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.deeplink.AirbridgeLinks
import org.pecha.app.core.deeplink.DeepLinks
import org.pecha.app.core.di.AppConfig
import org.pecha.app.core.theme.ThemeModeController
import org.pecha.app.core.theme.WeBuddhistTheme
import org.pecha.app.core.l10n.L10nController
import org.pecha.app.core.navigation.SlotContent
import org.pecha.app.core.notifications.push.PushTaps
import org.pecha.app.core.notifications.push.pushDataOf
import org.pecha.app.core.notifications.push.pushShownByApp
import org.pecha.app.core.navigation.Slots
import org.pecha.app.core.l10n.ProvideL10n
import org.pecha.app.debug.DebugScreens
import org.pecha.app.update.ForceUpdate
import org.pecha.app.update.ForceUpdateGate
import org.pecha.app.feature.auth.data.ActivityHost
import org.pecha.app.feature.auth.domain.AuthController
import org.pecha.app.feature.auth.domain.SignInController
import org.pecha.app.feature.onboarding.domain.OnboardingStatus
import org.pecha.app.navigation.AppDeps
import org.pecha.app.navigation.AppNavHost

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var theme: ThemeModeController

    @Inject lateinit var auth: AuthService

    @Inject lateinit var authController: AuthController

    @Inject lateinit var l10n: L10nController

    @Inject lateinit var signIn: SignInController

    @Inject lateinit var onboarding: OnboardingStatus

    @Inject lateinit var config: AppConfig

    /** The current intent's link went to [deepLinks] and the Airbridge SDK; kept across recreation. */
    private var intentHandled = false

    /** Blocks the app while Play has a newer version (release builds). */
    private lateinit var forceUpdate: ForceUpdate

    @Inject lateinit var deepLinks: DeepLinks

    @Inject lateinit var pushTaps: PushTaps

    @Inject lateinit var screens: ScreenNameTracker

    @Inject lateinit var slotContents: Map<String, @JvmSuppressWildcards SlotContent<*>>

    private var themeLoaded by mutableStateOf(false)

    /** The route guard has moved off the splash route: the first real screen is ready. */
    private var leftSplash by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The system splash stays up until the session is restored and the
        // saved theme and language are read, so the first frame is the right
        // screen in the right colours and words (Flutter awaits these before
        // runApp too), and the route guard has somewhere to go (a new
        // account's onboarding status is fetched first, so Home never flashes
        // before onboarding).
        installSplashScreen().setKeepOnScreenCondition { !themeLoaded || !authController.ready.value || !leftSplash }
        super.onCreate(savedInstanceState)
        forceUpdate = ForceUpdate(this, config.debug)
        lifecycleScope.launch {
            // The first launch after the update moves the Flutter theme and
            // language over: read them after that.
            auth.initialize()
            theme.ensureInitialized()
            l10n.ensureInitialized()
            themeLoaded = true
        }
        // The link the app was opened with, once: not again when the activity
        // is recreated (rotation, process restore), nor when Recents relaunches
        // the app with the intent it was first opened with.
        intentHandled = savedInstanceState?.getBoolean(KEY_INTENT_HANDLED) == true || launchedFromHistory(intent)
        // The app was not showing: a push tap here started or brought it up.
        if (!intentHandled) openIntent(intent, PushAppState.TERMINATED)
        setContent {
            val language by l10n.language.collectAsState()
            val strings by l10n.strings.collectAsState()
            ProvideL10n(language, strings) { Content() }
        }
    }

    @Composable
    private fun Content() {
        val mode by theme.mode.collectAsState()
        val dark = mode.isDark(isSystemInDarkTheme())
        LaunchedEffect(dark) { applySystemBars(dark) }
        val host = remember { ActivityHost(this) }
        val deps = remember {
            AppDeps(
                signIn = signIn,
                session = authController.state,
                sessionEvents = auth.events,
                onboarding = onboarding,
                host = host,
                signOut = { authController.logout() },
                deepLinks = deepLinks,
                pushTaps = pushTaps,
                slots = Slots(slotContents),
                learnEnabled = config.learnTabEnabled,
                debug = config.debug,
                debugScreens = if (config.debug) {
                    {
                        val current by theme.mode.collectAsState()
                        WeBuddhistTheme(themeMode = current) {
                            DebugScreens(themeMode = current, onThemeMode = theme::setTheme, onLanguage = l10n::setLanguage, host = host)
                        }
                    }
                } else {
                    null
                },
                screens = screens,
            )
        }
        val updateRequired by forceUpdate.required.collectAsState()
        WeBuddhistTheme(themeMode = mode) {
            ForceUpdateGate(required = updateRequired, onUpdate = forceUpdate::update) {
                AppNavHost(deps, onLeftSplash = { leftSplash = true })
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_INTENT_HANDLED, intentHandled)
    }

    private fun launchedFromHistory(intent: Intent?) =
        intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

    /** A link or a tapped push while the app is running (singleTask). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intentHandled = false
        openIntent(intent, PushAppState.BACKGROUND)
    }

    /**
     * A link, or a tapped push (from a notification the app or the OS showed).
     * [appState] is for analytics: a push the app showed itself was received
     * in the foreground (Flutter `PushAppState.foreground`).
     */
    private fun openIntent(intent: Intent?, appState: PushAppState) {
        deepLinks.onAppLink(intent?.dataString)
        val state = if (pushShownByApp(intent)) PushAppState.FOREGROUND else appState
        pushDataOf(intent)?.let { pushTaps.open(it, state) }
    }

    override fun onResume() {
        super.onResume()
        // The SDK reports the Airbridge links it tracks (as Flutter's
        // trackDeeplink), once per intent: resuming again (back from the
        // background, after rotation) would reopen the same link.
        if (!intentHandled) AirbridgeLinks.handleIntent(intent, deepLinks)
        intentHandled = true
        forceUpdate.check()
    }

    override fun onStart() {
        super.onStart()
        authController.resume()
        l10n.onForeground()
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

    private companion object {
        const val KEY_INTENT_HANDLED = "wb.intentHandled"
    }
}
