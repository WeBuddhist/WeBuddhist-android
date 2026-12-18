package org.pecha.app.core.analytics

/** One captured `track` call. */
data class TrackedEvent(val name: String, val properties: Map<String, Any?>)

/** Records every call so a test can assert on what was sent (Flutter `recording_analytics_service.dart`). */
class RecordingAnalyticsService : AnalyticsService {
    val events = mutableListOf<TrackedEvent>()
    val identified = mutableListOf<Pair<String, Map<String, Any?>?>>()
    val superProperties = mutableListOf<Map<String, Any?>>()
    var resets = 0
        private set

    val eventNames: List<String> get() = events.map { it.name }

    override suspend fun initialize() = Unit

    override suspend fun identify(userId: String, properties: Map<String, Any?>?) {
        identified += userId to properties
    }

    override suspend fun reset() {
        resets++
    }

    override suspend fun track(event: String, properties: Map<String, Any?>?) {
        events += TrackedEvent(event, properties.orEmpty())
    }

    override suspend fun setSuperProperties(properties: Map<String, Any?>) {
        superProperties += properties
    }
}
