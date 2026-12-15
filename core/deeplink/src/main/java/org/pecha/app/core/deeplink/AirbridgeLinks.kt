package org.pecha.app.core.deeplink

import android.app.Application
import android.content.Intent
import android.util.Log
import co.ab180.airbridge.Airbridge
import co.ab180.airbridge.AirbridgeLogLevel
import co.ab180.airbridge.AirbridgeOptionBuilder

/**
 * The Airbridge SDK: install attribution, and the deep links of Airbridge
 * tracking links (`*.airbridge.io`, `*.abr.ge`, `join.webuddhist.com`,
 * `webuddhist://`), including deferred ones (tapped before the app was
 * installed). Its links go to [DeepLinks.onAirbridgeLink].
 *
 * Options as the Flutter app's `airbridge.json`.
 */
object AirbridgeLinks {
    private const val TAG = "AirbridgeLinks"
    private var started = false

    /** Starts the SDK in `Application.onCreate`. Without credentials (a local build without them) it stays off. */
    fun initialize(app: Application, appName: String, sdkToken: String, links: DeepLinks) {
        if (appName.isBlank() || sdkToken.isBlank()) {
            Log.i(TAG, "No Airbridge app name or token: Airbridge is off")
            return
        }
        Airbridge.initializeSDK(
            app,
            AirbridgeOptionBuilder(appName, sdkToken)
                .setSDKEnabled(true)
                .setLogLevel(AirbridgeLogLevel.INFO)
                .setAutoStartTrackingEnabled(true)
                .setSessionTimeout(300)
                .setHashUserInformationEnabled(true)
                .setTrackAirbridgeDeeplinkOnlyEnabled(true)
                .setCustomDomains(listOf("join.webuddhist.com"))
                .build(),
        )
        started = true
        Airbridge.handleDeferredDeeplink(
            onSuccess = { uri -> uri?.let { links.onAirbridgeLink(it.toString()) } },
            onFailure = { Log.d(TAG, "Deferred deep link failed: ${it.localizedMessage}") },
        )
    }

    /** Hands the activity's intent to the SDK; call from `onResume`, as the SDK asks. */
    fun handleIntent(intent: Intent?, links: DeepLinks) {
        if (!started || intent == null) return
        Airbridge.handleDeeplink(
            intent = intent,
            onSuccess = { uri -> links.onAirbridgeLink(uri.toString()) },
            onFailure = { Log.d(TAG, "Deep link failed: ${it.localizedMessage}") },
        )
    }
}
