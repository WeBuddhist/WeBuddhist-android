package org.pecha.app.core.library

import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.pecha.app.core.error.NotFoundException

/**
 * Ported from Flutter `test/features/library/data/repositories/library_repository_test.dart`
 * (WeBuddhist-app 19a2d0e2a). Timings run on the test's virtual clock.
 */
class LibraryRepositoryTest {
    private val y = "<span class=\"yigchung\">"

    private fun TestScope.repo(api: FakeLibraryApi, pageSize: Int = 500, maxPages: Int = 1000, yigchungTimeout: Int = 5000) =
        api.repository(this, segmentPageSize = pageSize, maxPages = maxPages, yigchungTimeout = yigchungTimeout.milliseconds)

    private fun segment(id: String, reference: String) = LibrarySegment(id, "verse", reference, listOf(LibraryLineSpan(0, 1)))

    private fun relatedSegment(vararg lines: Pair<Int, Int>) =
        LibrarySegment("r1", "verse", "1", lines.map { LibraryLineSpan(it.first, it.second) }, editionId = "e1", textId = "t1")

    private fun mark(start: Int, end: Int) = mapOf("span" to mapOf("start" to start, "end" to end), "id" to "y$start-$end", "edition_id" to "e1", "text_id" to "t1")

    /** Three verses of e1 over "abcdefghi", cut by span. */
    private fun threeVerseRoutes(): MutableMap<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mutableMapOf(
        "/v2/editions/e1/segmentation/segments" to { _ -> ok(pageJson(threeVerses("s"))) },
        "/v2/editions/e1/content" to { r -> ok(r.slice("abcdefghi")) },
    )

    // getTableOfContents

