package org.pecha.app.core.analytics

import org.junit.Assert.assertEquals
import org.junit.Test

class AppFlavorTest {
    @Test
    fun `maps the env file's ENVIRONMENT as Flutter's Env appFlavor does`() {
        assertEquals("prod", appFlavorOf("production"))
        assertEquals("staging", appFlavorOf("staging"))
        assertEquals("dev", appFlavorOf("development"))
        assertEquals("dev", appFlavorOf(""))
    }
}
