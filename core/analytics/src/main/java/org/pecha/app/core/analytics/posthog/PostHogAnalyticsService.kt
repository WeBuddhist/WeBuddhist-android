package org.pecha.app.core.analytics.posthog

import android.util.Log
import org.pecha.app.core.analytics.AnalyticsGroupTypes
import org.pecha.app.core.analytics.AnalyticsProperties
import org.pecha.app.core.analytics.AnalyticsService
import org.pecha.app.core.analytics.ForegroundGate
import org.pecha.app.core.analytics.PersonProfileAnalytics
import org.pecha.app.core.analytics.appFlavorOf

/** Property keys blanked before an event leaves the device (Flutter `_redactedKeys`). */
internal val REDACTED_KEYS = listOf("email", "id_token", "access_token", "phone", "name", "username")

/** Blanks the [REDACTED_KEYS] present in [properties], in place: PostHog's `beforeSend`. */
fun redactPii(properties: MutableMap<String, Any>) {
    for (key in REDACTED_KEYS) if (key in properties) properties[key] = "***"
}

/**
 * PostHog-backed analytics, ported from Flutter's `PostHogAnalyticsService`.
 * Every call before [initialize] has set the SDK up is dropped. Events,
 * identifies and screens wait on [gate] until the UI is first shown; super
 * properties and [reset] only change local state and stay immediate.
 */
class PostHogAnalyticsService(
    private val client: PostHogClient,
    private val apiKey: String,
    private val environment: String,
    private val debug: Boolean,
    private val appVersion: String,
    private val buildNumber: String,
    val gate: ForegroundGate = ForegroundGate(),
) : AnalyticsService,
    PersonProfileAnalytics {

    @Volatile
    private var initialized = false

    /** The last UI and content language registered, put back after [reset]: the device's languages don't change with the account. */
    private val languageProperties = mutableMapOf<String, Any>()

    override val acceptsPersonProperties: Boolean get() = initialized

    override suspend fun initialize() {
        if (initialized) return
        if (apiKey.isBlank()) {
            Log.w(TAG, "POSTHOG_API_KEY missing: analytics disabled")
            return
        }
        client.setup()
        // Before registering: setSuperProperties is a no-op until this is set.
        initialized = true
        registerDefaultSuperProperties()
        Log.i(TAG, "PostHog initialized for ${appFlavorOf(environment)}")
    }

    override suspend fun identify(userId: String, properties: Map<String, Any?>?) {
        if (!initialized) return
        val setOnce = setOnceProperties(properties, appVersion.ifBlank { null })
        val userProperties = sanitize(properties)
        gate.run { client.identify(userId, userProperties, setOnce) }
    }

    override suspend fun reset() {
        if (!initialized) return
        // Anything held back belonged to the identity being dropped.
        gate.discardPending()
        client.reset()
        registerDefaultSuperProperties()
        setSuperProperties(synchronized(languageProperties) { languageProperties.toMap() })
    }

    override suspend fun track(event: String, properties: Map<String, Any?>?) {
        if (!initialized) return
        val sanitized = sanitize(withSanghaGroup(properties))
        gate.run { client.capture(event, sanitized) }
    }

    override suspend fun setSuperProperties(properties: Map<String, Any?>) {
        if (!initialized) return
        synchronized(languageProperties) {
            for (key in LANGUAGE_KEYS) properties[key]?.let { languageProperties[key] = it }
        }
        for ((key, value) in properties) if (value != null) client.register(key, value)
    }

    /** One `$screen` per change of the visible screen; until the UI is first shown it waits on the gate, like events. */
    suspend fun captureScreen(screenName: String) {
        if (!initialized) return
        gate.run { client.screen(screenName) }
    }

    /** The Application Installed / Updated / Opened / Backgrounded events. They decide when the gate opens, so they skip it. */
    fun captureLifecycleEvent(event: String, properties: Map<String, Any>) {
        if (!initialized) return
        client.capture(event, properties.ifEmpty { null })
    }

    private suspend fun registerDefaultSuperProperties() {
        setSuperProperties(
            mapOf(
                "environment" to environment,
                "app_flavor" to appFlavorOf(environment),
                "build_mode" to buildMode(debug),
                "platform" to "android",
                "app_version" to appVersion.ifBlank { null },
                "build_number" to buildNumber.ifBlank { null },
            ),
        )
    }

    companion object {
        private const val TAG = "PostHogAnalytics"
        private val LANGUAGE_KEYS = listOf(AnalyticsProperties.UI_LANGUAGE, AnalyticsProperties.CONTENT_LANGUAGE)

        /**
         * `debug` for a build run from a developer's machine, `release` for a
         * store build. Sent as `build_mode` so local runs can be filtered out
         * of real-user data. Android has no profile mode.
         */
        fun buildMode(debug: Boolean) = if (debug) "debug" else "release"

        /**
         * `first_app_version`, sent only with a real login. Only a login
         * passes person [properties]; a restored session on a cold start
         * passes none, and sending it there would make PostHog record a
         * profile update every launch.
         */
        fun setOnceProperties(properties: Map<String, Any?>?, appVersion: String?): Map<String, Any>? {
            if (properties == null || appVersion == null) return null
            return mapOf(AnalyticsProperties.FIRST_APP_VERSION to appVersion)
        }

        /** An event with a `group_id` belongs to that sangha. PostHog reads `$groups` per event, so nothing lingers once the user leaves the group. */
        fun withSanghaGroup(properties: Map<String, Any?>?): Map<String, Any?>? {
            val groupId = properties?.get(AnalyticsProperties.GROUP_ID)
            if (groupId !is String || groupId.isEmpty()) return properties
            return properties + (AnalyticsProperties.GROUPS to mapOf(AnalyticsGroupTypes.SANGHA to groupId))
        }

        /** Drops null values; null when nothing is left. */
        fun sanitize(properties: Map<String, Any?>?): Map<String, Any>? {
            if (properties.isNullOrEmpty()) return null
            val sanitized = buildMap { for ((k, v) in properties) if (v != null) put(k, v) }
            return sanitized.ifEmpty { null }
        }
    }
}
