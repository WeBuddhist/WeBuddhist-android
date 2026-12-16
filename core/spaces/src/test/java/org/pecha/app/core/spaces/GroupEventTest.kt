package org.pecha.app.core.spaces

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.spaces.GroupEventParticipationType.OFFLINE
import org.pecha.app.core.spaces.GroupEventParticipationType.ONLINE

/** Ported from Flutter `group_event_model_test.dart`, `event_live_window_test.dart` and `live_events_test.dart`. */
class GroupEventTest {
    private fun event(body: String) = parseGroupEvent(json("""{"id":"e1","group_id":"g1"$body}"""))

    private fun row(id: String, format: GroupEventParticipationType?) =
        GroupEventAccumulation(id = "row-$id", groupAccumulatorId = id, format = format)

    // GroupEventAccumulations

    @Test fun `primary sits last so it is next to the leaderboard`() {
        val rows = listOf(row("a1", OFFLINE), row("a2", ONLINE), row("a3", ONLINE))
        assertEquals("a2", rows.primary?.groupAccumulatorId)
        assertEquals(listOf("a3", "a1", "a2"), rows.displayRows.map { it.groupAccumulatorId })
    }

    @Test fun `a first online primary keeps the plain reversed order`() {
        val rows = listOf(row("a1", ONLINE), row("a2", OFFLINE), row("a3", OFFLINE))
        assertEquals(listOf("a3", "a2", "a1"), rows.displayRows.map { it.groupAccumulatorId })
    }

    @Test fun `online wins over an accumulation without a format`() {
        assertEquals("a2", listOf(row("a1", null), row("a2", ONLINE)).primary?.groupAccumulatorId)
    }

    @Test fun `rows sharing an accumulator id appear once each`() {
        val rows = listOf(row("a1", ONLINE), row("a1", OFFLINE))
        assertEquals(2, rows.displayRows.size)
        assertSame(rows.first(), rows.displayRows.last())
    }

    // Links

    @Test fun `parses youtube links in the order sent`() {
        val e = event(
            ""","youtube":[{"id":"y2","url":"https://youtu.be/gs18skkubuI","label":"tibetan live","language":"BO","display_order":2},
            {"id":"y1","url":"https://youtu.be/BNDTusn8TO8","label":"live","language":"EN","display_order":1}]""",
        )
        assertEquals(listOf("y2", "y1"), e.youtube.map { it.id })
        assertEquals("BO", e.youtube.first().language)
        assertEquals(2, e.youtube.first().displayOrder)
    }

    @Test fun `defaults to no youtube links`() {
        assertTrue(event("").youtube.isEmpty())
    }

    @Test fun `keeps the language on regular links`() {
        assertEquals("EN", event(""","links":[{"id":"l1","type":"zoom","url":"https://meet.google.com/abc","language":"EN"}]""").links.single().language)
    }

    // Participation

