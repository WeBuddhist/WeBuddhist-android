package org.pecha.app.core.analytics.posthog

/**
 * The PostHog SDK calls the service makes, so its logic is tested against a
 * fake. [PostHogSdkClient] is the real one.
 */
interface PostHogClient {
    /** Sets the SDK up; called once, before any other call. */
    fun setup()

    fun capture(event: String, properties: Map<String, Any>?)

    fun screen(name: String)

    fun identify(userId: String, userProperties: Map<String, Any>?, userPropertiesSetOnce: Map<String, Any>?)

    fun reset()

    /** A super property: sent with every later event, until [reset]. */
    fun register(key: String, value: Any)
}
