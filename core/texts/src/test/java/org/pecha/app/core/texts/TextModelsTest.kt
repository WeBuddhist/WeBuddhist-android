package org.pecha.app.core.texts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ported from Flutter `test/features/texts/` (`segment_type_test.dart`,
 * `segment_mappings_test.dart`, `section_titles_test.dart`,
 * `data/models/segment_commentary_json_test.dart`,
 * `text_details_params_test.dart`) (WeBuddhist-app 19a2d0e2a), plus the
 * page cache round trip of a whole reader page.
 */
class TextModelsTest {
    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

    private fun obj(text: String): JsonObject = json(text).jsonObject

    /** Through text and back, as the screen cache stores it. */
    private fun JsonObject.stored(): JsonObject = Json.parseToJsonElement(toString()).jsonObject

    // SegmentType

    @Test
    fun `parses every library type and falls back to unknown`() {
        assertEquals(SegmentType.FRONT_MATTER, SegmentType.fromApi("front_matter"))
        assertEquals(SegmentType.BACK_MATTER, SegmentType.fromApi("back_matter"))
        assertEquals(SegmentType.TITLE, SegmentType.fromApi("title"))
        assertEquals(SegmentType.VERSE, SegmentType.fromApi("verse"))
        assertEquals(SegmentType.PARAGRAPH, SegmentType.fromApi("paragraph"))
        assertEquals(SegmentType.TOP_SEGMENT, SegmentType.fromApi("top_segment"))
        assertEquals(SegmentType.UNKNOWN, SegmentType.fromApi("colophon"))
        assertEquals(SegmentType.UNKNOWN, SegmentType.fromApi(null))
        assertEquals(SegmentType.UNKNOWN, SegmentType.fromApi(""))
    }

    @Test
    fun `a segment keeps its type through the cache json`() {
        val segment = Segment(segmentId = "s", segmentNumber = 1, content = "x", type = SegmentType.FRONT_MATTER)

        assertEquals("\"front_matter\"", segment.toJson()["type"].toString())
        assertEquals(SegmentType.FRONT_MATTER, Segment.fromJson(segment.toJson().stored()).type)

        val untyped = Segment(segmentId = "s", segmentNumber = 1)
        assertFalse("type" in untyped.toJson())
        assertEquals(SegmentType.UNKNOWN, Segment.fromJson(untyped.toJson()).type)
    }

    // Segment

    @Test
    fun `displayNumber prefers the reference and survives JSON`() {
        val numbered = Segment(segmentId = "a", segmentNumber = 4)
        val referenced = Segment(segmentId = "b", segmentNumber = 4, reference = "1-12")

        assertEquals("4", numbered.displayNumber)
        assertEquals("1-12", referenced.displayNumber)
        assertEquals("1-12", Segment.fromJson(referenced.toJson().stored()).reference)
        assertNull(Segment.fromJson(numbered.toJson().stored()).reference)
    }

    @Test
    fun `absent mappings give an empty list`() {
        assertTrue(Segment.fromJson(obj("""{"segment_id":"s","segment_number":1}""")).mappedSegmentIds.isEmpty())
        assertTrue(Segment.parseMappedSegmentIds(null).isEmpty())
    }

    @Test
    fun `reads a language-to-id map`() {
        assertEquals(listOf("bo-1", "zh-1"), Segment.parseMappedSegmentIds(json("""{"bo":"bo-1","zh":"zh-1"}""")))
    }

    @Test
    fun `reads a language-to-object map without picking up content`() {
        assertEquals(
            listOf("bo-1", "zh-1"),
            Segment.parseMappedSegmentIds(json("""{"bo":{"id":"bo-1","content":"text that is not an id"},"zh":{"segment_id":"zh-1","language":"zh"}}""")),
        )
    }

    @Test
    fun `reads a list of objects or ids`() {
        assertEquals(listOf("bo-1", "zh-1"), Segment.parseMappedSegmentIds(json("""[{"segment_id":"bo-1","language":"bo"},"zh-1"]""")))
    }

    @Test
    fun `drops duplicates and blanks`() {
        assertEquals(listOf("a"), Segment.parseMappedSegmentIds(json("""["a","","a"]""")))
    }

    @Test
    fun `mappings round-trip through toJson`() {
        val segment = Segment.fromJson(obj("""{"segment_id":"s","segment_number":1,"mappings":{"bo":"bo-1"}}"""))

        assertEquals(listOf("bo-1"), Segment.fromJson(segment.toJson().stored()).mappedSegmentIds)
    }

    // Section

    private val section = Section(
        id = "prayer",
        title = "སྨོན་ལམ།",
        titles = mapOf("bo" to "སྨོན་ལམ།", "zh" to "祈願文", "en" to ""),
        sectionNumber = 1,
        segments = emptyList(),
    )

