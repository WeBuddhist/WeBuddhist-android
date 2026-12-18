package org.pecha.app.core.analytics

import org.junit.Assert.assertEquals
import org.junit.Test

/** The constants are generated from Flutter's file; these pin a few that dashboards query by name. */
class AnalyticsEventsTest {
    @Test
    fun `names match Flutter`() {
        assertEquals("deep_link_opened", AnalyticsEvents.DEEP_LINK_OPENED)
        assertEquals("\$set", AnalyticsEvents.PERSON_PROPERTIES_SET)
        assertEquals("\$groups", AnalyticsProperties.GROUPS)
        assertEquals("duration_s", AnalyticsProperties.DURATION_SECONDS)
        assertEquals("sangha", AnalyticsGroupTypes.SANGHA)
    }
}
