package org.pecha.app.core.practice

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `bookmark_models_test.dart` (WeBuddhist-app d3a07e671), plus Android cases. */
class BookmarksTest {
    private fun parse(text: String) = Bookmark.fromJson(Json.parseToJsonElement(text).jsonObject)

    private fun bookmark(type: BookmarkItemType) =
        Bookmark(id = "bookmark-$type", type = type, sourceId = "source-$type", createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH)

    @Test
    fun `parses RECITATION_COLLECTION bookmark rows`() {
        val b = parse(
            """{"id":"bookmark-1","type":"RECITATION_COLLECTION","source_id":"collection-1","name":"Daily chants",
               "created_at":"2026-09-09T10:00:00.000Z","updated_at":"2026-09-09T10:05:00.000Z",
               "recitation_collection":{"id":"collection-1","name":"Morning chants","img_url":"https://example.com/cover.jpg","item_count":3}}""",
        )!!

        assertEquals(BookmarkItemType.RECITATION_COLLECTION, b.type)
        assertEquals("Morning chants", b.displayTitle)
        assertEquals("https://example.com/cover.jpg", b.imageUrl)
        assertEquals(3, b.itemCount)
        assertTrue(b.isOpenable)
        assertEquals(Instant.parse("2026-09-09T10:05:00Z"), b.updatedAt)
    }

    @Test
    fun `marks RECITATION_COLLECTION rows without enrichment as orphaned`() {
        val b = parse(
            """{"id":"bookmark-1","type":"RECITATION_COLLECTION","source_id":"collection-1","name":"Daily chants",
               "created_at":"2026-09-09T10:00:00.000Z"}""",
        )!!

        assertEquals("Daily chants", b.displayTitle)
        assertTrue(b.isOrphaned)
        assertFalse(b.isOpenable)
        assertEquals(b.createdAt, b.updatedAt)
    }

    @Test
    fun `maps RECITATION_COLLECTION rows to the create and check type`() {
        assertEquals(BookmarkType.RECITATION_COLLECTION, bookmarkTypeFromItem(BookmarkItemType.RECITATION_COLLECTION))
        assertEquals("RECITATION_COLLECTION", BookmarkType.RECITATION_COLLECTION.wire)
    }

    @Test
    fun `shows personal and group recitation collections in chants tab`() {
        assertTrue(BookmarkTab.CHANTS.matches(bookmark(BookmarkItemType.RECITATION_COLLECTION)))
        assertTrue(BookmarkTab.CHANTS.matches(bookmark(BookmarkItemType.GROUP_RECITATION_COLLECTION)))
        assertFalse(BookmarkTab.CHANTS.matches(bookmark(BookmarkItemType.TEXT)))
    }

    private fun groupAccumulatorRow(withPayload: Boolean = true) = parse(
        """{"id":"b-1","type":"GROUP_ACCUMULATOR","source_id":"ga-1","created_at":"2026-09-01T08:00:00Z"
           ${if (withPayload) ""","group_accumulator":{"id":"ga-1","group_id":"g-1","title":"Group Mani","image":"https://img/cover.jpg"}""" else ""}}""",
    )

    @Test
    fun `creates GROUP_ACCUMULATOR with its wire value`() {
        assertEquals("GROUP_ACCUMULATOR", BookmarkType.GROUP_ACCUMULATOR.wire)
        assertEquals(BookmarkType.GROUP_ACCUMULATOR, bookmarkTypeFromItem(BookmarkItemType.GROUP_ACCUMULATOR))
    }

    @Test
    fun `parses the nested group_accumulator payload`() {
        val b = groupAccumulatorRow()!!

        assertEquals(BookmarkItemType.GROUP_ACCUMULATOR, b.type)
        assertEquals("ga-1", b.sourceId)
        assertEquals("Group Mani", b.displayTitle)
        assertEquals("https://img/cover.jpg", b.imageUrl)
        assertEquals("g-1", b.groupId)
        assertFalse(b.isOrphaned)
        assertTrue(b.isOpenable)
        assertFalse(b.isRoundLeading)
    }

    @Test
    fun `marks a group accumulation row without its payload as orphaned and unopenable`() {
        val b = groupAccumulatorRow(withPayload = false)!!

        assertTrue(b.isOrphaned)
        assertFalse(b.isOpenable)
        assertEquals("Group accumulation", b.displayTitle)
    }

    @Test
    fun `a group accumulation lists under its own tab, not the mala tab`() {
        val b = groupAccumulatorRow()!!

        assertTrue(BookmarkTab.GROUP_ACCUMULATION.matches(b))
        assertTrue(BookmarkTab.ALL.matches(b))
        assertFalse(BookmarkTab.MALA.matches(b))
        assertFalse(BookmarkTab.CHANTS.matches(b))
        assertFalse(BookmarkTab.TEXTS.matches(b))
    }

