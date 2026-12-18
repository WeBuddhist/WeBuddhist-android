package org.pecha.app.core.analytics

import android.util.Log
import kotlin.coroutines.cancellation.CancellationException

/**
 * Sends every call to each backend in turn, so features keep depending on one
 * [AnalyticsService]. A failing backend never blocks the others.
 */
class CompositeAnalyticsService(private val services: List<AnalyticsService>) :
    AnalyticsService,
    PersonProfileAnalytics {

    /** True when a backend that keeps person profiles is taking them. One that keeps none (Clarity) does not count. */
    override val acceptsPersonProperties: Boolean
        get() = services.filterIsInstance<PersonProfileAnalytics>().any { it.acceptsPersonProperties }

    override suspend fun initialize() = each { it.initialize() }

    override suspend fun identify(userId: String, properties: Map<String, Any?>?) = each { it.identify(userId, properties) }

    override suspend fun reset() = each { it.reset() }

    override suspend fun track(event: String, properties: Map<String, Any?>?) = each { it.track(event, properties) }

    override suspend fun setSuperProperties(properties: Map<String, Any?>) = each { it.setSuperProperties(properties) }

    private suspend fun each(call: suspend (AnalyticsService) -> Unit) {
        for (service in services) {
            try {
                call(service)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "${service.javaClass.simpleName} call failed: ${e.javaClass.name}")
            }
        }
    }

    private companion object {
        const val TAG = "CompositeAnalytics"
    }
}
