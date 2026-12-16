package org.pecha.app.core.plans

import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The series model, read as Flutter's `SeriesModel.fromJson` and `toEntity`, and `SeriesPlanUtils`. */
class SeriesTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun series(text: String, language: String = "en") = requireNotNull(Series.fromJson(json(text), language))

    private val metadata = """[{"title":"Sems","language":"bo"},{"title":"Mind","sub_title":"Sub","description":"About","language":"EN"},{"title":"Esprit","language":"fr"}]"""

    @Test
    fun `metadata is the language's, else English, else the first`() {
        assertEquals("Sems", series("""{"id":"s","metadata":$metadata}""", "BO").title)
        assertEquals("Mind", series("""{"id":"s","metadata":$metadata}""", "zh").title)
        assertEquals("Esprit", series("""{"id":"s","metadata":[{"title":"Esprit","language":"fr"}]}""", "zh").title)
        val one = series("""{"id":"s","metadata":{"title":"One","sub_title":"Sub","description":"About","language":"bo"}}""")
        assertEquals(Triple("One", "Sub", "About"), Triple(one.title, one.subTitle, one.description))
    }

    @Test
    fun `missing fields read as empty, and an id may be a number`() {
        val s = series("""{"id":7}""")

        assertEquals("7", s.id)
        assertEquals("", s.title)
        assertEquals(0, s.planCount)
        assertNull(s.group)
        assertNull(Series.fromJson(json("""{"metadata":{}}"""), "en"))
    }

    @Test
    fun `plans skip rows without an id, and the plan count falls back to them`() {
        val s = series("""{"id":"s","plans":[{"id":"p1"},{"title":"partial"},{"id":"p2"}]}""")

        assertEquals(listOf("p1", "p2"), s.plans.map { it.id })
        assertEquals(2, s.planCount)
        assertEquals(5, series("""{"id":"s","plan_count":5}""").planCount)
    }

    @Test
    fun `plans pending only when counted but not loaded`() {
        assertTrue(series("""{"id":"s","plan_count":3}""").isPlansPayloadPending)
        assertFalse(series("""{"id":"s","plan_count":0}""").isPlansPayloadPending)
        assertFalse(series("""{"id":"s","plan_count":1,"plans":[{"id":"p"}]}""").isPlansPayloadPending)
    }

    @Test
    fun `dates are calendar days`() {
        val s = series("""{"id":"s","start_date":"2026-12-01T00:00:00Z","end_date":"2026-12-31"}""")

        assertEquals(LocalDate.of(2026, 12, 1), s.startDate)
        assertEquals(LocalDate.of(2026, 12, 31), s.endDate)
    }

    @Test
    fun `the space comes from group or space, its metadata in the language or the first`() {
        val g = series(
            """{"id":"s","space":{"id":"g","slug":"sangha","is_public":true,"avatar_url":"a","banner_url":"b",
              "metadata":[{"title":"Gelug","language":"en"},{"title":"Dge lugs","language":"bo"}]}}""",
            "bo",
        ).group!!
        assertEquals(SeriesGroup("g", "sangha", true, "Dge lugs", null, null, "a", "b"), g)
        assertEquals("Gelug", series("""{"id":"s","group":{"id":"g","metadata":[{"title":"Gelug","language":"en"}]}}""", "zh").group!!.title)
    }

    @Test
    fun `progress and partner`() {
        val s = series("""{"id":"s","progress":{"total_day_count":10,"current_day_number":4},"partner":{"group_name":"Sangha","group_image":"i"}}""")

        assertEquals(0.4, s.progress!!.fraction, 1e-9)
        assertEquals(SeriesPartner("Sangha", "i"), s.partner)
        assertNull(series("""{"id":"s","partner":{"group_name":""}}""").partner)
        assertEquals(0.0, SeriesProgress(0, 3).fraction, 0.0)
        assertEquals(1.0, SeriesProgress(2, 5).fraction, 0.0)
    }

    @Test
    fun `a page moves past unreadable rows`() {
        val page = SeriesPage.fromJson(json("""{"series":[{"id":"a"},{"metadata":{}}],"skip":0,"limit":2,"total":5}"""), "en", SeriesQuery("en"))

        assertEquals(listOf("a"), page.series.map { it.id })
        assertEquals(2, page.nextSkip)
        assertTrue(page.hasMore)
        assertFalse(SeriesPage.fromJson(json("""{"series":[]}"""), "en", SeriesQuery("en", skip = 10)).hasMore)
    }

    @Test
    fun `enrolled ids read every shape the server has sent`() {
        fun ids(text: String) = enrolledSeriesIdsOf(Json.parseToJsonElement(text))

        assertEquals(setOf("a", "b"), ids("""["a","b",""]"""))
        assertEquals(setOf("a", "b"), ids("""{"enrollments":[{"series_id":"a"},{"id":"b"},{}]}"""))
        assertEquals(setOf("a"), ids("""{"series":[{"id":"a"}]}"""))
        assertEquals(emptySet<String>(), ids("""{"total":0}"""))
    }

    @Test
    fun `the first plan of a series gets the preview days`() {
        val s = series("""{"id":"s","plans":[{"id":"late","display_order":2},{"id":"first","display_order":1},{"id":"none"}]}""")

        assertEquals("first", SeriesPlans.firstPlanIn(s)?.id)
        assertEquals(SeriesPlans.FIRST_PLAN_PREVIEW_DAY_COUNT, SeriesPlans.previewUnlockDayCountFor("first", series = s))
        assertEquals(SeriesPlans.FIRST_PLAN_PREVIEW_DAY_COUNT, SeriesPlans.previewUnlockDayCountFor("first", seriesList = listOf(series("""{"id":"x"}"""), s)))
        assertEquals(0, SeriesPlans.previewUnlockDayCountFor("late", series = s))
        assertNull(SeriesPlans.firstPlanIn(series("""{"id":"x"}""")))
    }
}
