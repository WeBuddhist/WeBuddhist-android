package org.pecha.app.core.notifications

import androidx.core.app.NotificationManagerCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `notification_channels_test.dart` (the Android parts). */
class NotificationChannelsTest {
    private val c = NotificationChannels

    @Test fun `channel ids are stable, since updated installs already hold them`() {
        assertEquals("routine_block_reminder", c.routineBlock.id)
        assertEquals("push_default_v2", c.pushDefault.id)
        assertEquals("timer_session", c.timerSession.id)
        assertEquals("timer_bell", c.timerBell.id)
    }

    @Test fun `routine block channel is high importance with sound and vibration`() {
        assertEquals("Routine Block Reminder", c.routineBlock.name)
        assertEquals(NotificationManagerCompat.IMPORTANCE_HIGH, c.routineBlock.importance)
        assertTrue(c.routineBlock.routineSound)
        assertTrue(c.routineBlock.vibration)
    }

    @Test fun `push shares the routine sound`() {
        assertEquals(NotificationManagerCompat.IMPORTANCE_HIGH, c.pushDefault.importance)
        assertTrue(c.pushDefault.routineSound)
    }

    @Test fun `the sound is res raw routine, named without its extension`() {
        assertEquals("routine", c.ROUTINE_SOUND)
    }

    @Test fun `timer session is a silent, low-importance status readout`() {
        assertEquals(NotificationManagerCompat.IMPORTANCE_LOW, c.timerSession.importance)
        assertFalse(c.timerSession.routineSound)
        assertFalse(c.timerSession.vibration)
    }

    @Test fun `timer bell uses a new id and retires the silent channels it replaces`() {
        assertTrue("timer_complete" in c.legacyIds)
        assertFalse(c.timerBell.id in c.legacyIds)
        assertEquals(NotificationManagerCompat.IMPORTANCE_HIGH, c.timerBell.importance)
        assertTrue(c.timerBell.routineSound)
    }

    @Test fun `every channel is installed and no id is used twice`() {
        assertEquals(4, c.all.size)
        assertEquals(c.all.size, c.all.map { it.id }.toSet().size)
        assertTrue(c.all.none { it.id in c.legacyIds })
    }
}
