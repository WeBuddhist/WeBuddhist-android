package org.pecha.app.core.texts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.library.LibraryReaderSegment
import org.pecha.app.core.library.LibraryTocSection

/**
 * Ported from Flutter `test/features/library/domain/library_toc_sections_test.dart`,
 * its `buildTocSections` half (WeBuddhist-app 19a2d0e2a); the outline half is
 * in `:core:library`.
 */
class TextTocSectionsTest {
    private fun segment(id: String, start: Int, end: Int) =
        LibraryReaderSegment(id = id, reference = id, type = "verse", number = 1, lines = listOf("x"), spanStart = start, spanEnd = end)

    private fun toSegment(s: LibraryReaderSegment) = Segment(segmentId = s.id, segmentNumber = s.number, content = s.html)

    private val toc = listOf(
        LibraryTocSection(
            id = "A", title = mapOf("en" to "Alpha"), spanStart = 0, spanEnd = 100,
            subsections = listOf(
                LibraryTocSection(id = "A1", title = mapOf("en" to "Alpha one"), spanStart = 0, spanEnd = 40),
                LibraryTocSection(id = "A2", title = mapOf("bo" to "ཀ"), spanStart = 40, spanEnd = 80),
            ),
        ),
        LibraryTocSection(id = "B", title = mapOf("en" to "Beta"), spanStart = 100, spanEnd = 200),
    )

    private fun build(segments: List<LibraryReaderSegment>) = buildTocSections(toc, segments, ::toSegment, language = "en", rootId = "E")

    private fun ids(section: Section) = section.segments.map { it.segmentId }

    @Test
    fun `nests segments under the headings whose spans hold them`() {
        val sections = build(listOf(segment("s1", 0, 20), segment("s2", 20, 40), segment("s3", 40, 60), segment("s4", 100, 150)))

        assertEquals(listOf("A", "B"), sections.map { it.id })
        val alpha = sections.first()
        assertEquals("Alpha", alpha.title)
        // Every language's title is kept for a page read in another language.
        assertEquals(mapOf("en" to "Alpha"), alpha.titles)
        assertEquals(1, alpha.sectionNumber)
        assertNull(alpha.parentId)
        assertTrue(alpha.segments.isEmpty())
        assertEquals(listOf("A1", "A2"), alpha.sections.map { it.id })
        assertEquals(listOf("s1", "s2"), ids(alpha.sections[0]))
        assertEquals(listOf("s3"), ids(alpha.sections[1]))
        assertEquals("A", alpha.sections[0].parentId)
        assertEquals(2, alpha.sections[1].sectionNumber)
        // No English title: any title is better than none.
        assertEquals("ཀ", alpha.sections[1].title)
        assertEquals(mapOf("bo" to "ཀ"), alpha.sections[1].titles)

        val beta = sections.last()
        assertEquals(2, beta.sectionNumber)
        assertEquals(listOf("s4"), ids(beta))
        assertTrue(beta.sections.isEmpty())
    }

    @Test
    fun `a page leaves out headings it has nothing for`() {
        assertEquals(listOf("B"), build(listOf(segment("s4", 100, 150))).map { it.id })
    }

    @Test
    fun `segments outside every heading get a titleless section`() {
        val sections = build(listOf(segment("s3", 40, 60), segment("gap", 80, 100), segment("s4", 100, 150), segment("tail", 200, 210)))

        assertEquals(listOf("A", "B", "E/gap/2"), sections.map { it.id })
        val tail = sections.last()
        assertNull(tail.title)
        assertEquals(0, tail.sectionNumber)
        assertEquals(listOf("tail"), ids(tail))

        val alphaChildren = sections.first().sections
        assertEquals(listOf("A2", "A/gap/2"), alphaChildren.map { it.id })
        assertEquals(listOf("gap"), ids(alphaChildren.last()))
    }

    @Test
    fun `the same gap gets the same id on another page`() {
        assertEquals("E/gap/2", build(listOf(segment("tail2", 210, 220))).single().id)
    }

    @Test
    fun `without headings everything is one titleless section`() {
        val sections = buildTocSections(emptyList(), listOf(segment("s1", 0, 20)), ::toSegment, language = "en", rootId = "E")

        assertEquals("E/gap/0", sections.single().id)
        assertNull(sections.single().title)
    }
}
