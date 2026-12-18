package org.pecha.app.core.analytics.clarity

import android.util.Log
import java.util.UUID
import org.pecha.app.core.analytics.AnalyticsGroupTypes
import org.pecha.app.core.analytics.AnalyticsProperties
import org.pecha.app.core.analytics.AnalyticsService
import org.pecha.app.core.analytics.appFlavorOf

/**
 * Microsoft Clarity session recordings and heatmaps, ported from Flutter's
 * `ClarityAnalyticsService`. Clarity keeps no person profiles: events become
 * custom events, and properties become session tags to filter recordings by.
 * Every call before [initialize] has started the SDK is dropped.
 */
class ClarityAnalyticsService(
    private val client: ClarityClient,
    private val environment: String,
    private val newAnonymousId: () -> String = { "anon-${UUID.randomUUID()}" },
) : AnalyticsService {

    @Volatile
    private var started = false

    /** Sanghas seen this session, kept as one multi-value tag so recordings can be filtered by group. */
    private val sanghas = linkedSetOf<String>()

    override suspend fun initialize() = start()

    /**
     * Starts the SDK. Not suspending, so `Application.onCreate` can call it
     * before the first activity: Clarity follows activities through lifecycle
     * callbacks, and one already resumed when it starts may go unrecorded.
     */
    fun start() {
        if (started) return
        if (!client.start()) {
            Log.w(TAG, "CLARITY_PROJECT_ID is not a valid Clarity project id")
            return
        }
        started = true
        client.setCustomTag("environment", environment)
        client.setCustomTag("app_flavor", appFlavorOf(environment))
        Log.i(TAG, "Clarity enabled for ${appFlavorOf(environment)}")
    }

    override suspend fun identify(userId: String, properties: Map<String, Any?>?) {
        if (!started) return
        client.setCustomUserId(userId)
        if (properties != null) setSuperProperties(properties)
    }

    /**
     * Clarity cannot unset the custom user id and carries tags into new
     * sessions, so logout swaps in a fresh anonymous id, blanks the sangha tag
     * and cuts a new session. Nothing recorded from here on is attributed to
     * the previous user or their groups.
     */
    override suspend fun reset() {
        if (!started) return
        val hadSanghas = synchronized(sanghas) { sanghas.isNotEmpty().also { sanghas.clear() } }
        if (hadSanghas) client.setCustomTag(AnalyticsGroupTypes.SANGHA, "none")
        client.setCustomUserId(newAnonymousId())
        client.startNewSession()
    }

    /** The bare name keeps the dashboard's custom-event filter clean; a second event carries the non-sensitive properties into the recording timeline. */
    override suspend fun track(event: String, properties: Map<String, Any?>?) {
        // PostHog's own events (`$set`) only carry person properties.
        if (!started || event.startsWith("$")) return
        client.sendCustomEvent(event)
        formatEventDetails(event, properties)?.let(client::sendCustomEvent)
        tagSangha(properties)
    }

    override suspend fun setSuperProperties(properties: Map<String, Any?>) {
        if (!started) return
        for ((key, value) in tagEntries(properties)) client.setCustomTag(key, value)
    }

    /** Names the screen heatmaps and recordings are grouped by. */
    fun setScreen(name: String) {
        if (started) client.setCurrentScreenName(name)
    }

    private fun tagSangha(properties: Map<String, Any?>?) {
        val groupId = properties?.get(AnalyticsProperties.GROUP_ID)
        if (groupId !is String || groupId.isEmpty()) return
        val all = synchronized(sanghas) { if (sanghas.add(groupId)) sanghas.toTypedArray() else null } ?: return
        client.setCustomTag(AnalyticsGroupTypes.SANGHA, *all)
    }

    companion object {
        private const val TAG = "ClarityAnalytics"

        /** Clarity custom events are one string of at most this many characters. */
        const val CUSTOM_EVENT_MAX_LENGTH = 254

        /** Property keys that never reach Clarity; mirrors the PostHog redaction. */
        private val REDACTED_KEYS = setOf("email", "id_token", "access_token")

        private val WHITESPACE = Regex("\\s+")

        /** `event key=value key=value`, or null when no property survives redaction. Cut to Clarity's custom event limit. */
        fun formatEventDetails(event: String, properties: Map<String, Any?>?): String? {
            if (properties == null) return null
            val parts = tagEntries(properties).map { (k, v) -> "$k=$v" }
            if (parts.isEmpty()) return null
            return "$event ${parts.joinToString(" ")}".take(CUSTOM_EVENT_MAX_LENGTH)
        }

        /** Drops nulls, redacted keys, PostHog's `$` keys and blank values; collapses whitespace. */
        fun tagEntries(properties: Map<String, Any?>): List<Pair<String, String>> = properties.mapNotNull { (key, value) ->
            if (value == null || key in REDACTED_KEYS || key.startsWith("$")) return@mapNotNull null
            val text = value.toString().replace(WHITESPACE, " ").trim()
            if (text.isEmpty()) null else key to text
        }
    }
}
