package org.pecha.app.core.notifications.permission

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rule of Flutter `canShowNotificationPrompt` (Android branch). */
class PermissionPromptTest {
    private val t = 33 // Android 13, the first with the runtime permission

    @Test fun `granted never prompts`() {
        assertFalse(PermissionPrompt.willShowDialog(t, granted = true, shouldShowRationale = true, asked = false))
    }

    @Test fun `before Android 13 there is no dialog`() {
        assertFalse(PermissionPrompt.willShowDialog(32, granted = false, shouldShowRationale = false, asked = false))
    }

    @Test fun `never asked prompts`() {
        assertTrue(PermissionPrompt.willShowDialog(t, granted = false, shouldShowRationale = false, asked = false))
    }

    @Test fun `denied once, with a rationale, prompts again`() {
        assertTrue(PermissionPrompt.willShowDialog(t, granted = false, shouldShowRationale = true, asked = true))
    }

    @Test fun `blocked after an ask never prompts`() {
        assertFalse(PermissionPrompt.willShowDialog(t, granted = false, shouldShowRationale = false, asked = true))
    }
}