    @Test
    fun `returns the first non-empty table once per edition`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/editions/e1/table-of-contents" to { _ ->
                    ok(
                        listOf(
                            mapOf("id" to "empty", "edition_id" to "e1", "sections" to emptyList<Any>()),
                            mapOf(
                                "id" to "toc", "edition_id" to "e1",
                                "sections" to listOf(mapOf("id" to "h1", "title" to mapOf("en" to "One"), "span" to mapOf("start" to 0, "end" to 9))),
                            ),
                        ),
                    )
                },
            ),
        )
        val repository = repo(api)

        val toc = repository.getTableOfContents("e1")
        repository.getTableOfContents("e1")

        assertEquals("h1", toc.single().id)
        assertEquals(1, api.count("/v2/editions/e1/table-of-contents"))
    }

    @Test
    fun `an empty list or a missing table is no headings`() = runTest {
        val repository = repo(FakeLibraryApi(mapOf("/v2/editions/e1/table-of-contents" to { _ -> ok(emptyList<Any>()) })))

        assertTrue(repository.getTableOfContents("e1").isEmpty())
        assertTrue(repository.getTableOfContents("gone").isEmpty())
    }

    // getOutline

    // Root e1: four verses, 1-1 and 1-2 under "One", 1-3 and 1-4 under "Two".
    // Translation e2 has a preface and lacks 1-3; its own headings split it differently.
    private fun outlineRoutes(): MutableMap<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mutableMapOf(
        "/v2/editions/e1/segmentation/segments" to { _ ->
            ok(pageJson((1..4).map { i -> segmentJson("p$i", "1-$i", listOf(listOf((i - 1) * 3, i * 3))) }))
        },
        "/v2/editions/e1/table-of-contents" to { _ ->
            ok(
                listOf(
                    mapOf(
                        "id" to "toc1", "edition_id" to "e1",
                        "sections" to listOf(
                            mapOf("id" to "one", "title" to mapOf("bo" to "གཅིག"), "span" to mapOf("start" to 0, "end" to 6)),
                            mapOf("id" to "two", "title" to mapOf("bo" to "གཉིས"), "span" to mapOf("start" to 6, "end" to 12)),
                        ),
                    ),
                ),
            )
        },
        "/v2/editions/e2/segmentation/segments" to { _ -> ok(pageJson(translationVerses())) },
        "/v2/editions/e2/table-of-contents" to { _ ->
            ok(
                listOf(
                    mapOf(
                        "id" to "toc2", "edition_id" to "e2",
                        "sections" to listOf(
                            mapOf("id" to "preface", "title" to mapOf("en" to "Preface"), "span" to mapOf("start" to 0, "end" to 3)),
                            mapOf("id" to "second", "title" to mapOf("en" to "Second"), "span" to mapOf("start" to 9, "end" to 12)),
                        ),
                    ),
                ),
            )
        },
        "/v2/editions/e1/alignments/e2" to { _ -> ok(pageJson(listOf(alignmentJson("p1", "t1"), alignmentJson("p2", "t2"), alignmentJson("p4", "t4")))) },
        "/v2/editions/e2/alignments/e1" to { _ -> ok(pageJson(emptyList())) },
    )

    private fun rootVerses() = (1..4).map { i -> segmentJson("p$i", "1-$i", listOf(listOf((i - 1) * 3, i * 3))) }

    private fun translationVerses() = listOf(
        segmentJson("t0", "pre", listOf(listOf(0, 3))),
        segmentJson("t1", "1-1", listOf(listOf(3, 6))),
        segmentJson("t2", "1-2", listOf(listOf(6, 9))),
        segmentJson("t4", "1-4", listOf(listOf(9, 12))),
    )

    @Test
    fun `places each heading on the verses it holds`() = runTest {
        val outline = repo(FakeLibraryApi(outlineRoutes())).getOutline("e1")

        assertEquals(listOf("one", "two"), outline.map { it.id })
        assertEquals(listOf(Triple("p1", 1, 2), Triple("p3", 3, 4)), outline.map { Triple(it.segmentId, it.number, it.endNumber) })
        assertTrue(outline.first().opensText)
    }

    @Test
    fun `a translation is numbered like the original's verses`() = runTest {
        val outline = repo(FakeLibraryApi(outlineRoutes())).getOutline("e2", primaryEditionId = "e1")

        // The preface has no counterpart in the original, so no place there.
        assertEquals(listOf("second"), outline.map { it.id })
        assertEquals(4, outline.single().number)
        assertEquals("t4", outline.single().segmentId)
    }

    @Test
    fun `an edition without a table of contents has no outline`() = runTest {
        val routes = outlineRoutes().apply { put("/v2/editions/e1/table-of-contents") { _ -> ok(emptyList<Any>()) } }

        assertTrue(repo(FakeLibraryApi(routes)).getOutline("e1").isEmpty())
    }

    // getYigchungs

    @Test
    fun `returns the spans sorted, once per edition`() = runTest {
        val api = FakeLibraryApi(mapOf("/v2/editions/e1/yigchungs" to { _ -> ok(listOf(mark(2917, 3084), mark(0, 51))) }))
        val repository = repo(api)

        val yigchungs = repository.getYigchungs("e1")
        repository.getYigchungs("e1")

        assertEquals(listOf(0, 2917), yigchungs.map { it.start })
        assertEquals(listOf(51, 3084), yigchungs.map { it.end })
        assertEquals(1, api.count("/v2/editions/e1/yigchungs"))
    }

    @Test
    fun `a slow fetch does not hold the page and still lands later`() = runTest {
        val api = FakeLibraryApi(threeVerseRoutes().apply { put("/v2/editions/e1/yigchungs") { _ -> ok(listOf(mark(3, 6))) } })
        val gate = CompletableDeferred<Unit>().also { api.gates["/v2/editions/e1/yigchungs"] = it }
        val repository = repo(api, yigchungTimeout = 20)

        val slow = repository.loadWindow("e1", LibraryWindowDirection.NEXT, size = 3)
        assertEquals(listOf("abc", "def", "ghi"), slow.segments.map { it.html })
        assertTrue(slow.isPartial)

        gate.complete(Unit)
        repository.getYigchungs("e1")
        val later = repository.loadWindow("e1", LibraryWindowDirection.NEXT, size = 3)
        assertEquals(listOf("abc", "${y}def</span>", "ghi"), later.segments.map { it.html })
        assertFalse(later.isPartial)
        assertEquals(1, api.count("/v2/editions/e1/yigchungs"))
    }

    @Test
    fun `marks that land while the content is still loading are kept`() = runTest {
        val api = FakeLibraryApi(threeVerseRoutes().apply { put("/v2/editions/e1/yigchungs") { _ -> ok(listOf(mark(3, 6))) } })
        val marksGate = CompletableDeferred<Unit>().also { api.gates["/v2/editions/e1/yigchungs"] = it }
        val contentGate = CompletableDeferred<Unit>().also { api.gates["/v2/editions/e1/content"] = it }
        val repository = repo(api, yigchungTimeout = 20)

        val window = async { repository.loadWindow("e1", LibraryWindowDirection.NEXT, size = 3) }
        // The marks arrive well past the timeout, but before the content.
        advanceTimeBy(60)
        marksGate.complete(Unit)
        repository.getYigchungs("e1")
        contentGate.complete(Unit)

        assertEquals(listOf("abc", "${y}def</span>", "ghi"), window.await().segments.map { it.html })
    }

    @Test
    fun `each verse of a whole text gets the marks inside it, as a page does`() = runTest {
        // One mark runs across the first two verses.
        val api = FakeLibraryApi(threeVerseRoutes().apply { put("/v2/editions/e1/yigchungs") { _ -> ok(listOf(mark(8, 9), mark(1, 2), mark(2, 4))) } })
        val repository = repo(api)

        val whole = repository.loadWindow("e1", LibraryWindowDirection.NEXT, size = 1 shl 20)
        val page = repository.loadWindow("e1", LibraryWindowDirection.NEXT, size = 2, anchorSegmentId = "s2")

        assertEquals(listOf("a${y}b</span>${y}c</span>", "${y}d</span>ef", "gh${y}i</span>"), whole.segments.map { it.html })
        assertEquals(whole.segments.drop(1).map { it.html }, page.segments.map { it.html })
        assertEquals(listOf("abc", "def", "ghi"), whole.segments.map { it.lines.single() })
    }

    @Test
    fun `a long mark over a short one still reaches the verses past it`() = runTest {
        // Sorted by start: the long one ends after the short one inside it.
        val api = FakeLibraryApi(threeVerseRoutes().apply { put("/v2/editions/e1/yigchungs") { _ -> ok(listOf(mark(0, 7), mark(1, 2))) } })

        val whole = repo(api).loadWindow("e1", LibraryWindowDirection.NEXT, size = 1 shl 20)

        assertTrue(whole.segments[0].html.contains(y))
        assertEquals("${y}def</span>", whole.segments[1].html)
        assertEquals("${y}g</span>hi", whole.segments[2].html)
    }

    @Test
    fun `a missing edition opens a complete page`() = runTest {
        val window = repo(FakeLibraryApi(threeVerseRoutes())).loadWindow("e1", LibraryWindowDirection.NEXT, size = 3)

        assertFalse(window.isPartial)
    }

    @Test
    fun `an empty list or a missing edition is no yigchungs`() = runTest {
        val repository = repo(FakeLibraryApi(mapOf("/v2/editions/e1/yigchungs" to { _ -> ok(emptyList<Any>()) })))

        assertTrue(repository.getYigchungs("e1").isEmpty())
        assertTrue(repository.getYigchungs("gone").isEmpty())
    }

    // getEditionSegments

    @Test
    fun `walks every page and drops segments without lines`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/editions/e1/segmentation/segments" to { r ->
                    assertEquals(2, r.int("limit"))
                    if (r.int("offset") == 0) {
                        ok(pageJson(listOf(segmentJson("s1", "1", listOf(listOf(0, 3))), segmentJson("empty", null, emptyList())), hasMore = true, limit = 2))
                    } else {
                        assertEquals(2, r.int("offset"))
                        ok(pageJson(listOf(segmentJson("s2", "2", listOf(listOf(3, 6)))), offset = 2, limit = 2))
                    }
                },
            ),
        )
        val repository = repo(api, pageSize = 2)

        val segments = repository.getEditionSegments("e1")
        repository.getEditionSegments("e1")

        assertEquals(listOf("s1", "s2"), segments.map { it.id })
        assertEquals(2, api.count("/v2/editions/e1/segmentation/segments"))
    }

    @Test
    fun `stops when a page repeats instead of advancing`() = runTest {
        val api = FakeLibraryApi(mapOf("/v2/editions/e1/segmentation/segments" to { _ -> ok(pageJson(threeVerses("s"), hasMore = true)) }))

        val segments = repo(api).getEditionSegments("e1")

        assertEquals(listOf("s1", "s2", "s3"), segments.map { it.id })
        assertEquals(2, api.count("/v2/editions/e1/segmentation/segments"))
    }

    @Test
    fun `stops after the page limit`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/editions/e1/segmentation/segments" to { r ->
                    ok(pageJson(listOf(segmentJson("s${r.int("offset")}", null, listOf(listOf(0, 1)))), hasMore = true))
                },
            ),
        )

        val segments = repo(api, maxPages = 3).getEditionSegments("e1")

        assertEquals(3, segments.size)
        assertEquals(3, api.count("/v2/editions/e1/segmentation/segments"))
    }

    // loadWindow

    @Test
    fun `next without an anchor is the first page`() = runTest {
        val api = FakeLibraryApi(threeVerseRoutes())

        val window = repo(api).loadWindow("e1", LibraryWindowDirection.NEXT, size = 2)

        assertEquals(listOf("s1", "s2"), window.segments.map { it.id })
        assertEquals(listOf(1, 2), window.segments.map { it.number })
        assertEquals(listOf("abc", "def"), window.segments.map { it.lines.single() })
        assertEquals(1, window.currentPosition)
        assertEquals(3, window.totalSegments)
        val content = api.requests.single { it.path == "/v2/editions/e1/content" }
        assertEquals(mapOf("span_start" to listOf("0"), "span_end" to listOf("6")), content.query)
    }

    @Test
    fun `next starts at the anchor and reports its position`() = runTest {
        val window = repo(FakeLibraryApi(threeVerseRoutes())).loadWindow("e1", LibraryWindowDirection.NEXT, size = 20, anchorSegmentId = "s2")

        assertEquals(listOf("s2", "s3"), window.segments.map { it.id })
        assertEquals(listOf("def", "ghi"), window.segments.map { it.lines.single() })
        assertEquals(2, window.currentPosition)
    }

    @Test
    fun `previous ends before the anchor and reports the first position`() = runTest {
        val window = repo(FakeLibraryApi(threeVerseRoutes())).loadWindow("e1", LibraryWindowDirection.PREVIOUS, size = 1, anchorSegmentId = "s3")

        assertEquals(listOf("s2"), window.segments.map { it.id })
        assertEquals(2, window.currentPosition)
    }

    @Test
    fun `previous of the first segment is empty and fetches no content`() = runTest {
        val api = FakeLibraryApi(threeVerseRoutes())

        val window = repo(api).loadWindow("e1", LibraryWindowDirection.PREVIOUS, size = 20, anchorSegmentId = "s1")

        assertTrue(window.segments.isEmpty())
        assertEquals(1, window.currentPosition)
        assertEquals(0, api.count("/v2/editions/e1/content"))
    }

    @Test
    fun `an unknown anchor falls back to the first page`() = runTest {
        val window = repo(FakeLibraryApi(threeVerseRoutes())).loadWindow("e1", LibraryWindowDirection.NEXT, size = 20, anchorSegmentId = "nope")

        assertEquals(listOf("s1", "s2", "s3"), window.segments.map { it.id })
        assertEquals(1, window.currentPosition)
    }

    @Test
    fun `an anchor from another edition is mapped by verse number`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/editions/e1/segmentation/segments" to { _ -> ok(pageJson(threeVerses("s"))) },
                "/v2/editions/e2/segmentation/segments" to { _ -> ok(pageJson(threeVerses("b"))) },
                "/v2/editions/e2/content" to { _ -> ok("ABCDEFGHI") },
            ),
        )

        val window = repo(api).loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, anchorSegmentId = "s2", primaryEditionId = "e1")

        assertEquals(listOf("b2", "b3"), window.segments.map { it.id })
        assertEquals(2, window.currentPosition)
    }

    @Test
    fun `an anchor of unknown origin is placed from its own edition`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/editions/e1/segmentation/segments" to { _ -> ok(pageJson(threeVerses("s"))) },
                "/v2/editions/e2/segmentation/segments" to { _ -> ok(pageJson(threeVerses("b"))) },
                "/v2/editions/e2/content" to { _ -> ok("ABCDEFGHI") },
                "/v2/segments/s3" to { _ -> ok(segmentJson("s3", "3", listOf(listOf(6, 9)), textId = "t1", editionId = "e1")) },
            ),
        )

        // A bookmark on a translation whose root is now the primary.
        val window = repo(api).loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, anchorSegmentId = "s3")

        assertEquals(listOf("b3"), window.segments.map { it.id })
        assertEquals(3, window.currentPosition)
        assertEquals(1, api.count("/v2/segments/s3"))
    }

    @Test
    fun `the page that reaches the end reports it`() = runTest {
        val repository = repo(FakeLibraryApi(threeVerseRoutes()))

        val first = repository.loadWindow("e1", LibraryWindowDirection.NEXT, size = 2)
        val last = repository.loadWindow("e1", LibraryWindowDirection.NEXT, size = 2, anchorSegmentId = "s2")

        assertEquals(2, first.lastPosition)
        assertEquals(listOf("s2", "s3"), last.segments.map { it.id })
        assertEquals(2, last.currentPosition)
        assertEquals(last.totalSegments, last.lastPosition)
    }

    // loadWindow paired by alignment
    // Root e1 has verses 1-1..1-4; translation e2 skips 1-3 and opens with a preface the root does not have.

    private fun pairRoutes(): MutableMap<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mutableMapOf(
        "/v2/editions/e1/segmentation/segments" to { _ -> ok(pageJson(rootVerses())) },
        "/v2/editions/e2/segmentation/segments" to { _ -> ok(pageJson(translationVerses())) },
        "/v2/editions/e1/content" to { r -> ok(r.slice("AAABBBCCCDDD")) },
        "/v2/editions/e2/content" to { r -> ok(r.slice("xxxaaabbbddd")) },
    )

    /** The library stores the pair from the root to the translation only. */
    private fun aligned() = pairRoutes().apply {
        put("/v2/editions/e1/alignments/e2") { _ -> ok(pageJson(listOf(alignmentJson("p1", "t1"), alignmentJson("p2", "t2"), alignmentJson("p4", "t4")))) }
        put("/v2/editions/e2/alignments/e1") { _ -> ok(pageJson(emptyList())) }
    }

    @Test
    fun `a companion holds only the verses with a counterpart, numbered like it`() = runTest {
        val api = FakeLibraryApi(aligned())
        val repository = repo(api)

        val window = repository.loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, primaryEditionId = "e1")

        assertEquals(listOf("t1", "t2", "t4"), window.segments.map { it.id })
        assertEquals(listOf(1, 2, 4), window.segments.map { it.number })
        assertEquals(listOf("aaa", "bbb", "ddd"), window.segments.map { it.lines.single() })
        assertEquals(3, window.totalSegments)

        repository.loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, primaryEditionId = "e1", anchorSegmentId = "t2")
        assertEquals(1, api.count("/v2/editions/e2/alignments/e1"))
        assertEquals(1, api.count("/v2/editions/e1/alignments/e2"))
    }

    @Test
    fun `an anchor from the primary lands on its counterpart, else the next verse with one`() = runTest {
        val repository = repo(FakeLibraryApi(aligned()))

        val exact = repository.loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, primaryEditionId = "e1", anchorSegmentId = "p2")
        val skipped = repository.loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, primaryEditionId = "e1", anchorSegmentId = "p3")

        assertEquals(listOf("t2", "t4"), exact.segments.map { it.id })
        assertEquals(2, exact.currentPosition)
        assertEquals(listOf("t4"), skipped.segments.map { it.id })
        assertEquals(3, skipped.currentPosition)
    }

    @Test
    fun `an anchor past the last aligned verse lands on the nearest earlier one`() = runTest {
        val routes = pairRoutes().apply {
            put("/v2/editions/e1/alignments/e2") { _ -> ok(pageJson(listOf(alignmentJson("p1", "t1"), alignmentJson("p2", "t2")))) }
            put("/v2/editions/e2/alignments/e1") { _ -> ok(pageJson(emptyList())) }
        }

        val window = repo(FakeLibraryApi(routes)).loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, primaryEditionId = "e1", anchorSegmentId = "p4")

        assertEquals(listOf("t2"), window.segments.map { it.id })
        assertEquals(2, window.currentPosition)
    }

    @Test
    fun `read from the translation side, the root is numbered like it`() = runTest {
        val window = repo(FakeLibraryApi(aligned())).loadWindow("e1", LibraryWindowDirection.NEXT, size = 20, primaryEditionId = "e2")

        assertEquals(listOf("p1", "p2", "p4"), window.segments.map { it.id })
        assertEquals(listOf(2, 3, 4), window.segments.map { it.number })
        assertEquals(listOf("AAA", "BBB", "DDD"), window.segments.map { it.lines.single() })
    }

    @Test
    fun `a pair with no alignment is paired by verse number`() = runTest {
        val window = repo(FakeLibraryApi(pairRoutes())).loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, primaryEditionId = "e1")

        assertEquals(listOf("t0", "t1", "t2", "t4"), window.segments.map { it.id })
        assertEquals(listOf(1, 2, 3, 4), window.segments.map { it.number })
    }

    @Test
    fun `an alignment naming none of the verses is ignored`() = runTest {
        val routes = pairRoutes().apply { put("/v2/editions/e1/alignments/e2") { _ -> ok(pageJson(listOf(alignmentJson("q1", "u1")))) } }

        val window = repo(FakeLibraryApi(routes)).loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, primaryEditionId = "e1")

        assertEquals(listOf(1, 2, 3, 4), window.segments.map { it.number })
    }

    @Test
    fun `walks every page of the alignment`() = runTest {
        val api = FakeLibraryApi(
            pairRoutes().apply {
                put("/v2/editions/e1/alignments/e2") { r ->
                    ok(
                        if (r.int("offset") == 0) {
                            pageJson(listOf(alignmentJson("p1", "t1"), alignmentJson("p2", "t2")), hasMore = true)
                        } else {
                            pageJson(listOf(alignmentJson("p4", "t4")))
                        },
                    )
                }
            },
        )

        val window = repo(api, pageSize = 2).loadWindow("e2", LibraryWindowDirection.NEXT, size = 20, primaryEditionId = "e1")

        assertEquals(listOf(1, 2, 4), window.segments.map { it.number })
        assertEquals(2, api.count("/v2/editions/e1/alignments/e2"))
    }

    // alignSegment

    private fun alignRoutes(): MutableMap<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mutableMapOf(
        "/v2/editions/bo1" to { _ -> ok(mapOf("id" to "bo1", "text_id" to "tbo")) },
        "/v2/editions/en1" to { _ -> ok(mapOf("id" to "en1", "text_id" to "ten")) },
        "/v2/editions/x1" to { _ -> ok(mapOf("id" to "x1", "text_id" to "tx")) },
        "/v2/texts/tbo" to { _ -> ok(textJson("tbo", editions = listOf("bo1"), translations = listOf("ten"))) },
        "/v2/texts/ten" to { _ -> ok(textJson("ten", language = "en", translationOf = "tbo", editions = listOf("en1"))) },
        "/v2/texts/tx" to { _ -> ok(textJson("tx", editions = listOf("x1"))) },
        "/v2/editions/bo1/segmentation/segments" to { _ -> ok(pageJson(threeVerses("bo"))) },
        "/v2/editions/en1/segmentation/segments" to { _ -> ok(pageJson(threeVerses("en"))) },
        "/v2/editions/x1/segmentation/segments" to { _ -> ok(pageJson(threeVerses("x"))) },
    )

    @Test
    fun `maps a verse to another language of the same text`() = runTest {
        assertEquals("en2", repo(FakeLibraryApi(alignRoutes())).alignSegment("bo2", sourceId = "bo1", targetId = "en1"))
    }

    @Test
    fun `an unrelated text never matches by verse number`() = runTest {
        assertNull(repo(FakeLibraryApi(alignRoutes())).alignSegment("x2", sourceId = "x1", targetId = "en1"))
    }

    @Test
    fun `the same edition keeps the id without fetching segments`() = runTest {
        val api = FakeLibraryApi(alignRoutes())

        assertEquals("bo2", repo(api).alignSegment("bo2", sourceId = "bo1", targetId = "bo1"))
        assertEquals(0, api.count("/v2/editions/bo1/segmentation/segments"))
    }

    @Test
    fun `follows the alignment when the pair has one`() = runTest {
        val routes = alignRoutes().apply {
            put("/v2/editions/bo1/alignments/en1") { _ -> ok(pageJson(listOf(alignmentJson("bo1", "en1"), alignmentJson("bo2", "en3")))) }
        }
        val repository = repo(FakeLibraryApi(routes))

        assertEquals("en3", repository.alignSegment("bo2", "bo1", "en1"))
        assertNull("no counterpart", repository.alignSegment("bo3", "bo1", "en1"))
        assertEquals("stored one way", "bo2", repository.alignSegment("en3", "en1", "bo1"))
    }

    @Test
    fun `maps a translation's verse to the text it was made from`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/texts/sa" to { _ -> ok(textJson("sa", language = "sa", translations = listOf("bo"))) },
                "/v2/texts/bo" to { _ -> ok(textJson("bo", translationOf = "sa", translations = listOf("en"), editions = listOf("e-bo"))) },
                "/v2/texts/en" to { _ -> ok(textJson("en", language = "en", translationOf = "bo", editions = listOf("e-en"))) },
                "/v2/editions/e-bo" to { _ -> ok(mapOf("id" to "e-bo", "text_id" to "bo")) },
                "/v2/editions/e-en" to { _ -> ok(mapOf("id" to "e-en", "text_id" to "en")) },
                "/v2/editions/e-bo/segmentation/segments" to { _ -> ok(pageJson(threeVerses("b"))) },
                "/v2/editions/e-en/segmentation/segments" to { _ -> ok(pageJson(threeVerses("n"))) },
            ),
        )

        assertEquals("b2", repo(api).alignSegment("n2", sourceId = "e-en", targetId = "e-bo"))
    }

    // segmentNumbers

    @Test
    fun `uses references when they are unique positive integers`() {
        assertEquals(listOf(3, 7), LibraryRepository.segmentNumbers(listOf(segment("a", "3"), segment("b", "7"))))
    }

    @Test
    fun `falls back to positions for duplicate or missing references`() {
        assertEquals(listOf(1, 2), LibraryRepository.segmentNumbers(listOf(segment("a", "1"), segment("b", "1"))))
        assertEquals(listOf(1, 2), LibraryRepository.segmentNumbers(listOf(segment("a", ""), segment("b", "2"))))
    }

    // getTextFamily

    @Test
    fun `lists the root first, then its translations, fetching each once`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/texts/root" to { _ -> ok(textJson("root", translations = listOf("t1", "t2"))) },
                "/v2/texts/t1" to { _ -> ok(textJson("t1", language = "en", translationOf = "root")) },
                "/v2/texts/t2" to { _ -> ok(textJson("t2", language = "ne", translationOf = "root")) },
            ),
        )
        val repository = repo(api)

        val fromTranslation = repository.getTextFamily("t2")
        val fromRoot = repository.getTextFamily("root")

        assertEquals(listOf("root", "t1", "t2"), fromTranslation.map { it.id })
        assertEquals(listOf("root", "t1", "t2"), fromRoot.map { it.id })
        assertEquals(listOf(1, 1, 1), listOf("root", "t1", "t2").map { api.count("/v2/texts/$it") })
    }

    @Test
    fun `follows translations of translations, from any member`() = runTest {
        // Sanskrit root > Tibetan translation > English translation of it.
        val repository = repo(
            FakeLibraryApi(
                mapOf(
                    "/v2/texts/sa" to { _ -> ok(textJson("sa", language = "sa", translations = listOf("bo", "en1"))) },
                    "/v2/texts/bo" to { _ -> ok(textJson("bo", translationOf = "sa", translations = listOf("en2"))) },
                    "/v2/texts/en1" to { _ -> ok(textJson("en1", language = "en", translationOf = "sa")) },
                    "/v2/texts/en2" to { _ -> ok(textJson("en2", language = "en", translationOf = "bo")) },
                ),
            ),
        )

        for (id in listOf("en2", "bo", "sa")) {
            assertEquals(id, listOf("sa", "bo", "en1", "en2"), repository.getTextFamily(id).map { it.id })
        }
    }

    @Test
    fun `a parent that does not list the text, or a cycle, still ends`() = runTest {
        val repository = repo(
            FakeLibraryApi(
                mapOf(
                    "/v2/texts/root" to { _ -> ok(textJson("root")) },
                    "/v2/texts/orphan" to { _ -> ok(textJson("orphan", translationOf = "root")) },
                    "/v2/texts/a" to { _ -> ok(textJson("a", translationOf = "b")) },
                    "/v2/texts/b" to { _ -> ok(textJson("b", translationOf = "a")) },
                ),
            ),
        )

        assertEquals(listOf("root", "orphan"), repository.getTextFamily("orphan").map { it.id })
        assertEquals(listOf("b", "a"), repository.getTextFamily("a").map { it.id })
    }

    // resolveEdition

    private fun resolveRoutes(): Map<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mapOf(
        "/v2/editions/E1" to { _ -> ok(mapOf("id" to "E1", "text_id" to "T1")) },
        "/v2/texts/T1" to { _ -> ok(textJson("T1", editions = listOf("E1"))) },
        "/v2/texts/NOED" to { _ -> ok(textJson("NOED")) },
    )

    @Test
    fun `an edition id resolves directly and is memoized`() = runTest {
        val api = FakeLibraryApi(resolveRoutes())
        val repository = repo(api)

        val first = repository.resolveEdition("E1")
        val second = repository.resolveEdition("E1")

        assertEquals("T1", first.textId)
        assertEquals("E1", second.id)
        assertEquals(1, api.count("/v2/editions/E1"))
    }

    @Test
    fun `a text id falls back to its first edition`() = runTest {
        val api = FakeLibraryApi(resolveRoutes())

        assertEquals("E1", repo(api).resolveEdition("T1").id)
        assertEquals(1, api.count("/v2/editions/T1"))
        assertEquals(1, api.count("/v2/texts/T1"))
    }

    @Test
    fun `unknown ids and edition-less texts are not found`() = runTest {
        val repository = repo(FakeLibraryApi(resolveRoutes()))

        for (id in listOf("NOPE", "NOED")) {
            try {
                repository.resolveEdition(id)
                fail("expected NotFoundException for $id")
            } catch (_: NotFoundException) {
            }
        }
    }

    // loadSegmentResources
    // root (bo) <- trans (en, translation_of root)
    // comm (bo, commentary_of root) <- comm-en (translation_of comm)
    // other-comm-en: translation of a commentary that is not itself related.

    private fun resourceTexts(): Map<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mapOf(
        "/v2/texts/root" to { _ -> ok(textJson("root")) },
        "/v2/texts/trans" to { _ -> ok(textJson("trans", translationOf = "root", language = "en")) },
        "/v2/texts/comm" to { _ -> ok(textJson("comm", commentaryOf = "root")) },
        "/v2/texts/comm-en" to { _ -> ok(textJson("comm-en", translationOf = "comm", language = "en")) },
        "/v2/texts/other-comm-en" to { _ -> ok(textJson("other-comm-en", translationOf = "other-comm", language = "en")) },
        "/v2/texts/other-comm" to { _ -> ok(textJson("other-comm", commentaryOf = "root")) },
        "/v2/editions/e-comm" to { _ -> ok(mapOf("id" to "e-comm", "text_id" to "comm")) },
    )

    @Test
    fun `open root - same work is a translation, commentaries nest their translations`() = runTest {
        val api = FakeLibraryApi(
            resourceTexts() + mapOf(
                "/v2/segments/s1" to { _ -> ok(segmentJson("s1", "1", listOf(listOf(0, 5)), textId = "root", editionId = "e-root")) },
                "/v2/segments/s1/related" to { _ ->
                    ok(
                        pageJson(
                            listOf(
                                segmentJson("r0", "1", listOf(listOf(0, 5)), textId = "root", editionId = "e-root2"),
                                segmentJson("r1", "1", listOf(listOf(0, 5)), textId = "trans", editionId = "e-trans"),
                                segmentJson("c2", "3", listOf(listOf(10, 15)), textId = "comm", editionId = "e-comm"),
                                segmentJson("c1", "2", listOf(listOf(5, 10)), textId = "comm", editionId = "e-comm"),
                                segmentJson("ce", "2", listOf(listOf(5, 10)), textId = "comm-en", editionId = "e-comm-en"),
                                segmentJson("oc", "2", listOf(listOf(5, 10)), textId = "other-comm-en", editionId = "e-oc"),
                                segmentJson("r5", "1", listOf(listOf(0, 5))),
                            ),
                            limit = 20,
                        ),
                    )
                },
            ),
        )
        val repository = repo(api)

        val resources = repository.loadSegmentResources("s1")
        repository.loadSegmentResources("s1")

        assertFalse(resources.hasRootWork)
        assertTrue(resources.rootTexts.isEmpty())
        assertEquals(listOf("e-trans"), resources.translations.map { it.editionId })
        assertEquals("Title trans", resources.translations.single().title)
        assertEquals(listOf("e-comm", "e-oc"), resources.commentaries.map { it.editionId })
        val comm = resources.commentaries.first()
        assertEquals(listOf("c1", "c2"), comm.segments.map { it.id })
        assertEquals(listOf("e-comm-en"), comm.translations.map { it.editionId })
        assertEquals(3, resources.commentaryEditionCount)
        assertEquals(1, api.count("/v2/segments/s1/related"))
        assertEquals(1, api.count("/v2/texts/root"))
        assertEquals(1, api.count("/v2/texts/comm"))
    }

    @Test
    fun `open translated commentary - root work in any language, own work as translations`() = runTest {
        val api = FakeLibraryApi(
            resourceTexts() + mapOf(
                "/v2/segments/s1" to { _ -> ok(segmentJson("s1", "1", listOf(listOf(0, 5)), textId = "comm-en", editionId = "e-comm-en")) },
                "/v2/segments/s1/related" to { _ ->
                    ok(
                        pageJson(
                            listOf(
                                segmentJson("r0", "1", listOf(listOf(0, 5)), textId = "root", editionId = "e-root"),
                                segmentJson("r1", "1", listOf(listOf(0, 5)), textId = "trans", editionId = "e-trans"),
                                segmentJson("c1", "2", listOf(listOf(5, 10)), textId = "comm", editionId = "e-comm"),
                                segmentJson("oc", "2", listOf(listOf(5, 10)), textId = "other-comm-en", editionId = "e-oc"),
                                segmentJson("x", "2", listOf(listOf(5, 10)), textId = "missing", editionId = "e-x"),
                            ),
                            limit = 20,
                        ),
                    )
                },
            ),
        )

        val resources = repo(api).loadSegmentResources("s1")

        assertTrue(resources.hasRootWork)
        assertEquals(listOf("e-root", "e-trans"), resources.rootTexts.map { it.editionId })
        assertEquals(listOf("e-comm", "e-x"), resources.translations.map { it.editionId })
        assertEquals(listOf("e-oc"), resources.commentaries.map { it.editionId })
    }

    @Test
    fun `the open text is known from an edition the reader already loaded`() = runTest {
        val api = FakeLibraryApi(
            resourceTexts() + mapOf(
                "/v2/editions/e-comm/segmentation/segments" to { _ -> ok(pageJson(listOf(segmentJson("s1", "1", listOf(listOf(0, 5)))))) },
                "/v2/segments/s1/related" to { _ ->
                    ok(
                        pageJson(
                            listOf(
                                segmentJson("c1", "2", listOf(listOf(5, 10)), textId = "comm-en", editionId = "e-comm2"),
                                segmentJson("r0", "1", listOf(listOf(0, 5)), textId = "root", editionId = "e-root"),
                            ),
                            limit = 20,
                        ),
                    )
                },
            ),
        )
        val repository = repo(api)
        repository.getEditionSegments("e-comm")

        val resources = repository.loadSegmentResources("s1")

        assertEquals(0, api.count("/v2/segments/s1"))
        assertEquals(listOf("e-root"), resources.rootTexts.map { it.editionId })
        assertEquals(listOf("e-comm2"), resources.translations.map { it.editionId })
    }

    // loadEditionContent and loadResourceContent

    @Test
    fun `slices every segment from one content fetch`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/editions/e1/content" to { _ -> ok("cdefghi") },
                "/v2/editions/e1" to { _ -> ok(mapOf("id" to "e1", "text_id" to "t", "source" to "src")) },
            ),
        )
        val edition = LibraryRelatedEdition(
            editionId = "e1",
            text = null,
            segments = listOf(
                LibrarySegment.fromJson(jsonOf(segmentJson("a", "1", listOf(listOf(2, 4)))) as kotlinx.serialization.json.JsonObject)!!,
                LibrarySegment.fromJson(jsonOf(segmentJson("b", "2", listOf(listOf(4, 6), listOf(6, 9)))) as kotlinx.serialization.json.JsonObject)!!,
            ),
        )

        val content = repo(api).loadEditionContent(edition)

        assertEquals(listOf(listOf("cd"), listOf("ef", "ghi")), content.segmentLines)
        assertEquals("src", content.source)
        val request = api.requests.single { it.path.endsWith("/content") }
        assertEquals(mapOf("span_start" to listOf("2"), "span_end" to listOf("9")), request.query)
    }

    @Test
    fun `slices segment content and attaches the edition source`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/segments/r1/content" to { _ -> ok("abcdef") },
                "/v2/editions/e1" to { _ -> ok(mapOf("id" to "e1", "text_id" to "t1", "type" to "critical", "source" to "https://dharmamitra.org")) },
            ),
        )

        val content = repo(api).loadResourceContent(relatedSegment(0 to 3, 3 to 6))

        assertEquals(listOf("abc", "def"), content.lines)
        assertEquals("https://dharmamitra.org", content.source)
    }

    @Test
    fun `reads offsets relative to the first line`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/segments/r1/content" to { _ -> ok("abcdef") },
                "/v2/editions/e1" to { _ -> ok(mapOf("id" to "e1", "text_id" to "t1")) },
            ),
        )

        assertEquals(listOf("abc", "def"), repo(api).loadResourceContent(relatedSegment(40 to 43, 43 to 46)).lines)
    }

    @Test
    fun `keeps the content when the edition lookup fails`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/segments/r1/content" to { _ -> ok("abcdef") },
                "/v2/editions/e1" to { _ -> ok(mapOf("detail" to "boom"), code = 500) },
            ),
        )

        val content = repo(api).loadResourceContent(relatedSegment(0 to 3, 3 to 6))

        assertEquals(listOf("abc", "def"), content.lines)
        assertNull(content.source)
    }

    // Shared loads

    @Test
    fun `callers asking at once share one load`() = runTest {
        val api = FakeLibraryApi(mapOf("/v2/editions/e1/yigchungs" to { _ -> ok(listOf(mark(0, 1))) }))
        val gate = CompletableDeferred<Unit>().also { api.gates["/v2/editions/e1/yigchungs"] = it }
        val repository = repo(api)

        val a = async { repository.getYigchungs("e1") }
        val b = async { repository.getYigchungs("e1") }
        runCurrent()
        gate.complete(Unit)

        assertEquals(a.await(), b.await())
        assertEquals(1, api.count("/v2/editions/e1/yigchungs"))
    }

    @Test
    fun `a failed load is tried again by the next caller`() = runTest {
        var code = 500
        val api = FakeLibraryApi(mapOf("/v2/texts/t1" to { _ -> ok(textJson("t1"), code = code) }))
        val repository = repo(api)

        try {
            repository.getText("t1")
            fail("expected a failure")
        } catch (_: Exception) {
        }
        code = 200

        assertEquals("t1", repository.getText("t1").id)
        assertEquals(2, api.count("/v2/texts/t1"))
    }
}
