package org.pecha.app.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `test/features/library/domain/library_content_slicer_test.dart` (WeBuddhist-app 19a2d0e2a). */
class LibraryContentSlicerTest {
    private fun span(start: Int, end: Int) = LibraryLineSpan(start, end)

    // sliceLibraryLines

    @Test
    fun `cuts lines with an exclusive end`() {
        assertEquals(listOf("abc", "def"), sliceLibraryLines("abcdef", listOf(span(0, 3), span(3, 6))))
    }

    @Test
    fun `treats offsets as relative to spanStart`() {
        assertEquals(listOf("abc", "def"), sliceLibraryLines("abcdef", listOf(span(100, 103), span(103, 106)), spanStart = 100))
    }

    @Test
    fun `counts code points, not UTF-16 units`() {
        assertEquals(listOf("😀", "ab"), sliceLibraryLines("😀ab", listOf(span(0, 1), span(1, 3))))
    }

    @Test
    fun `keeps Tibetan lines intact`() {
        val content = "བདག་གིས་བྱང་ཆུབ་སྤྱོད་པ་ལ། །འཇུག་པ་རྣམ་པར་བརྩམས་པ་ཡི། །"

        assertEquals(
            listOf("བདག་གིས་བྱང་ཆུབ་སྤྱོད་པ་ལ། །", "འཇུག་པ་རྣམ་པར་བརྩམས་པ་ཡི། །"),
            sliceLibraryLines(content, listOf(span(0, 28), span(28, 55))),
        )
    }

    @Test
    fun `clamps spans that overrun the content`() {
        assertEquals(listOf("bc", ""), sliceLibraryLines("abc", listOf(span(1, 10), span(10, 12))))
    }

    @Test
    fun `trims surrounding whitespace`() {
        assertEquals(listOf("ab", "cd"), sliceLibraryLines(" ab \ncd", listOf(span(0, 4), span(4, 7))))
    }

    @Test
    fun `returns nothing for no lines`() {
        assertTrue(sliceLibraryLines("abc", emptyList()).isEmpty())
    }

    // sliceLibraryHtml

    @Test
    fun `content decoded once cuts the same verses`() {
        val content = "😀a<b\ncd ef"
        val runes = libraryContentRunes(content)
        for (lines in listOf(listOf(span(0, 5)), listOf(span(5, 8), span(8, 11)), listOf(span(103, 106)))) {
            val spanStart = if (lines.first().start >= 100) 100 else 0
            assertEquals(sliceLibraryHtml(content, lines, spanStart), sliceLibraryRunesHtml(runes, lines, spanStart))
        }
        assertEquals("😀a&lt;b", sliceLibraryRunesHtml(runes, listOf(span(0, 5))))
    }

    @Test
    fun `without yigchungs matches the plain lines, escaped`() {
        assertEquals("a&lt;b<br>cd", sliceLibraryHtml("a<b\n\ncd ", listOf(span(0, 3), span(3, 5), span(5, 8))))
    }

    @Test
    fun `wraps the marked part of a line - the end is exclusive`() {
        assertEquals(
            "ab<span class=\"yigchung\">cd</span>ef",
            sliceLibraryHtml("abcdef", listOf(span(0, 6)), yigchungs = listOf(span(2, 4))),
        )
    }

    @Test
    fun `marks are relative to spanStart and may cross lines`() {
        assertEquals(
            "a<span class=\"yigchung\">bc</span><br><span class=\"yigchung\">&amp;e</span>f",
            sliceLibraryHtml("abc&ef", listOf(span(100, 103), span(103, 106)), spanStart = 100, yigchungs = listOf(span(101, 105))),
        )
    }

    @Test
    fun `a mark on a whole line stays inside the trimmed text`() {
        assertEquals(
            "<span class=\"yigchung\">ab</span><br>cd",
            sliceLibraryHtml(" ab \ncd", listOf(span(0, 4), span(4, 7)), yigchungs = listOf(span(0, 4))),
        )
    }

    @Test
    fun `adjacent marks each get their own span`() {
        assertEquals(
            "a<span class=\"yigchung\">bc</span><span class=\"yigchung\">de</span>f",
            sliceLibraryHtml("abcdef", listOf(span(0, 6)), yigchungs = listOf(span(1, 3), span(3, 5))),
        )
    }

    @Test
    fun `marks outside the lines and overlapping marks are harmless`() {
        assertEquals(
            "a<span class=\"yigchung\">bc</span>",
            sliceLibraryHtml("abcdef", listOf(span(0, 3)), yigchungs = listOf(span(1, 3), span(2, 5), span(4, 9))),
        )
    }

    @Test
    fun `counts code points like the plain slicer`() {
        assertEquals(
            "😀<span class=\"yigchung\">a</span>b",
            sliceLibraryHtml("😀ab", listOf(span(0, 3)), yigchungs = listOf(span(1, 2))),
        )
    }
}
