package org.pecha.app.core.texts

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.library.FakeLibraryApi
import org.pecha.app.core.library.alignmentJson
import org.pecha.app.core.library.ok
import org.pecha.app.core.library.pageJson
import org.pecha.app.core.library.slice
import org.pecha.app.core.library.textJson
import org.pecha.app.core.library.threeVerses

/**
 * Ported from Flutter
 * `test/features/library/data/adapters/library_text_remote_datasource_test.dart`
 * (WeBuddhist-app 19a2d0e2a).
 */
class LibraryTextRemoteTest {
    private fun routes(): MutableMap<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mutableMapOf(
        "/v2/editions/E1" to { _ -> ok(mapOf("id" to "E1", "text_id" to "T1", "source" to "https://src")) },
        "/v2/editions/E2" to { _ -> ok(mapOf("id" to "E2", "text_id" to "R")) },
        "/v2/texts/T1" to { _ -> ok(textJson("T1", language = "en", translationOf = "R", editions = listOf("E1"))) },
        "/v2/texts/R" to { _ -> ok(textJson("R", editions = listOf("E2"), translations = listOf("T1"))) },
        "/v2/texts/NOED" to { _ -> ok(textJson("NOED", language = "en")) },
        "/v2/editions/E1/segmentation/segments" to { _ -> ok(pageJson(threeVerses("s"))) },
        "/v2/editions/E2/segmentation/segments" to { _ -> ok(pageJson(threeVerses("b"))) },
        "/v2/editions/E1/content" to { r -> ok(r.slice("a<b&cdefg")) },
        "/v2/editions/E2/content" to { r -> ok(r.slice("ABCDEFGHI")) },
        "/v2/content-search" to { r ->
            assertEquals(listOf("E1"), r.query["edition_id"])
            assertFalse("text_id" in r.query)
            assertEquals(listOf("exact"), r.query["search_type"])
            ok(
                listOf(
                    mapOf("text_id" to "T1", "edition_id" to "E1", "segment_ids" to listOf("s2"), "context" to "def", "score" to 21.7),
                    mapOf("text_id" to "T1", "edition_id" to "E1", "segment_ids" to listOf("s2", "s3"), "context" to "defghi", "score" to 3),
                    // Missing ids: skipped rather than failing the search.
                    mapOf("edition_id" to "E1", "segment_ids" to listOf("s1"), "context" to "abc", "score" to 1),
                ),
            )
        },
    )

    private fun TestScope.remote(api: FakeLibraryApi = FakeLibraryApi(routes())) = LibraryTextRemote(api.repository(this))

    private fun page(textId: String, versionId: String? = null, segmentId: String? = null, direction: String? = null, size: Int? = null) =
        TextDetailsParams(textId = textId, versionId = versionId, segmentId = segmentId, direction = direction, size = size)

    private fun ReaderResponse.segments() = content.sections.single().segments

    /** Through JSON and back, as the screen cache stores a page. */
    private fun ReaderResponse.cached() = ReaderResponse.fromJson(toJson())

    // fetchTextDetails

    @Test
    fun `first page keeps the edition id and numbers verses`() = runTest {
        val response = remote().fetchTextDetails(page("E1", direction = "next"))

        assertEquals("E1", response.textDetail.id)
        assertEquals("Title T1", response.textDetail.title)
        assertEquals("en", response.textDetail.language)
        assertEquals("https://src", response.textDetail.sourceLink)
        assertEquals(20, response.size)
        assertEquals("next", response.paginationDirection)
        assertEquals(1, response.currentSegmentPosition)
        assertEquals(3, response.totalSegments)

        val section = response.content.sections.single()
        assertEquals("E1", section.id)
        assertEquals("T1", response.content.textId)
        assertEquals(listOf("s1", "s2", "s3"), section.segments.map { it.segmentId })
        assertEquals(listOf(1, 2, 3), section.segments.map { it.segmentNumber })
        assertEquals(listOf("1", "2", "3"), section.segments.map { it.reference })
        assertEquals(listOf("1", "2", "3"), section.segments.map { it.displayNumber })
        assertEquals("a&lt;b", section.segments.first().content)
        assertEquals(SegmentType.VERSE, section.segments.first().type)
        assertNull(section.segments.first().translation)
    }

    @Test
    fun `pages after an anchor and before it`() = runTest {
        val remote = remote()

        val next = remote.fetchTextDetails(page("E1", segmentId = "s3", direction = "next", size = 1))
        assertEquals("s3", next.segments().single().segmentId)
        assertEquals(3, next.currentSegmentPosition)

        val previous = remote.fetchTextDetails(page("E1", segmentId = "s3", direction = "previous", size = 1))
        assertEquals("s2", previous.segments().single().segmentId)
        assertEquals(2, previous.currentSegmentPosition)
    }

