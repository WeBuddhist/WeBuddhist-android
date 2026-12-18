package org.pecha.app.core.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from the `NotificationIdScheme` group of Flutter `notification_sync_engine_test.dart`. */
class NotificationIdSchemeTest {
    private val s = NotificationIdScheme

    @Test fun `isOurs covers all owned ranges, legacy plan and series included`() {
        listOf(800, 1500, 9999, 9_000_000, 10_000_000, 20_000_000, 21_000_000, 23_000_000, 24_000_000, 25_000_000)
            .forEach { assertTrue("$it", s.isOurs(it)) }
        assertFalse(s.isOurs(50)) // system range
        assertFalse(s.isOurs(30_000_000)) // outside
    }

    @Test fun `isRoutineDailyRepeat covers recitation, mala, timer and collection ranges only`() {
        listOf(5555, s.accumulatorBlockId(5555), s.timerStartId(5555), s.groupCollectionId(5555), s.myCollectionId(5555), s.groupAccumulatorId(5555))
            .forEach { assertTrue("$it", s.isRoutineDailyRepeat(it)) }
        assertFalse(s.isRoutineDailyRepeat(9_000_000)) // legacy plan one-shot
        assertFalse(s.isRoutineDailyRepeat(10_000_000)) // legacy plan series
        assertFalse(s.isRoutineDailyRepeat(810)) // legacy special
    }

    @Test fun `a block's ids for each item kind never collide`() {
        val blockId = 5555
        val ids = listOf(blockId, s.accumulatorBlockId(blockId), s.timerStartId(blockId), s.groupCollectionId(blockId), s.myCollectionId(blockId), s.groupAccumulatorId(blockId))
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun `timer session ids are not ours, so a routine sync never cancels a running timer`() {
        listOf(s.TIMER_SESSION_ONGOING_ID, s.TIMER_SESSION_COMPLETE_ID, s.TIMER_SESSION_START_ID)
            .forEach { assertFalse("$it", s.isOurs(it)) }
    }

    // Expected values from Flutter's FNV-1a (`RoutineBlock._generateStableNotificationId`):
    // an id changing here would orphan every reminder Flutter scheduled.
    @Test fun `block ids match Flutter's FNV-1a hash`() {
        assertEquals(537_601, s.blockNotificationId("3f2a9c1e-8b7d-4e6f-a5c4-1d2e3f4a5b6c"))
        assertEquals(836_049, s.blockNotificationId("a"))
        assertEquals(307_429, s.blockNotificationId(""))
    }

    @Test fun `block ids stay in the routine block range`() {
        repeat(500) {
            val id = s.blockNotificationId(java.util.UUID.randomUUID().toString())
            assertTrue("$id", id in s.ROUTINE_BLOCK_MIN..s.ROUTINE_BLOCK_MAX)
        }
    }
}
