package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `group_accumulator_model_test.dart`, plus Android cases. */
class GroupAccumulatorTest {
    private val mantra = """{"id":"mantra-1","mantra":"ཨོཾ་ཨཀྵོ་བྷྱ་ཧཱུྃ།","title":"Buddha Akshobhya Mantra","pronunciation":"Om Akshobhya Hum",
        "audio_url":null,"mala_image_id":"img-1","mala_image_url":"https://example.com/default.webp",
        "deity_image":{"thumbnail":"https://example.com/t.webp","medium":"https://example.com/m.webp","original":"https://example.com/o.webp"}}"""

    private fun base(extra: String = "") = json(
        """{"id":"acc-1","preset_accumulator_id":null,"text_id":null,"mantra_id":"mantra-1","group_id":"group-1","title":"Space accumulation"$extra}""",
    )

    /** As `GET /v2/spaces/practices?types=accumulator` sends it (dev API, 2026-12-08), after `v1KeysFromV2`. */
    private val feed = json(
        """{"id":"f56aeaee-befb-4716-b211-5dc05503d9e9","preset_accumulator_id":"906c2855-a58d-4857-9f9d-2b7acd3bed44","text_id":null,
        "mantra_id":"fe99a463-0ff4-4588-9791-d938aaebc73c","mantra":null,"mala_image":null,"own_mantra_id":null,"own_mala_image_id":null,
        "group_id":"b9ef4385-28e1-413e-9666-6783e86560e9","title":"10,000,000 Mani Mantras for His Holiness The Dalai Lama's 91st Birthday",
        "image":{"thumbnail":"https://example.com/thumbnail/hq720.webp","medium":"https://example.com/medium/hq720.webp","original":"https://example.com/original/hq720.webp"},
        "image_key":"images/plan_images/original/hq720.webp","target_count":10000000,"start_date":"2026-07-01T00:00:00Z","end_date":"2026-09-30T00:00:00Z",
        "description":null,"metadata":null,"links":[],"is_joined":false,"member_count":61,"total_count":null,
        "created_at":"2026-07-01T06:35:54.676614Z","updated_at":"2026-07-06T01:19:25.015862Z"}""",
    )

    private fun JsonObject.with(vararg fields: Pair<String, Int>) = JsonObject(this + fields.associate { (k, v) -> k to JsonPrimitive(v) })

    // total_count

    @Test fun `the feed sends null, which stays null rather than 0`() {
        val item = parseGroupAccumulator(feed)
        assertNull(item.totalCount)
        assertEquals(10_000_000, item.targetCount)
        assertEquals(61, item.memberCount)
        assertEquals("b9ef4385-28e1-413e-9666-6783e86560e9", item.groupId)
        assertEquals(0.0, item.progressFraction, 0.0)
        assertEquals(Instant.parse("2026-07-01T00:00:00Z"), item.startDate)
        assertEquals(false, item.isJoined)
        assertFalse(item.hasJoined)
    }

    @Test fun `the detail sends the number, which is kept`() {
        val detail = parseGroupAccumulatorDetail(feed.with("total_count" to 314_988, "total_today_count" to 0))
        assertEquals(314_988, detail.accumulator.totalCount)
        assertEquals(0.0314988, detail.accumulator.progressFraction, 1e-9)
    }

    @Test fun `a real zero stays zero`() {
        assertEquals(0, parseGroupAccumulatorDetail(feed.with("total_count" to 0)).accumulator.totalCount)
    }

    @Test fun `a missing key gives null`() {
        assertNull(parseGroupAccumulator(base()).totalCount)
    }

    @Test fun `a total past the target caps the bar at full`() {
        val a = parseGroupAccumulatorDetail(base().with("target_count" to 108, "total_count" to 3188)).accumulator
        assertEquals(3188, a.totalCount)
        assertEquals(1.0, a.progressFraction, 0.0)
        assertEquals(100, a.progressPercent)
    }

    // progressPercent

    private fun of(total: Int, target: Int) = GroupAccumulator(id = "acc-1", presetAccumulatorId = "", groupId = "group-1", title = "Accumulate merit", targetCount = target, totalCount = total)

    @Test fun `rounds down, matching the Practice card`() {
        assertEquals(8, of(109, 1220).progressPercent) // 8.93%
    }

    @Test fun `exact ratios keep their percent`() {
        assertEquals(29, of(29, 100).progressPercent)
        assertEquals(57, of(57, 100).progressPercent)
        assertEquals(29, of(290, 1000).progressPercent)
    }

    @Test fun `shows 100 only at the target`() {
        assertEquals(99, of(1219, 1220).progressPercent)
        assertEquals(100, of(1220, 1220).progressPercent)
        assertEquals(100, of(5000, 1220).progressPercent)
    }

    @Test fun `is 0 without a target or a total`() {
        assertEquals(0, of(109, 0).progressPercent)
        assertEquals(0, GroupAccumulator(id = "acc-1", presetAccumulatorId = "", groupId = "group-1", title = "t", targetCount = 1220).progressPercent)
    }

    @Test fun `a large total does not overflow`() {
        assertEquals(31, of(31_000_000, 100_000_000).progressPercent)
    }