    @Test
    fun `only the page that reaches the end has no next page`() = runTest {
        val remote = remote()

        val first = remote.fetchTextDetails(page("E1", direction = "next", size = 2))
        val last = remote.fetchTextDetails(page("E1", segmentId = "s2", direction = "next", size = 2))

        assertTrue(first.hasNextPage)
        assertEquals(2, last.currentSegmentPosition)
        assertFalse(last.hasNextPage)
        // Survives the reader cache, and entries cached without it still load.
        assertFalse(last.cached().hasNextPage)
        val legacy = ReaderResponse.fromJson(JsonObject(last.toJson() - "last_segment_position"))
        assertNull(legacy.lastSegmentPosition)
        assertTrue(legacy.hasNextPage)
    }

    @Test
    fun `aligns a live segment to another language of the text`() = runTest {
        assertEquals("s2", remote().alignSegment(segmentId = "b2", sourceTextId = "E2", targetTextId = "E1"))
    }

    @Test
    fun `a version id loads the companion edition into translation content`() = runTest {
        val response = remote().fetchTextDetails(page("E1", versionId = "E2", direction = "next"))

        val segments = response.segments()
        assertEquals(listOf("b1", "b2", "b3"), segments.map { it.segmentId })
        assertEquals(listOf(1, 2, 3), segments.map { it.segmentNumber })
        assertNull(segments.first().content)
        assertEquals("ABC", segments.first().translation?.content)
        assertEquals("bo", segments.first().translation?.language)
        assertEquals("E2", segments.first().translation?.textId)
        assertEquals("E2", response.textDetail.id)
    }

    @Test
    fun `a companion anchored on a primary segment starts at that verse`() = runTest {
        val response = remote().fetchTextDetails(page("E1", versionId = "E2", segmentId = "s2", direction = "next", size = 1))

        val segment = response.segments().single()
        assertEquals("b2", segment.segmentId)
        assertEquals(2, segment.segmentNumber)
        assertEquals("DEF", segment.translation?.content)
        assertEquals(2, response.currentSegmentPosition)
    }

    @Test
    fun `a companion is paired by the library's alignment`() = runTest {
        // Stored from the root E2 to the translation E1: b1-s1, b3-s2; b2 and s3 have no counterpart.
        fun aligned() = FakeLibraryApi(
            routes() + ("/v2/editions/E2/alignments/E1" to { _ -> ok(pageJson(listOf(alignmentJson("b1", "s1"), alignmentJson("b3", "s2")))) }),
        )

        val root = remote(aligned()).fetchTextDetails(page("E1", versionId = "E2", direction = "next"))
        val rootSegments = root.segments()
        assertEquals(listOf("b1", "b3"), rootSegments.map { it.segmentId })
        assertEquals(listOf(1, 2), rootSegments.map { it.segmentNumber })
        assertEquals(listOf("ABC", "GHI"), rootSegments.map { it.translation?.content })
        assertEquals(2, root.totalSegments)

        val translated = remote(aligned()).fetchTextDetails(page("E2", versionId = "E1", direction = "next")).segments()
        assertEquals(listOf("s1", "s2"), translated.map { it.segmentId })
        // Verse 2 of the translation belongs under verse 3 of the root.
        assertEquals(listOf(1, 3), translated.map { it.segmentNumber })
    }

    @Test
    fun `a text id still resolves to its first edition`() = runTest {
        val response = remote().fetchTextDetails(page("T1"))

        assertEquals("T1", response.textDetail.id)
        assertEquals("E1", response.content.sections.single().id)
        assertEquals(3, response.totalSegments)
    }

    @Test
    fun `an unknown id and a text without an edition are not found`() = runTest {
        val remote = remote()

        assertTrue(runCatching { remote.fetchTextDetails(page("NOPE")) }.exceptionOrNull() is NotFoundException)
        assertTrue(runCatching { remote.fetchTextDetails(page("NOED")) }.exceptionOrNull() is NotFoundException)
    }

    // Table of contents

    private fun withToc(toc: (FakeLibraryApi.Request) -> FakeLibraryApi.Reply) =
        FakeLibraryApi(routes() + ("/v2/editions/E1/table-of-contents" to toc))

