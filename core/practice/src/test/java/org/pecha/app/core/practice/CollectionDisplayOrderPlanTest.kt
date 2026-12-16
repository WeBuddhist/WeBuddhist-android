package org.pecha.app.core.practice

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Ported from Flutter `collection_display_order_plan_test.dart` (WeBuddhist-app d3a07e671). */
class CollectionDisplayOrderPlanTest {
    /**
     * Sends [patches] one at a time to a server that keeps `display_order`
     * unique among active items; returns the keys sorted by their final order.
     */
    private fun saveLikeServer(
        current: Map<String, Double>,
        patches: List<Pair<String, Double>>,
        reserved: List<Double> = emptyList(),
    ): List<String> {
        val server = current.toMutableMap()
        for ((key, value) in patches) {
            if (value in reserved || server.any { it.key != key && it.value == value }) fail("PATCH $key=$value collides with an active item")
            server[key] = value
        }
        return server.keys.sortedBy { server.getValue(it) }
    }

    private fun Map<String, Double>.patches() = entries.map { it.key to it.value }

    @Test
    fun `sends nothing when the order is unchanged`() {
        assertTrue(planDisplayOrderUpdates(listOf("a", "b", "c"), mapOf("a" to 1.0, "b" to 2.0, "c" to 3.0)).isEmpty())
    }

    @Test
    fun `moves only the dragged chant`() {
        val current = mapOf("a" to 1.0, "b" to 2.0, "c" to 3.0, "d" to 4.0)

        val toTop = planDisplayOrderUpdates(listOf("d", "a", "b", "c"), current)
        val toEnd = planDisplayOrderUpdates(listOf("b", "c", "d", "a"), current)
        val between = planDisplayOrderUpdates(listOf("a", "d", "b", "c"), current)

        assertEquals(setOf("d"), toTop.keys)
        assertTrue(toTop.getValue("d") < 1)
        assertEquals(mapOf("a" to 5.0), toEnd)
        assertEquals(mapOf("d" to 1.5), between)
    }

    @Test
    fun `never reuses an order the server gave a newly added chant`() {
        // Add "c", remove "z" (the last), drag "a" between "b" and "c": the
        // server gives "c" max + 1 = 3, so a=3 would break uniqueness.
        val saved = mapOf("a" to 1.0, "b" to 2.0, "c" to 3.0)

        val updates = planDisplayOrderUpdates(listOf("b", "a", "c"), saved)

        assertEquals(mapOf("a" to 2.5), updates)
        assertEquals(listOf("b", "a", "c"), saveLikeServer(saved, updates.patches()))
    }

    @Test
    fun `writes succeed in any order without a uniqueness clash`() {
        // "a" lands between "b" (2) and "d" (4); 3 still belongs to "c" until "c" is written.
        val current = mapOf("a" to 1.0, "b" to 2.0, "c" to 3.0, "d" to 4.0)
        val target = listOf("b", "a", "d", "c")

        val updates = planDisplayOrderUpdates(target, current)

        assertFalse(3.0 in updates.values)
        assertEquals(target, saveLikeServer(current, updates.patches()))
        assertEquals(target, saveLikeServer(current, updates.patches().reversed()))
    }

    @Test
    fun `skips values still held by chants outside the list`() {
        val updates = planDisplayOrderUpdates(listOf("b", "a"), mapOf("a" to 1.0, "b" to 2.0), reservedOrders = listOf(3.0))

        assertEquals(mapOf("a" to 4.0), updates)
    }

    @Test
    fun `renumbers above the maximum once a gap is too narrow`() {
        // The next double after 1.0: nothing fits between.
        val current = mapOf("a" to 1.0, "b" to Math.nextUp(1.0), "c" to 3.0, "x" to 10.0)
        val target = listOf("a", "x", "b", "c")

        val updates = planDisplayOrderUpdates(target, current)

        assertEquals(mapOf("a" to 11.0, "x" to 12.0, "b" to 13.0, "c" to 14.0), updates)
        assertEquals(target, saveLikeServer(current, updates.patches()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects a chant with no current order`() {
        planDisplayOrderUpdates(listOf("a", "b"), mapOf("a" to 1.0))
    }

    @Test
    fun `any rearrangement saves in the arranged order`() {
        val random = Random(7)
        repeat(500) {
            val count = 2 + random.nextInt(11)
            val keys = List(count) { "k$it" }
            // Whole and fractional orders, as repeated drops leave behind.
            val pool = mutableSetOf<Double>()
            while (pool.size < count + 3) pool += random.nextInt(4 * count).toDouble() / (1 + random.nextInt(3))
            val values = pool.shuffled(random)
            val current = keys.indices.associate { keys[it] to values[it] }
            val reserved = values.subList(count, values.size)
            val target = keys.shuffled(random)

            val updates = planDisplayOrderUpdates(target, current, reserved)

            val reason = "current=$current target=$target reserved=$reserved"
            assertEquals(reason, target, saveLikeServer(current, updates.patches(), reserved))
            assertEquals(reason, target, saveLikeServer(current, updates.patches().reversed(), reserved))
        }
    }
}