    @Test fun `reads my_participation_type`() {
        assertEquals(OFFLINE, event(""","event_format":"hybrid","is_joined":true,"my_participation_type":"offline"""").myParticipationType)
    }

    @Test fun `is undecided when the field is absent or unknown`() {
        assertNull(event("").myParticipationType)
        assertNull(event(""","my_participation_type":"hybrid"""").myParticipationType)
    }

    @Test fun `reads each participant participation_type`() {
        val page = parseGroupEventParticipantsPage(
            json("""{"participants":[{"user_id":"u1","participation_type":"online"},{"user_id":"u2"}],"skip":0,"limit":20,"total":2}"""),
        )
        assertEquals(listOf(ONLINE, null), page.participants.map { it.participationType })
        assertFalse(page.hasMore)
    }

    // Prayer requests

    @Test fun `reads the live prayer request count`() {
        val e = event(""","chat_enabled":true,"prayer_request_count":12""")
        assertTrue(e.chatEnabled)
        assertEquals(12, e.prayerRequestCount)
    }

    @Test fun `prayer requests default to zero`() {
        assertEquals(0, event("").prayerRequestCount)
    }

    // Accumulations

    @Test fun `sorts accumulations by display order and keeps their format`() {
        val e = event(
            ""","group_accumulator_id":"a2","group_accumulator":{"id":"a2","name":"Good deeds"},"accumulations":[
            {"id":"row2","group_accumulator_id":"a2","event_format":"offline","display_order":2,"group_accumulator":{"id":"a2","name":"Good deeds"}},
            {"id":"row1","group_accumulator_id":"a1","event_format":"online","display_order":1,"group_accumulator":{"id":"a1","name":"Health"}}]""",
        )
        assertEquals(listOf("a1", "a2"), e.allAccumulations.map { it.groupAccumulatorId })
        assertEquals("Health", e.allAccumulations.first().groupAccumulator?.name)
        assertEquals(ONLINE, e.allAccumulations.first().format)
        assertEquals(OFFLINE, e.allAccumulations.last().format)
    }

    @Test fun `the first online accumulation is primary whatever its order`() {
        val e = event(
            ""","accumulations":[{"id":"r1","group_accumulator_id":"a1","event_format":"offline","display_order":1},
            {"id":"r2","group_accumulator_id":"a2","event_format":"online","display_order":2},
            {"id":"r3","group_accumulator_id":"a3","event_format":"online","display_order":3}]""",
        )
        assertEquals(listOf("a1", "a2", "a3"), e.allAccumulations.map { it.groupAccumulatorId })
        assertEquals("a2", e.primaryAccumulation?.groupAccumulatorId)
    }

    @Test fun `all in-person accumulations have no primary`() {
        val e = event(
            ""","accumulations":[{"id":"r2","group_accumulator_id":"a2","event_format":"offline","display_order":2},
            {"id":"r1","group_accumulator_id":"a1","event_format":"offline","display_order":1}]""",
        )
        assertNull(e.primaryAccumulation)
        assertEquals(listOf("a2", "a1"), e.allAccumulations.displayRows.map { it.groupAccumulatorId })
    }

    @Test fun `falls back to the single group_accumulator`() {
        val e = event(""","group_accumulator_id":"a1","group_accumulator":{"id":"a1","name":"Good deeds"}""")
        assertTrue(e.accumulations.isEmpty())
        assertEquals("a1", e.allAccumulations.single().groupAccumulatorId)
        assertNull(e.allAccumulations.single().format)
        assertEquals("a1", e.primaryAccumulation?.groupAccumulatorId)
    }

    @Test fun `has no accumulation when the event carries none`() {
        assertTrue(event("").allAccumulations.isEmpty())
        assertNull(event("").primaryAccumulation)
    }

    @Test fun `an accumulation without an accumulator id is skipped`() {
        assertTrue(event(""","accumulations":[{"id":"r1"}]""").accumulations.isEmpty())
    }

    // Participant names

    @Test fun `participant prefers the display name over the full name`() {
        assertEquals("tenz", GroupEventParticipant("u1", username = "tenzin", fullname = "Tenzin Dorje", userDisplayName = "  tenz  ").displayName)
    }

    @Test fun `participant falls back to the full name when the display name is blank`() {
        assertEquals("Tenzin Dorje", GroupEventParticipant("u1", username = "tenzin", fullname = "Tenzin Dorje", userDisplayName = "  ").displayName)
    }

    @Test fun `participant falls back to the username, then to Participant`() {
        assertEquals("tenzin", GroupEventParticipant("u1", username = "tenzin").displayName)
        assertEquals("Participant", GroupEventParticipant("u2").displayName)
    }

    @Test fun `participant parsing forwards display_name`() {
        val p = parseGroupEventParticipant(json("""{"user_id":"u1","username":"tenzin","fullname":"Tenzin Dorje","display_name":"Tenz"}"""))
        assertEquals("Tenz", p.userDisplayName)
        assertEquals("Tenz", p.displayName)
    }

    // Fields

    @Test fun `reads the daily window and its timezone`() {
        val e = event(""","timezone":"Asia/Kolkata","start_time":"07:00","end_time":"17:00"""")
        assertEquals("Asia/Kolkata", e.timezone)
        assertEquals("07:00", e.startTime)
        assertEquals("17:00", e.endTime)
    }

    @Test fun `reads v2 space_ fields`() {
        val e = parseGroupEvent(
            json(
                """{"id":"e1","space_id":"s1","space_name":"Space","space_avatar_url":"https://a.test/s.png",
                "space_accumulator_id":"sa1","space_accumulator":{"id":"sa1","name":"Mani"},
                "space_recitation_collection_id":"rc1","space_recitation_collection":{"id":"rc1","name":"Book"},
                "space_tradition":{"id":"t1","code":"theravada","name":"Theravada"},
                "location":{"id":"l1","space_id":"s1","name":"Temple"},
                "accumulations":[{"id":"a1","space_accumulator_id":"sa2","space_accumulator":{"id":"sa2","name":"Tara"}}]}""",
            ),
        )
        assertEquals("s1", e.groupId)
        assertEquals("Space", e.groupName)
        assertEquals("https://a.test/s.png", e.groupAvatarUrl)
        assertEquals("sa1", e.groupAccumulatorId)
        assertEquals("Mani", e.groupAccumulator?.name)
        assertEquals("rc1", e.groupRecitationCollectionId)
        assertEquals("Book", e.groupRecitationCollection?.name)
        assertEquals("theravada", e.traditionCode)
        assertEquals("s1", e.location?.groupId)
        assertEquals("sa2", e.accumulations.single().groupAccumulatorId)
        assertEquals("Tara", e.accumulations.single().groupAccumulator?.name)
    }

    @Test fun `v1 sends the tradition as group_tradition`() {
        assertEquals("pali", event(""","group_tradition":{"id":"t","code":"pali"}""").traditionCode)
    }

    @Test fun `metadata as the live list sends it, one per language`() {
        val body = ""","metadata":[{"id":"m1","name":"Tara puja","language":"en"},{"id":"m2","name":"སྒྲོལ་མ།","language":"bo"}]"""
        assertEquals("སྒྲོལ་མ།", parseGroupEvent(json("""{"id":"e1"$body}"""), "BO").title)
        assertEquals("Tara puja", parseGroupEvent(json("""{"id":"e1"$body}"""), "it").title)
        assertEquals("en", parseGroupEvent(json("""{"id":"e1"$body}""")).language)
        assertNull(event("").language)
    }

    @Test fun `dates are the instants the API sends`() {
        val e = event(""","start_date":"2026-12-11T22:30:00Z","end_date":"bad"""")
        assertEquals(Instant.parse("2026-12-11T22:30:00Z"), e.startDate)
        assertNull(e.endDate)
    }

    @Test fun `a practice collection opens only when no plan or series is attached`() {
        assertEquals("rc1", event(""","group_recitation_collection_id":" rc1 """").practiceCollectionId)
        assertNull(event(""","plan_id":"p","group_recitation_collection_id":"rc1"""").practiceCollectionId)
        assertTrue(event(""","series":{"id":"s"}""").hasPuja)
        assertFalse(event(""","plan":{"name":"no id"}""").hasPuja)
    }

    // Live window

    private fun liveAt(now: Instant) = isEventLiveAt(
        now = now,
        startDate = Instant.parse("2026-12-03T01:30:00Z"),
        endDate = Instant.parse("2026-12-12T11:30:00Z"),
        timezone = "Asia/Kolkata",
        startTime = "07:00",
        endTime = "17:00",
    )

    @Test fun `live inside the dates and the daily window`() {
        assertTrue(liveAt(Instant.parse("2026-12-04T04:30:00Z"))) // 10:00 IST
    }

    @Test fun `not live inside the dates but outside the daily window`() {
        assertFalse(liveAt(Instant.parse("2026-12-04T14:30:00Z"))) // 20:00 IST
    }

    @Test fun `not live outside the dates`() {
        assertFalse(liveAt(Instant.parse("2026-12-02T04:30:00Z")))
        assertFalse(liveAt(Instant.parse("2026-12-13T04:30:00Z")))
    }

    @Test fun `a window crossing midnight runs past it`() {
        fun night(now: String) = isEventLiveAt(Instant.parse(now), timezone = "UTC", startTime = "22:00", endTime = "02:00")
        assertTrue(night("2026-12-04T23:00:00Z"))
        assertTrue(night("2026-12-04T01:00:00Z"))
        assertFalse(night("2026-12-04T12:00:00Z"))
    }

    @Test fun `no window means all day`() {
        assertTrue(isEventLiveAt(Instant.parse("2026-12-04T23:00:00Z")))
    }

    @Test fun `an unknown zone falls back to device time`() {
        val now = Instant.parse("2026-12-04T10:00:00Z")
        assertTrue(isEventLiveAt(now, timezone = "Mars/Olympus", startTime = "09:00", endTime = "11:00", deviceZone = ZoneId.of("UTC")))
        assertFalse(isEventLiveAt(now, timezone = "Mars/Olympus", startTime = "09:00", endTime = "11:00", deviceZone = ZoneId.of("Asia/Tokyo")))
    }

    @Test fun `GroupEvent isLiveAt uses the event window`() {
        val e = GroupEvent(id = "e1", groupId = "g1", timezone = "Asia/Kolkata", startTime = "07:00", endTime = "17:00")
        assertTrue(e.isLiveAt(Instant.parse("2026-12-04T04:30:00Z")))
        assertFalse(e.isLiveAt(Instant.parse("2026-12-04T14:30:00Z")))
    }

    // Live events

    private val now = Instant.parse("2026-12-04T10:00:00Z")

    private fun live(id: String, featured: Boolean = false, participants: Int = 0, start: String? = null, end: String? = null) =
        GroupEvent(id = id, groupId = "g-$id", featured = featured, participantCount = participants, timezone = "UTC", startTime = start, endTime = end)

    @Test fun `drops events outside their daily window`() {
        val result = liveEventsAt(listOf(live("on", start = "09:00", end = "11:00"), live("later", start = "18:00", end = "20:00"), live("all-day")), now)
        assertEquals(listOf("on", "all-day"), result.map { it.id })
    }

    @Test fun `featured first, then most participants, then backend order`() {
        val result = liveEventsAt(listOf(live("a", participants = 5), live("b", participants = 40), live("c", featured = true, participants = 1), live("d", participants = 5)), now)
        assertEquals(listOf("c", "b", "a", "d"), result.map { it.id })
    }
}