    @Test
    fun `nests the page under the headings that span it`() = runTest {
        val api = withToc {
            ok(
                listOf(
                    mapOf(
                        "id" to "toc", "edition_id" to "E1", "text_id" to "T1",
                        "sections" to listOf(
                            mapOf(
                                "id" to "top", "title" to mapOf("en" to "Top"), "span" to mapOf("start" to 0, "end" to 9),
                                "subsections" to listOf(
                                    mapOf("id" to "one", "title" to mapOf("en" to "One"), "span" to mapOf("start" to 0, "end" to 3)),
                                    mapOf("id" to "two", "title" to mapOf("en" to "Two"), "span" to mapOf("start" to 3, "end" to 9)),
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
        val remote = remote(api)

        val response = remote.fetchTextDetails(page("E1"))

        val top = response.content.sections.single()
        assertEquals("top", top.id)
        assertEquals("Top", top.title)
        assertTrue(top.segments.isEmpty())
        val children = top.sections
        assertEquals(listOf("One", "Two"), children.map { it.title })
        assertEquals(listOf("s1"), children[0].segments.map { it.segmentId })
        assertEquals(listOf("s2", "s3"), children[1].segments.map { it.segmentId })
        assertEquals("&amp;cd", children[1].segments.first().content)

        // The reader cache stores pages as JSON; headings must survive it.
        val cachedTop = response.cached().content.sections.single()
        assertEquals("Top", cachedTop.title)
        assertEquals(listOf("One", "Two"), cachedTop.sections.map { it.title })
        assertEquals("top", cachedTop.sections[1].parentId)

        val next = remote.fetchTextDetails(page("E1", segmentId = "s3", size = 1))
        assertEquals("two", next.content.sections.single().sections.single().id)
        assertEquals(1, api.count("/v2/editions/E1/table-of-contents"))
    }

    @Test
    fun `the text still opens when the table fails`() = runTest {
        val response = remote(withToc { ok(mapOf("detail" to "boom"), code = 500) }).fetchTextDetails(page("E1"))

        val section = response.content.sections.single()
        assertEquals("E1", section.id)
        assertNull(section.title)
        assertEquals(listOf("s1", "s2", "s3"), section.segments.map { it.segmentId })
    }

    // Yigchungs

    private fun withYigchungs(edition: String = "E1", yigchungs: (FakeLibraryApi.Request) -> FakeLibraryApi.Reply) =
        FakeLibraryApi(routes() + ("/v2/editions/$edition/yigchungs" to yigchungs))

    @Test
    fun `marks the small text of each verse, end exclusive`() = runTest {
        val api = withYigchungs {
            ok(listOf(mapOf("span" to mapOf("start" to 1, "end" to 5), "metadata" to null, "id" to "y1", "edition_id" to "E1", "text_id" to "T1")))
        }
        val remote = remote(api)

        val response = remote.fetchTextDetails(page("E1"))

        assertFalse(response.isPartial)
        assertEquals(
            listOf("a<span class=\"yigchung\">&lt;b</span>", "<span class=\"yigchung\">&amp;c</span>d", "efg"),
            response.segments().map { it.content },
        )
        // The reader cache stores pages as JSON; the marks must survive it.
        assertEquals("a<span class=\"yigchung\">&lt;b</span>", response.cached().segments().first().content)

        remote.fetchTextDetails(page("E1", segmentId = "s3", size = 1))
        assertEquals(1, api.count("/v2/editions/E1/yigchungs"))
    }

    @Test
    fun `a companion edition gets its own marks`() = runTest {
        val api = withYigchungs("E2") {
            ok(listOf(mapOf("span" to mapOf("start" to 3, "end" to 6), "id" to "y1", "edition_id" to "E2", "text_id" to "R")))
        }

        val response = remote(api).fetchTextDetails(page("E1", versionId = "E2"))

        assertEquals(listOf("ABC", "<span class=\"yigchung\">DEF</span>", "GHI"), response.segments().map { it.translation?.content })
    }

    @Test
    fun `the text still opens when the yigchungs fail`() = runTest {
        val response = remote(withYigchungs { ok(mapOf("detail" to "boom"), code = 500) }).fetchTextDetails(page("E1"))

        assertEquals(listOf("a&lt;b", "&amp;cd", "efg"), response.segments().map { it.content })
        assertTrue(response.isPartial)
        // Saved pages keep the flag, so the reader knows to fetch them again.
        assertTrue(response.cached().isPartial)
    }

    @Test
    fun `a text with no yigchungs is a complete page`() = runTest {
        val response = remote(withYigchungs { ok(emptyList<Any>()) }).fetchTextDetails(page("E1"))

        assertFalse(response.isPartial)
        assertFalse("is_partial" in response.toJson())
    }

    // Search and outline

    @Test
    fun `multilingualSearch searches the edition and keys hits by it`() = runTest {
        val response = remote().multilingualSearch(query = "def", textId = "E1")

        assertEquals("def", response.query)
        val source = response.sources.single()
        assertEquals("E1", source.text.textId)
        assertEquals("Title T1", source.text.title)
        assertEquals(listOf("s2", "s3"), source.segmentMatches.map { it.segmentId })
        assertEquals("def", source.segmentMatches.first().content)
        assertEquals(21.7, source.segmentMatches.first().relevanceScore, 0.0)
    }

    @Test
    fun `the outline is the edition's headings placed on its verses`() = runTest {
        val api = withToc {
            ok(
                listOf(
                    mapOf(
                        "id" to "toc", "edition_id" to "E1", "text_id" to "T1",
                        "sections" to listOf(mapOf("id" to "two", "title" to mapOf("en" to "Two"), "span" to mapOf("start" to 3, "end" to 9))),
                    ),
                ),
            )
        }

        val outline = remote(api).fetchOutline(textId = "E1")

        assertEquals("en", outline.language)
        val section = outline.sections.single()
        assertEquals("s2", section.segmentId)
        assertEquals(2, section.number)
        assertEquals(3, section.endNumber)
        assertFalse(section.opensText)
        assertEquals("Two", section.titleFor("bo"))
        assertTrue(remote().fetchOutline(textId = "E1").isEmpty)
    }
}