    @Test
    fun `titleIn finds a language whatever its case, never an empty one`() {
        assertEquals("祈願文", section.titleIn("ZH"))
        assertEquals("སྨོན་ལམ།", section.titleIn("bo"))
        assertNull(section.titleIn("en"))
        assertNull(section.titleIn("fr"))
    }

    @Test
    fun `the titles survive the page cache`() {
        val restored = Section.fromJson(section.toJson().stored())

        assertEquals(section.titles, restored.titles)
        assertEquals(section.title, restored.title)
    }

    @Test
    fun `a page cached before titles existed has none`() {
        val restored = Section.fromJson(obj("""{"id":"prayer","title":"སྨོན་ལམ།","section_number":1,"segments":[]}"""))

        assertTrue(restored.titles.isEmpty())
        assertNull(restored.titleIn("bo"))
        assertTrue(restored.copy(title = "x").titles.isEmpty())
    }

    @Test
    fun `a section number sent as text is read`() {
        assertEquals(7, Section.fromJson(obj("""{"id":"s","section_number":"7","segments":[]}""")).sectionNumber)
    }

    // SegmentCommentary

    @Test
    fun `commentary translations survive a trip through the screen cache`() {
        val commentary = SegmentCommentary(
            textId = "bo-commentary",
            title = "Tibetan commentary",
            segments = listOf(MappedSegment("s1", "བོད")),
            language = "bo",
            count = 1,
            translations = listOf(
                SegmentCommentary(textId = "en-commentary", title = "English translation", segments = listOf(MappedSegment("s2", "English")), language = "en", count = 1),
            ),
        )

        val restored = SegmentCommentary.fromJson(commentary.toJson().stored())

        assertEquals(1, restored.translations.size)
        assertEquals("en-commentary", restored.translations.single().textId)
        assertEquals("English", restored.translations.single().segments.single().content)
        assertEquals(commentary, restored)
    }

    @Test
    fun `a commentary response without translations reads as none`() {
        assertTrue(SegmentCommentary.fromJson(obj("""{"text_id":"t","title":"Commentary","language":"bo","count":0}""")).translations.isEmpty())
    }

    // TextDetailsParams

    @Test
    fun `equal params with the same size are equal and share a hash`() {
        val a = TextDetailsParams(textId = "t1", versionId = "v1", segmentId = "s1", direction = "next", size = 45)
        val b = TextDetailsParams(textId = "t1", versionId = "v1", segmentId = "s1", direction = "next", size = 45)

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertEquals(a.key, b.key)
    }

    @Test
    fun `size is part of identity so a plan window gets its own page`() {
        val page = TextDetailsParams(textId = "t1", segmentId = "s1")
        val window = TextDetailsParams(textId = "t1", segmentId = "s1", size = 45)

        assertNotEquals(page, window)
        assertNotEquals(page.key, window.key)
    }

    @Test
    fun `null size and explicit size differ in the key`() {
        assertNotEquals(TextDetailsParams(textId = "t1").key, TextDetailsParams(textId = "t1", size = 20).key)
        assertEquals("t1______", TextDetailsParams(textId = "t1").key)
    }

    // ReaderResponse

    @Test
    fun `a reader page survives the page cache, partial flag and last position included`() {
        val page = ReaderResponse(
            textDetail = TextDetail(
                id = "e1", title = "སྨོན་ལམ།", language = "bo", type = "version", groupId = "", isPublished = true,
                createdDate = "", updatedDate = "", publishedDate = "", publishedBy = "", license = "public",
            ),
            content = Toc(
                id = "toc", textId = "e1",
                sections = listOf(
                    section.copy(
                        segments = listOf(
                            Segment("s1", 1, "ཀ", Translation("t2", "Ka", "en"), reference = "1-1", type = SegmentType.VERSE, mappedSegmentIds = listOf("zh-1")),
                        ),
                    ),
                ),
            ),
            size = 20,
            paginationDirection = "next",
            currentSegmentPosition = 1,
            lastSegmentPosition = 20,
            totalSegments = 40,
            isPartial = true,
        )

        val restored = ReaderResponse.fromJson(page.toJson().stored())

        assertEquals(page, restored)
        assertTrue(restored.hasNextPage)
    }

    @Test
    fun `a page cached before the last position existed pages from its first`() {
        val restored = ReaderResponse.fromJson(
            obj("""{"text_detail":{},"content":{"id":"c","text_id":"e1","sections":[]},"size":20,"pagination_direction":"next","current_segment_position":40,"total_segments":40}"""),
        )

        assertNull(restored.lastSegmentPosition)
        assertFalse(restored.hasNextPage)
        assertFalse(restored.isPartial)
    }
}
