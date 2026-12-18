package org.pecha.app.core.analytics

import org.pecha.app.core.analytics.clarity.ClarityAnalyticsService
import org.pecha.app.core.analytics.posthog.PostHogAnalyticsService

/**
 * The backends this build runs: PostHog when it is on (Flutter
 * `PostHogAnalyticsService.create`), Clarity when it is on and has a project
 * id (Flutter `ClarityAnalyticsService.isEnabled`). Either may be null.
 */
class AnalyticsBackends(val posthog: PostHogAnalyticsService?, val clarity: ClarityAnalyticsService?) {
    /** PostHog, or the no-op service in its place, plus Clarity: as Flutter's `analyticsServiceProvider`. */
    val service: AnalyticsService = run {
        val primary: AnalyticsService = posthog ?: NoOpAnalyticsService
        if (clarity == null) primary else CompositeAnalyticsService(listOf(primary, clarity))
    }
}