    // Android cases

    @Test
    fun `rows missing an id, source id, date or a known type are dropped`() {
        assertNull(parse("""{"type":"TEXT","source_id":"s","created_at":"2026-09-01T08:00:00Z"}"""))
        assertNull(parse("""{"id":"b","type":"TEXT","created_at":"2026-09-01T08:00:00Z"}"""))
        assertNull(parse("""{"id":"b","type":"TEXT","source_id":"s"}"""))
        assertNull(parse("""{"id":"b","type":"PODCAST","source_id":"s","created_at":"2026-09-01T08:00:00Z"}"""))
    }

    @Test
    fun `a verse keeps its text, excerpt and reader id`() {
        val b = parse(
            """{"id":"b","type":"VERSE","source_id":"seg-1","created_at":"2026-09-01T08:00:00Z",
               "text":{"id":"text-1","title":"Heart Sutra","segment":{"id":"seg-1","content":"Form is emptiness"}}}""",
        )!!

        assertEquals("Heart Sutra", b.displayTitle)
        assertEquals("Form is emptiness", b.excerpt)
        assertEquals("text-1", b.textId)
        assertTrue(b.isText)
        assertTrue(BookmarkTab.TEXTS.matches(b))
    }

    @Test
    fun `a series reads its title from a metadata list and its window`() {
        val b = parse(
            """{"id":"b","type":"SERIES","source_id":"series-1","created_at":"2026-09-01T08:00:00Z",
               "series":{"id":"series-1","image":"https://img/s.jpg","start_date":"2026-10-01T00:00:00Z","end_date":"2026-10-21T00:00:00Z",
                         "metadata":[{"title":"Ngondro","language":"en"},{"title":"སྔོན་འགྲོ","language":"bo"}]}}""",
        )!!

        assertEquals("Ngondro", b.displayTitle)
        assertEquals("https://img/s.jpg", b.imageUrl)
        assertEquals(Instant.parse("2026-10-01T00:00:00Z"), b.startDate)
        assertEquals(Instant.parse("2026-10-21T00:00:00Z"), b.endDate)
        assertTrue(BookmarkTab.PLANS.matches(b))
    }

    @Test
    fun `a timer keeps its duration and a mala shows round`() {
        val timer = parse(
            """{"id":"b","type":"TIMER","source_id":"t","created_at":"2026-09-01T08:00:00Z","timer":{"id":"t","title":"Sit","duration":600000}}""",
        )!!
        val mala = parse("""{"id":"m","type":"ACCUMULATOR","source_id":"p","created_at":"2026-09-01T08:00:00Z"}""")!!

        assertEquals(600000, timer.timerDurationMs)
        assertEquals("Sit", timer.displayTitle)
        assertEquals("Mala", mala.displayTitle)
        assertTrue(mala.isRoundLeading)
    }

    @Test
    fun `a group collection needs its space to open, and a personal one never gets a group id`() {
        val group = parse(
            """{"id":"b","type":"GROUP_RECITATION_COLLECTION","source_id":"c","created_at":"2026-09-01T08:00:00Z",
               "group_recitation_collection":{"id":"c","title":"Space chants","item_count":2,"image":{"thumbnail":"https://img/t.jpg"}}}""",
        )!!
        val personal = parse(
            """{"id":"b","type":"RECITATION_COLLECTION","source_id":"c","created_at":"2026-09-01T08:00:00Z",
               "recitation_collection":{"id":"c","title":"Mine","item_count":1,"group_id":"g-1"}}""",
        )!!

        assertFalse(group.isOpenable)
        assertEquals("https://img/t.jpg", group.imageUrl)
        assertNull(personal.groupId)
        assertTrue(personal.isOpenable)
    }

    @Test
    fun `a plan cannot be opened or bookmarked from the app`() {
        assertFalse(bookmark(BookmarkItemType.PLAN).isOpenable)
        assertNull(bookmarkTypeFromItem(BookmarkItemType.PLAN))
    }

    @Test
    fun `a page drops bad rows and defaults its counts`() {
        val page = BookmarksPage.fromJson(
            Json.parseToJsonElement(
                """{"bookmarks":[{"id":"b","type":"TIMER","source_id":"t","created_at":"2026-09-01T08:00:00Z"},{"id":"x"}]}""",
            ).jsonObject,
        )

        assertEquals(1, page.bookmarks.size)
        assertEquals(2, page.total)
        assertEquals(2, page.limit)
    }

    @Test
    fun `visible tabs are all, plus each tab that holds something`() {
        val tabs = BookmarkTab.visibleTabs(listOf(bookmark(BookmarkItemType.TIMER), bookmark(BookmarkItemType.VERSE)))

        assertEquals(listOf(BookmarkTab.ALL, BookmarkTab.TIMERS, BookmarkTab.TEXTS), tabs)
    }
}
