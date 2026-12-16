package org.pecha.app.core.mala

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.spaces.BEADS_PER_ROUND

/**
 * Ported from Flutter `accumulator_model_test.dart` and
 * `accumulator_group_model_test.dart` (WeBuddhist-app d3a07e671). The three
 * `toJson` round trips are not ported: rows are stored as the API sent them.
 */
class MalaModelsTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun preset(deityImage: String = "null", extra: String = "", mantraExtra: String = "") = json(
        """{"id":"preset-1","target_count":108,"mala_image_url":"https://example.com/beads.webp",
           "metadata":[{"language":"EN","name":"Green Tara — Protection"}],
           "mantra":{"id":"mantra-1","mantra":"ॐ तारे तुत्तारे तुरे स्वाहा","title":"Green Tara",
             "pronunciation":"Om Tare Tuttare Ture Soha","mala_image_url":"https://example.com/green.webp",
             "deity_image":$deityImage $mantraExtra} $extra}""",
    )

    private fun mantra(text: JsonObject) = requireNotNull(Mantra.fromJson(text))

    // Presets

    @Test
    fun `parses the optional deity image tiers, and prefers the mantra's bead`() {
        val m = mantra(preset("""{"thumbnail":"https://example.com/t.webp","medium":"https://example.com/m.webp","original":"https://example.com/o.webp"}"""))

        assertEquals("https://example.com/t.webp", m.deityImage?.thumbnail)
        assertEquals("https://example.com/m.webp", m.deityImage?.medium)
        assertEquals("https://example.com/o.webp", m.deityImage?.original)
        assertEquals("https://example.com/green.webp", m.beadImageUrl)
    }

    @Test
    fun `deity image is null when absent or empty`() {
        assertNull(mantra(preset()).deityImage)
        assertNull(mantra(preset("{}")).deityImage)
    }

    @Test
    fun `without a mantra bead the row's is used`() {
        assertEquals("https://example.com/beads.webp", mantra(json("""{"id":"p","mala_image_url":"https://example.com/beads.webp"}""")).beadImageUrl)
    }

    @Test
    fun `parses last_used_at`() {
        assertEquals(
            Instant.parse("2026-11-18T07:42:10.123456Z"),
            mantra(preset(extra = ""","last_used_at":"2026-11-18T07:42:10.123456+00:00"""")).lastUsedAt,
        )
    }

    @Test
    fun `last_used_at is null when never used`() {
        assertNull(mantra(preset(extra = ""","last_used_at":null""")).lastUsedAt)
        assertNull(mantra(preset()).lastUsedAt)
    }

    @Test
    fun `the list response carries last_used_id`() {
        val page = PresetsPage.fromJson(json("""{"accumulators":[${preset()},{"metadata":[]}],"total":2,"last_used_id":"preset-1"}"""))

        assertEquals("preset-1", page.lastUsedId)
        assertEquals(listOf("preset-1"), page.presets.map { it.presetId })
        assertEquals(2, page.rawCount)
        assertNull(PresetsPage.fromJson(json("""{"accumulators":[]}""")).lastUsedId)
    }

    @Test
    fun `a mala counts to the round size it sets`() {
        assertEquals(54, mantra(preset(mantraExtra = ""","beads_per_round":54""")).beadsPerRound)
        assertEquals(21, mantra(preset(mantraExtra = ""","beads_per_round":21""")).mantra?.beadsPerRound)
    }

    @Test
    fun `a mala that sets none counts to 108`() {
        assertEquals(BEADS_PER_ROUND, mantra(preset(mantraExtra = ""","beads_per_round":null""")).beadsPerRound)
        assertEquals(BEADS_PER_ROUND, mantra(preset()).beadsPerRound)
        assertEquals(BEADS_PER_ROUND, Mantra(presetId = "p").beadsPerRound)
    }

    @Test
    fun `a round of zero or less falls back to 108`() {
        assertEquals(BEADS_PER_ROUND, mantra(preset(mantraExtra = ""","beads_per_round":0""")).beadsPerRound)
        assertEquals(BEADS_PER_ROUND, mantra(preset(mantraExtra = ""","beads_per_round":-3""")).beadsPerRound)
    }

    @Test
    fun `names are the language's, else English, else the first, else the title or id`() {
        val m = mantra(json("""{"id":"p","metadata":[{"language":"BO","name":"སྒྲོལ་མ།","description":"bo"},{"language":"EN","name":"Tara","description":"en"}],"mantra":{"id":"m","title":""}}"""))

        assertEquals("སྒྲོལ་མ།", m.localizedName("bo"))
        assertEquals("Tara", m.localizedName("zh"))
        assertEquals("en", m.description("zh"))
        assertEquals("Tara", m.displayTitle("en"))
        assertEquals("Green Tara", mantra(preset()).displayTitle("bo"))
        assertEquals("p", Mantra(presetId = "p").localizedName("en"))
    }

    // The user's counts

    @Test
    fun `a detail after a reset has no accumulator and keeps the history`() {
        val count = MalaCount.fromDetail(json("""{"accumulator_id":null,"parent_id":"p","current_count":0,"total_counted":540,"mala_image_url":"b"}"""))

        assertEquals(MalaCount(accumulatorId = null, total = 0, totalCounted = 540, beadImageUrl = "b"), count)
        assertEquals(
            MalaCount(accumulatorId = "a", mantraId = "m", total = 9, updatedAt = Instant.parse("2026-12-01T00:00:00Z")),
            MalaCount.fromAccumulator(json("""{"id":"a","parent_id":"p","mantra_id":"m","current_count":9,"updated_at":"2026-12-01T00:00:00Z"}""")),
        )
    }

    // Space accumulations of a preset

    @Test
    fun `parses an event-linked accumulation with both totals`() {
        val group = AccumulatorGroup.fromJson(
            json(
                """{"group_accumulator_id":"ga-1","group_id":"g-1","title":"Tara praises",
                   "group_name":"Light Of Buddhadharma Foundation International","event_title":"The praise to the twenty-one Tara",
                   "image":{"thumbnail":"https://example.com/t.webp","medium":"https://example.com/m.webp","original":"https://example.com/o.webp"},
                   "target_count":100000,"user_total_count":23,"group_total_count":423,"is_joined":true,
                   "start_date":"2026-09-01T00:00:00Z","end_date":"2026-09-21T00:00:00Z","created_at":"2026-08-20T00:00:00Z"}""",
            ),
        )!!

        assertEquals("ga-1", group.groupAccumulatorId)
        assertEquals("g-1", group.groupId)
        assertEquals("Tara praises", group.title)
        assertEquals("Light Of Buddhadharma Foundation International", group.groupName)
        assertEquals("The praise to the twenty-one Tara", group.eventTitle)
        assertEquals("https://example.com/t.webp", group.image?.thumbnail)
        assertEquals(23, group.userTotalCount)
        assertEquals(423, group.groupTotalCount)
        assertTrue(group.isJoined)
        assertEquals(Instant.parse("2026-09-21T00:00:00Z"), group.endDate)
    }

    @Test
    fun `a plain space accumulation has no event title`() {
        val group = AccumulatorGroup.fromJson(
            json("""{"group_accumulator_id":"ga-2","group_id":"g-2","title":"Green Tara mantra","group_name":"WeBuddhist","event_title":null,"image":null,"user_total_count":6,"group_total_count":189,"is_joined":true}"""),
        )!!

        assertNull(group.eventTitle)
        assertEquals("WeBuddhist", group.groupName)
        assertNull(group.image)
        assertNull(group.endDate)
    }

    @Test
    fun `a payload from before the totals shipped still parses`() {
        val group = AccumulatorGroup.fromJson(json("""{"group_accumulator_id":"ga-3","group_id":"g-3","user_total_count":12,"is_joined":true}"""))!!

        assertNull(group.title)
        assertNull(group.groupName)
        assertNull(group.eventTitle)
        assertEquals(12, group.userTotalCount)
        assertEquals(0, group.groupTotalCount)
    }

    @Test
    fun `missing counts and membership fall back to zero and not joined`() {
        val group = AccumulatorGroup.fromJson(json("""{"group_accumulator_id":"ga-4","group_id":"g-4"}"""))!!

        assertEquals(0, group.userTotalCount)
        assertEquals(0, group.groupTotalCount)
        assertFalse(group.isJoined)
    }

    @Test
    fun `the list keeps the order the API returned, skipping rows without ids`() {
        val groups = AccumulatorGroup.listOf(
            json("""{"groups":[{"group_accumulator_id":"ga-1","group_id":"g-1"},{"group_id":"g-x"},{"group_accumulator_id":"ga-2","group_id":"g-2"}],"total":3}"""),
        )

        assertEquals(listOf("ga-1", "ga-2"), groups.map { it.groupAccumulatorId })
    }

    // Appearance

    @Test
    fun `skin names are tidied for display`() {
        assertEquals("Bodhi seed", MalaSkin("x", "bodhi_seed", "u").displayName)
        assertEquals("Dark Blue", MalaSkin("x", "Dark Blue", "u").displayName)
    }
}
