package org.pecha.app.core.notifications.push

import android.util.Log

/**
 * Screens that already show what a push is about claim it while they are in
 * front, so its banner is not shown: the member is looking at it, and the
 * banner's tap would lead back to where they are. Ported from Flutter
 * `ForegroundPushFilter`.
 *
 * Knows nothing about rooms or routes: each screen brings its own matcher.
 * Only foreground pushes ask; the OS shows background ones before the app runs.
 */
class ForegroundPushFilter {
    private val claims = LinkedHashMap<Any, (Map<String, String>) -> Boolean>()

    /**
     * Registers [matcher] under [owner], an identity the screen keeps (its
     * ViewModel, say). Keyed by owner so a screen only releases its own, and
     * two stacked screens keep both claims. Claiming again replaces it.
     */
    @Synchronized
    fun claim(owner: Any, matcher: (Map<String, String>) -> Boolean) {
        claims[owner] = matcher
    }

    /** Drops [owner]'s claim. Unknown owners are ignored. */
    @Synchronized
    fun release(owner: Any) {
        claims.remove(owner)
    }

    /**
     * Whether the banner for a push carrying [data] should show. A matcher
     * that throws counts as no match: a broken one must never hide pushes
     * about something else.
     */
    fun shouldShow(data: Map<String, String>): Boolean {
        val matchers = synchronized(this) { claims.values.toList() }
        for (matcher in matchers) {
            try {
                if (matcher(data)) return false
            } catch (e: Exception) {
                runCatching { Log.w(TAG, "Push matcher threw; treating as no match", e) }
            }
        }
        return true
    }

    private companion object {
        const val TAG = "ForegroundPushFilter"
    }
}
