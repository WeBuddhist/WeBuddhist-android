package org.pecha.app.core.analytics

import android.util.Log
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Fire and forget (Flutter `trackInBackground`): analytics never delays a
 * user action or turns a success into a failure, so a failed capture is only
 * logged. [scope] should be the app scope (`@AppScope`), so the event still
 * goes out when the screen that sent it closes.
 */
fun AnalyticsService.trackInBackground(scope: CoroutineScope, event: String, properties: Map<String, Any?>) {
    scope.launch {
        try {
            track(event, properties)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Analytics", "Failed to track $event: ${e.javaClass.name}")
        }
    }
}
