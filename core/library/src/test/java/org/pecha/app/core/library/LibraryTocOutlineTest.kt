package org.pecha.app.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ported from the `buildTocOutline` group of Flutter
 * `test/features/library/domain/library_toc_sections_test.dart`
 * (WeBuddhist-app 19a2d0e2a). Its `buildTocSections` tests come with
 * `:core:texts`.
 */
class LibraryTocOutlineTest {
    private val toc = listOf(
        LibraryTocSection(
            id = "A",
            title = mapOf("en" to "Alpha"),
            spanStart = 0,
            spanEnd = 100,
            subsections = listOf(
                LibraryTocSection(id = "A1", title = mapOf("en" to "Alpha one"), spanStart = 0, spanEnd = 40),
                LibraryTocSection(id = "A2", title = mapOf("bo" to "ཀ"), spanStart = 40, spanEnd = 80),
            ),
        ),
        LibraryTocSection(id = "B", title = mapOf("en" to "Beta"), spanStart = 100, spanEnd = 200),
    )

    private fun verse(id: String, start: Int, number: Int) = LibraryOutlineVerse(id, start, number)

    @Test
    fun `places every heading holding a verse, nested ones after it`() {
        val outline = buildTocOutline(
            toc,
            listOf(verse("s1", 0, 1), verse("s2", 20, 2), verse("s3", 40, 3), verse("s4", 100, 4), verse("s5", 150, 5)),
        )

        assertEquals(listOf("A", "A1", "A2", "B"), outline.map { it.id })
        val alpha = outline[0]
        assertEquals(Triple(1, 3, "s1"), Triple(alpha.number, alpha.endNumber, alpha.segmentId))
        assertEquals(0, alpha.depth)
        assertTrue(alpha.opensText)
        val two = outline[2]
        assertEquals(Triple(3, 3, "s3"), Triple(two.number, two.endNumber, two.segmentId))
        assertEquals(1 to "A", two.depth to two.parentId)
        assertFalse(two.opensText)
        assertEquals(4 to 5, outline[3].number to outline[3].endNumber)
    }

    @Test
    fun `a heading holding no verse is left out with its subheadings`() {
        val outline = buildTocOutline(toc, listOf(verse("s4", 100, 1)))

        assertEquals(listOf("B"), outline.map { it.id })
        // No verse comes before it, so it opens the text.
        assertTrue(outline.single().opensText)
    }

    @Test
    fun `verses before the first heading mean it does not open the text`() {
        val outline = buildTocOutline(
            listOf(LibraryTocSection(id = "late", title = mapOf("en" to "Late"), spanStart = 50, spanEnd = 100)),
            listOf(verse("s1", 0, 1), verse("s2", 60, 2)),
        )

        assertEquals(2, outline.single().number)
        assertFalse(outline.single().opensText)
    }
}
