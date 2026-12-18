package org.pecha.app.core.notifications.push

import android.content.Intent
import android.os.Bundle

/**
 * The data of a tapped push on the intent that opened the app, or null
 * when no push was tapped. Two ways in:
 * - a push the app showed in the foreground carries it in
 *   [AndroidForegroundPushDisplay.EXTRA_PUSH_DATA];
 * - a push the OS showed in the background has FCM put its data straight
 *   on the launch intent's extras, next to FCM's own `google.` keys.
 */
fun pushDataOf(intent: Intent?): Map<String, String>? = try {
    val extras = intent?.extras
    when {
        extras == null -> null
        else -> extras.getBundle(AndroidForegroundPushDisplay.EXTRA_PUSH_DATA)?.let(::stringsOf) ?: pushDataOfExtras(stringsOf(extras))
    }
} catch (e: RuntimeException) {
    // The activity is exported: another app's extras may not unparcel here
    // (BadParcelableException). Not a push, and no reason to crash.
    null
}

/** Whether the tapped push is one the app showed itself, while it was in the foreground (Flutter's `foreground` app state). */
fun pushShownByApp(intent: Intent?): Boolean = try {
    intent?.extras?.containsKey(AndroidForegroundPushDisplay.EXTRA_PUSH_DATA) == true
} catch (e: RuntimeException) {
    false
}

/** FCM's launch-intent extras without its own keys; null when they are not FCM's (no `google.message_id`). */
fun pushDataOfExtras(extras: Map<String, String>): Map<String, String>? {
    if (FCM_MESSAGE_ID !in extras) return null
    return extras.filterKeys { key -> FCM_PREFIXES.none(key::startsWith) && key !in FCM_KEYS }
}

private fun stringsOf(bundle: Bundle): Map<String, String> = buildMap {
    for (key in bundle.keySet()) {
        @Suppress("DEPRECATION") // any type: only strings are kept
        (bundle.get(key) as? String)?.let { put(key, it) }
    }
}

private const val FCM_MESSAGE_ID = "google.message_id"
private val FCM_PREFIXES = listOf("google.", "gcm.")
private val FCM_KEYS = setOf("from", "collapse_key")
