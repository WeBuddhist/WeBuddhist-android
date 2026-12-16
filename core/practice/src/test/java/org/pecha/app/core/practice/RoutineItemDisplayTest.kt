package org.pecha.app.core.practice

import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.pecha.app.core.l10n.StringTable
import org.pecha.app.core.l10n.WbStrings

/** Ported from Flutter `routine_item_display_test.dart` (WeBuddhist-app d3a07e671), with the `app_en.arb` values. */
class RoutineItemDisplayTest {
    private val en = WbStrings(
        StringTable(
            "en",
            listOf(
                mapOf(
                    "timer_minute_session" to "{minutes} min session",
                    "routine_block_default_title" to "{title} +{count} more",
                ),
            ),
        ),
    )

    private fun item(title: String) = RoutineItem(id = title, title = title, type = RoutineItemType.SERIES)

    private fun block(title: String? = null, items: List<RoutineItem> = emptyList()) =
        RoutineBlock(time = LocalTime.of(7, 0), title = title, items = items)

    @Test
    fun `keeps the user-given title`() {
        val block = block(title = "Evening practice", items = listOf(item("Morning chants"), item("Heart Sutra")))
        assertEquals("Evening practice", routineBlockDisplayTitle(block, en))
    }

    @Test
    fun `uses the only item name when untitled`() {
        assertEquals("Bodhisattva Challenge", routineBlockDisplayTitle(block(items = listOf(item("Bodhisattva Challenge"))), en))
    }

    @Test
    fun `adds +N more when untitled with several items`() {
        val block = block(items = listOf(item("Morning chants"), item("Heart Sutra"), item("Tara"), item("Mani")))
        assertEquals("Morning chants +3 more", routineBlockDisplayTitle(block, en))
    }

    @Test
    fun `treats an empty title as untitled`() {
        assertEquals("Morning chants", routineBlockDisplayTitle(block(title = "", items = listOf(item("Morning chants"))), en))
    }

    @Test
    fun `is null with neither a title nor items`() {
        assertNull(routineBlockDisplayTitle(block(), en))
    }

    @Test
    fun `skips items with a blank label`() {
        assertEquals("Heart Sutra +2 more", routineBlockDisplayTitle(block(items = listOf(item(""), item("  "), item("Heart Sutra"))), en))
    }

    @Test
    fun `is null when every item label is blank`() {
        // A timer without a positive duration falls back to its stored title.
        val block = block(items = listOf(item(""), RoutineItem(id = "t", title = "", type = RoutineItemType.TIMER)))
        assertNull(routineBlockDisplayTitle(block, en))
    }

    @Test
    fun `uses the localized timer label for a timer item`() {
        val block = block(
            items = listOf(
                RoutineItem(id = "t", title = "stored title", type = RoutineItemType.TIMER, durationMs = 10 * 60000),
                item("Heart Sutra"),
            ),
        )
        assertEquals("10 min session +1 more", routineBlockDisplayTitle(block, en))
    }
}
