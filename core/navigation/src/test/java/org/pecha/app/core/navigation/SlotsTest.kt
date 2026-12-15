package org.pecha.app.core.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotsTest {
    private val planProgress = Slot<String>("plan_progress")
    private val streak = Slot<Int>("streak")

    private object PlanCard : SlotContent<String> {
        @Composable
        override fun Content(params: String, modifier: Modifier) = Unit
    }

    @Test
    fun `a filled slot gives its content`() {
        val slots = Slots(mapOf(planProgress.key to PlanCard))
        assertSame(PlanCard, slots.contentOf(planProgress))
        assertTrue(slots.isFilled(planProgress))
    }

    @Test
    fun `a slot nobody fills gives nothing, so its host draws nothing`() {
        val slots = Slots(mapOf(planProgress.key to PlanCard))
        assertNull(slots.contentOf(streak))
        assertFalse(slots.isFilled(streak))
        assertNull(Slots.Empty.contentOf(planProgress))
    }
}
