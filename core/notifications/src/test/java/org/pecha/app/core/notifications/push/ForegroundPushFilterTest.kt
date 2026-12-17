package org.pecha.app.core.notifications.push

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `foreground_push_filter_test.dart`. */
class ForegroundPushFilterTest {
    private val filter = ForegroundPushFilter()
    private val roomA = mapOf("room_id" to "a")
    private val roomB = mapOf("room_id" to "b")
    private fun room(id: String): (Map<String, String>) -> Boolean = { it["room_id"] == id }

    @Test
    fun `shows everything while nothing is claimed`() {
        assertTrue(filter.shouldShow(roomA))
        assertTrue(filter.shouldShow(emptyMap()))
    }

    @Test
    fun `a matching claim suppresses, a non-matching push still shows`() {
        filter.claim("screen", room("a"))
        assertFalse(filter.shouldShow(roomA))
        assertTrue(filter.shouldShow(roomB))
    }

    @Test
    fun `release restores display`() {
        filter.claim("screen", room("a"))
        filter.release("screen")
        assertTrue(filter.shouldShow(roomA))
    }

    @Test
    fun `releasing an owner that never claimed is a no-op`() {
        filter.claim("screen", room("a"))
        filter.release("other")
        assertFalse(filter.shouldShow(roomA))
    }

    @Test
    fun `two owners - releasing one leaves the other claim active`() {
        filter.claim("first", room("a"))
        filter.claim("second", room("b"))
        filter.release("first")
        assertTrue(filter.shouldShow(roomA))
        assertFalse(filter.shouldShow(roomB))
    }

    @Test
    fun `claiming again under the same owner replaces the matcher`() {
        filter.claim("screen", room("a"))
        filter.claim("screen", room("b"))
        assertTrue(filter.shouldShow(roomA))
        assertFalse(filter.shouldShow(roomB))
    }

    @Test
    fun `a matcher that throws does not suppress`() {
        filter.claim("broken") { error("boom") }
        assertTrue(filter.shouldShow(roomA))
    }

    @Test
    fun `a throwing matcher does not stop a later one from matching`() {
        filter.claim("broken") { error("boom") }
        filter.claim("screen", room("a"))
        assertFalse(filter.shouldShow(roomA))
    }
}
