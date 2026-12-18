package org.pecha.app.core.analytics.appopen

import android.content.Context
import android.util.Log

/**
 * What an install from before the open tracking existed left behind. [build]
 * is null when the install is known only from other app data, so the
 * previous version cannot be told.
 */
data class LegacyInstall(val version: String? = null, val build: String? = null)

/**
 * Finds an install of a Flutter version from before the open tracking existed
 * (Flutter `readLegacyInstall`). Later Flutter versions already wrote the
 * open keys themselves, and [AppOpenAnalytics.migrate] then never asks.
 *
 * First choice is the version PostHog's SDK stored in its
 * `posthog-android-<token>` prefs, which gives the previous version and
 * build; it must be read before PostHog is set up, which rewrites it. Then
 * any value the Flutter app saved in its `FlutterSharedPreferences` file.
 */
fun readLegacyInstall(context: Context, posthogToken: String): LegacyInstall? {
    val posthog = context.getSharedPreferences("posthog-android-$posthogToken", Context.MODE_PRIVATE).all
    fromPostHogPrefs(posthog["version"], posthog["build"])?.let { return it }
    return try {
        val flutter = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        if (flutter.all.isNotEmpty()) LegacyInstall() else null
    } catch (e: RuntimeException) {
        Log.w("AppOpenAnalytics", "Reading app preferences for migration failed: ${e.javaClass.name}")
        null
    }
}

/** PostHog stored `build` as an int, or a string in older SDKs. */
internal fun fromPostHogPrefs(version: Any?, build: Any?): LegacyInstall? {
    val v = version as? String
    val b = when (build) {
        is Number -> build.toLong().toString()
        is String -> build
        else -> null
    }
    if (v == null && b == null) return null
    return LegacyInstall(v, b)
}
