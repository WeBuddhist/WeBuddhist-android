package org.pecha.app.core.analytics

/** Used when PostHog is off or has no key in this build. */
object NoOpAnalyticsService : AnalyticsService, PersonProfileAnalytics {
    override val acceptsPersonProperties = false

    override suspend fun initialize() = Unit

    override suspend fun identify(userId: String, properties: Map<String, Any?>?) = Unit

    override suspend fun reset() = Unit

    override suspend fun track(event: String, properties: Map<String, Any?>?) = Unit

    override suspend fun setSuperProperties(properties: Map<String, Any?>) = Unit
}
