package org.pecha.app.update

import com.google.android.play.core.install.model.UpdateAvailability
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForceUpdateTest {
    @Test
    fun `a newer version on Play, or an update under way, blocks the app`() {
        assertTrue(ForceUpdate.isUpdateRequired(UpdateAvailability.UPDATE_AVAILABLE, debug = false))
        assertTrue(ForceUpdate.isUpdateRequired(UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS, debug = false))
    }

    @Test
    fun `no update, an unknown answer, or a debug build never blocks`() {
        assertFalse(ForceUpdate.isUpdateRequired(UpdateAvailability.UPDATE_NOT_AVAILABLE, debug = false))
        assertFalse(ForceUpdate.isUpdateRequired(UpdateAvailability.UNKNOWN, debug = false))
        assertFalse(ForceUpdate.isUpdateRequired(UpdateAvailability.UPDATE_AVAILABLE, debug = true))
    }
}
