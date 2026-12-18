package org.pecha.app.core.analytics

/**
 * Product analytics. Features depend on this interface, never on PostHog or
 * Clarity (Flutter `analytics_service.dart`). Property values that are null
 * are dropped before they leave the device.
 */
interface AnalyticsService {
    suspend fun initialize()

    suspend fun identify(userId: String, properties: Map<String, Any?>? = null)

    suspend fun reset()

    suspend fun track(event: String, properties: Map<String, Any?>? = null)

    /** Properties added to every later event. */
    suspend fun setSuperProperties(properties: Map<String, Any?>)
}

/**
 * A backend that keeps person profiles and can say whether it is taking them
 * right now. PostHog is one; Clarity keeps none.
 */
interface PersonProfileAnalytics {
    /** False while a person property sent now would be dropped: the backend is off in this build, or did not start. */
    val acceptsPersonProperties: Boolean
}

/**
 * Whether a `$set` sent now reaches a person profile. A caller that keeps a
 * note of what it already sent checks this first, so a value dropped here is
 * sent again later and not remembered as sent. A service that cannot say (a
 * test double) is taken to accept it.
 */
val AnalyticsService.canStorePersonProperties: Boolean
    get() = this !is PersonProfileAnalytics || acceptsPersonProperties
