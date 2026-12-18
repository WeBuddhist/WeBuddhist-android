package org.pecha.app.core.analytics.clarity

/**
 * The Clarity SDK calls the service makes, so its logic is tested against a
 * fake. [ClaritySdkClient] is the real one.
 */
interface ClarityClient {
    /** Starts recording; false when the project id is not a valid one. Call on the main thread. */
    fun start(): Boolean

    fun setCustomUserId(userId: String)

    /** A tag on the current session; several [values] make it multi-valued. */
    fun setCustomTag(key: String, vararg values: String)

    fun sendCustomEvent(event: String)

    fun setCurrentScreenName(name: String)

    fun startNewSession()
}
