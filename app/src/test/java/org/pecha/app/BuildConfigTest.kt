package org.pecha.app

import org.junit.Assert.assertTrue
import org.junit.Test

class BuildConfigTest {
    @Test
    fun applicationIdKeepsThePlayListingPackage() {
        assertTrue(BuildConfig.APPLICATION_ID.startsWith("org.pecha.app"))
    }
}