    // Parsing

    @Test fun `parses the space mantra and the resolved mala skin`() {
        val detail = parseGroupAccumulatorDetail(base(""","mantra":$mantra,"mala_image":{"id":"img-2","url":"https://example.com/skin.webp"}"""))
        val a = detail.accumulator
        assertEquals("", a.presetAccumulatorId)
        assertEquals("mantra-1", a.mantra?.id)
        assertEquals("ཨོཾ་ཨཀྵོ་བྷྱ་ཧཱུྃ།", a.mantra?.text)
        assertEquals("Buddha Akshobhya Mantra", a.mantra?.title)
        assertEquals("Om Akshobhya Hum", a.mantra?.pronunciation)
        assertEquals("https://example.com/default.webp", a.mantra?.beadImageUrl)
        assertNotNull(a.mantra?.deityImage)
        assertEquals("https://example.com/skin.webp", a.malaImageUrl)
        assertTrue(a.hasMantraContent)
    }

    @Test fun `the list item carries the mantra too`() {
        assertEquals("Om Akshobhya Hum", parseGroupAccumulator(base(""","mantra":$mantra""")).mantra?.pronunciation)
    }

    @Test fun `a missing or null mantra gives null`() {
        listOf(base(), base(""","mantra":null,"mala_image":null""")).forEach {
            val a = parseGroupAccumulator(it)
            assertNull(a.mantra)
            assertNull(a.malaImageUrl)
        }
    }

    @Test fun `an empty mala skin url gives null`() {
        assertNull(parseGroupAccumulator(base(""","mala_image":{"id":"img-2","url":""}""")).malaImageUrl)
    }

    @Test fun `a mala round falls back to 108`() {
        assertEquals(108, MantraText(id = "m", text = "").roundSize)
        assertEquals(108, MantraText(id = "m", text = "", beadsPerRound = 0).roundSize)
        assertEquals(21, parseMantraText(json("""{"id":"m","beads_per_round":21}""")).roundSize)
    }

    @Test fun `the detail reads the caller's contribution and its YouTube links in order`() {
        val d = parseGroupAccumulatorDetail(
            base(
                ""","user":{"total_count":7,"today_count":2,"username":"t","fullname":"Tenzin","display_name":null,"image":"https://a"},
                "description":"d","links":[{"id":"2","url":"https://y/2","link_type":"youtube","display_order":2},
                {"id":"1","url":"https://y/1","link_type":"YOUTUBE","display_order":1},{"id":"3","url":" ","link_type":"YOUTUBE"},
                {"id":"4","url":"https://w","link_type":"WEB"}]""",
            ),
        )
        assertEquals(7, d.user?.totalCount)
        assertEquals("Tenzin", d.user?.displayName)
        assertEquals("https://a", d.user?.imageUrl)
        assertEquals(listOf("1", "2"), d.youtubeLinks.map { it.id })
        assertEquals(4, d.links.size)
    }

    // Names

    @Test fun `member prefers the display name, then the full name, then the username`() {
        assertEquals("tenz", GroupAccumulatorMember("u1", "tenzin", "Tenzin Dorje", userDisplayName = "  tenz  ").displayName)
        assertEquals("Tenzin Dorje", GroupAccumulatorMember("u1", "tenzin", "Tenzin Dorje", userDisplayName = "  ").displayName)
        assertEquals("tenzin", GroupAccumulatorMember("u2", "tenzin", "").displayName)
    }

    @Test fun `contribution prefers the display name, then the full name, then the username`() {
        assertEquals("tenz", GroupAccumulatorUserContribution(username = "tenzin", fullname = "Tenzin Dorje", userDisplayName = "tenz").displayName)
        assertEquals("Tenzin Dorje", GroupAccumulatorUserContribution(username = "tenzin", fullname = "Tenzin Dorje").displayName)
        assertEquals("tenzin", GroupAccumulatorUserContribution(username = "tenzin").displayName)
    }

    @Test fun `member parsing forwards display_name, else falls back to fullname`() {
        assertEquals("Tenz", parseGroupAccumulatorMember(json("""{"user_id":"u1","username":"tenzin","fullname":"Tenzin Dorje","display_name":"Tenz"}""")).displayName)
        val plain = parseGroupAccumulatorMember(json("""{"user_id":"u1","username":"tenzin","fullname":"Tenzin Dorje","joined_at":"2026-12-01T00:00:00Z","today_count":3}"""))
        assertNull(plain.userDisplayName)
        assertEquals("Tenzin Dorje", plain.displayName)
        assertEquals(3, plain.todayCount)
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), plain.joinedAt)
    }

    @Test fun `pages read their lists and counts`() {
        val list = parseGroupAccumulatorsPage(json("""{"accumulators":[{"id":"a"}],"total":4,"skip":0,"limit":1}"""))
        assertEquals(1, list.accumulators.size)
        assertEquals(4, list.total)
        val members = parseGroupAccumulatorMembersPage(json("""{"members":[{"user_id":"u"}],"member_count":9,"total":9,"skip":0,"limit":20}"""))
        assertEquals(9, members.memberCount)
        assertEquals("u", members.members.single().userId)
    }
}
