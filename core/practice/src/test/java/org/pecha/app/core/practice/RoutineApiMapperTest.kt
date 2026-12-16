package org.pecha.app.core.practice

import java.time.LocalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.timer.PresetTimer

/**
 * Ported from Flutter `routine_api_mapper_test.dart` (WeBuddhist-app
 * d3a07e671). Its "local persistence round trip" cases are not ported: the
 * Hive routine JSON is gone (the routine is stored as the API sent it).
 */
class RoutineApiMapperTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun session(text: String) = requireNotNull(SessionDto.fromJson(json(text)))

    private fun sessionsOf(block: RoutineBlock) = routineBlockToRequest(block).toJson()["sessions"] as JsonArray

    private fun block(vararg items: RoutineItem, time: LocalTime = LocalTime.of(8, 0), title: String? = null) =
        RoutineBlock(time = time, title = title, items = items.toList())

    // SessionType.fromWire

    @Test
    fun `parses PLAN as a first-class plan session`() {
        assertEquals(SessionType.PLAN, SessionType.fromWire("PLAN"))
        assertEquals(SessionType.PLAN, SessionType.fromWire("plan"))
    }

    @Test
    fun `parses SERIES independently of PLAN`() {
        assertEquals(SessionType.SERIES, SessionType.fromWire("SERIES"))
    }

    @Test
    fun `parses GROUP_ACCUMULATOR as its own session type`() {
        assertEquals(SessionType.GROUP_ACCUMULATOR, SessionType.fromWire("GROUP_ACCUMULATOR"))
        assertEquals("GROUP_ACCUMULATOR", SessionType.GROUP_ACCUMULATOR.wire)
    }

    // GROUP_ACCUMULATOR sessions

    @Test
    fun `reads group_accumulator_id as the source id and keeps the image`() {
        val s = session(
            """{"id":"session-ga","session_type":"GROUP_ACCUMULATOR","group_accumulator_id":"ga-1","title":"Group Mani",
               "image":{"thumbnail":"https://img/thumb.jpg","medium":"https://img/medium.jpg","original":"https://img/original.jpg"},
               "display_order":0}""",
        )

        val item = routineItemFromSessionDto(s)

        assertEquals(SessionType.GROUP_ACCUMULATOR, s.sessionType)
        assertEquals("ga-1", s.sourceId)
        assertEquals("ga-1", item.id)
        assertEquals("Group Mani", item.title)
        assertEquals(RoutineItemType.GROUP_ACCUMULATOR, item.type)
        assertEquals("https://img/thumb.jpg", item.coverImage?.thumbnail)
    }

    @Test
    fun `writes group_accumulator_id instead of source_id`() {
        val sessions = sessionsOf(block(RoutineItem("ga-1", "Group Mani", RoutineItemType.GROUP_ACCUMULATOR)))

        assertEquals(json("""{"session_type":"GROUP_ACCUMULATOR","group_accumulator_id":"ga-1","display_order":0}"""), sessions.single())
    }

    // routineItemFromSessionDto

    @Test
    fun `maps a PLAN session onto a plan item`() {
        val item = routineItemFromSessionDto(SessionDto("session-1", SessionType.PLAN, "plan-1", title = "Lojong", language = "en"))

        assertEquals("plan-1", item.id)
        assertEquals(RoutineItemType.PLAN, item.type)
        assertEquals("plan-1", item.currentPlanId)
    }

    @Test
    fun `uses sourceId when PLAN currentPlanId is empty`() {
        val item = routineItemFromSessionDto(SessionDto("session-1", SessionType.PLAN, "plan-1", title = "Lojong", currentPlanId = ""))

        assertNull(item.language)
        assertEquals("plan-1", item.currentPlanId)
    }

    // routineBlockToRequest

    @Test
    fun `writes PLAN for standalone plan items`() {
        val request = routineBlockToRequest(block(RoutineItem("plan-1", "Lojong", RoutineItemType.PLAN), time = LocalTime.of(7, 30)))

        assertEquals(1, request.sessions.size)
        assertEquals(SessionType.PLAN, request.sessions.first().sessionType)
        assertEquals("plan-1", request.sessions.first().sourceId)
        assertEquals(JsonArray(listOf(json("""{"session_type":"PLAN","source_id":"plan-1","display_order":0}"""))), request.toJson()["sessions"])
    }

    @Test
    fun `keeps series, recitation, timer, and mala payloads unchanged`() {
        val sessions = sessionsOf(
            block(
                RoutineItem("series-1", "Ngondro", RoutineItemType.SERIES),
                RoutineItem("text-1", "Heart Sutra", RoutineItemType.RECITATION),
                RoutineItem("timer-1", "", RoutineItemType.TIMER, durationMs = 600000),
                RoutineItem("preset-1", "Om Mani", RoutineItemType.ACCUMULATOR),
                RoutineItem("collection-1", "Daily Chants", RoutineItemType.MY_RECITATION_COLLECTION, itemCount = 3),
            ),
        )

        assertEquals(
            Json.parseToJsonElement(
                """[
                  {"session_type":"SERIES","source_id":"series-1","display_order":0},
                  {"session_type":"RECITATION","source_id":"text-1","display_order":1},
                  {"session_type":"TIMER","display_order":2,"duration_ms":600000},
                  {"session_type":"ACCUMULATOR","accumulator_id":"preset-1","display_order":3},
                  {"session_type":"RECITATION_COLLECTION","source_id":"collection-1","display_order":4}
                ]""",
            ),
            sessions,
        )
    }

    @Test
    fun `a timer without a duration is not sent, and the next keeps its position`() {
        val sessions = sessionsOf(
            block(
                RoutineItem("t", "", RoutineItemType.TIMER),
                RoutineItem("text-1", "Heart Sutra", RoutineItemType.RECITATION),
            ),
        )

        assertEquals(json("""{"session_type":"RECITATION","source_id":"text-1","display_order":1}"""), sessions.single())
    }

    @Test
    fun `the request carries time, time_int and notification state`() {
        val body = routineBlockToRequest(block(time = LocalTime.of(6, 5)).copy(notificationEnabled = false)).toJson()

        assertEquals(json("""{"time":"06:05","time_int":605,"notification_enabled":false,"sessions":[]}"""), body)
    }

    // Linked TIMER sessions

    @Test
    fun `sends the saved timer id as source_id`() {
        val sessions = sessionsOf(
            block(
                RoutineItem(
                    "local-uuid",
                    "",
                    RoutineItemType.TIMER,
                    durationMs = 900000,
                    timer = PresetTimer(id = "timer-abc", name = "Study", durationMs = 900000),
                ),
                time = LocalTime.of(6, 0),
            ),
        )

        assertEquals(json("""{"session_type":"TIMER","source_id":"timer-abc","display_order":0,"duration_ms":900000}"""), sessions.single())
    }

    @Test
    fun `reads the linked timer back with its id and settings`() {
        val s = session(
            """{"id":"session-row-1","session_type":"TIMER","source_id":"timer-abc","title":"Study","duration_ms":900000,"display_order":0,
               "timer":{"id":"timer-abc","type":"user_created","name":"Study","duration":900000,"ambient_sound_id":"sound-1",
                        "bell_at_start":false,"bell_at_end":true,"created_at":"2026-11-11T10:00:00Z"}}""",
        )

        val item = routineItemFromSessionDto(s)

        // The item keeps its row id so two copies of one timer stay distinct.
        assertEquals("session-row-1", item.id)
        assertEquals("timer-abc", item.timer?.id)
        assertEquals("sound-1", item.timer?.ambientSoundId)
        assertEquals(false, item.timer?.bellAtStart)
        assertTrue(item.timer!!.isUserCreated)
    }

    @Test
    fun `a bare duration has no linked timer and re-sends without source_id`() {
        val item = routineItemFromSessionDto(session("""{"id":"session-row-2","session_type":"TIMER","duration_ms":600000,"display_order":0}"""))

        assertNull(item.timer)
        // The row id must never be sent back as a timer id.
        assertFalse("source_id" in (sessionsOf(block(item, time = LocalTime.of(6, 0))).single() as JsonObject))
    }

    @Test
    fun `an older timer session sends its duration as duration`() {
        assertEquals(300000, session("""{"id":"s","session_type":"TIMER","duration":300000,"display_order":0}""").durationMs)
    }

    // Unknown session types

    private val future = """{"id":"session-future","session_type":"SOMETHING_THE_FUTURE_ADDED","source_id":"source-1",
        "title":"From a newer app version","language":"en","display_order":0}"""

    @Test
    fun `parses instead of throwing, so one bad row cannot blank a routine`() {
        val s = session(future)

        assertEquals(SessionType.UNKNOWN, s.sessionType)
        assertEquals("SOMETHING_THE_FUTURE_ADDED", s.rawSessionType)
        assertEquals(RoutineItemType.UNKNOWN, routineItemFromSessionDto(s).type)
    }

    @Test
    fun `round-trips its wire value, so re-syncing never deletes it`() {
        // A time-block PUT replaces every session in the block, so an unknown
        // session has to be echoed back exactly as it arrived.
        val sessions = sessionsOf(block(routineItemFromSessionDto(session(future)), time = LocalTime.of(6, 0)))

        assertEquals(json("""{"session_type":"SOMETHING_THE_FUTURE_ADDED","source_id":"source-1","display_order":0}"""), sessions.single())
    }

    // Existing types

    @Test
    fun `maps SERIES, RECITATION, TIMER, ACCUMULATOR and collections independently of PLAN`() {
        fun typeOf(type: SessionType) = routineItemFromSessionDto(SessionDto("s", type, "src")).type

        assertEquals(RoutineItemType.SERIES, typeOf(SessionType.SERIES))
        assertEquals(RoutineItemType.RECITATION, typeOf(SessionType.RECITATION))
        assertEquals(RoutineItemType.TIMER, typeOf(SessionType.TIMER))
        assertEquals(RoutineItemType.ACCUMULATOR, typeOf(SessionType.ACCUMULATOR))
        assertEquals(RoutineItemType.MY_RECITATION_COLLECTION, typeOf(SessionType.RECITATION_COLLECTION))
        assertEquals(RoutineItemType.GROUP_RECITATION_COLLECTION, typeOf(SessionType.GROUP_RECITATION_COLLECTION))
    }

    @Test
    fun `parses RECITATION_COLLECTION as a personal collection session`() {
        val s = session(
            """{"id":"session-collection","session_type":"RECITATION_COLLECTION","source_id":"collection-1","title":"Daily Chants",
               "language":"en","display_order":0,"item_count":3}""",
        )

        val item = routineItemFromSessionDto(s)

        assertEquals(SessionType.RECITATION_COLLECTION, s.sessionType)
        assertEquals("collection-1", item.id)
        assertEquals("Daily Chants", item.title)
        assertEquals(RoutineItemType.MY_RECITATION_COLLECTION, item.type)
        assertEquals(3, item.itemCount)
    }

    @Test
    fun `source id falls back to plan_id, then the session id`() {
        assertEquals("plan-9", session("""{"id":"s","session_type":"SERIES","plan_id":"plan-9","display_order":0}""").sourceId)
        assertEquals("s", session("""{"id":"s","session_type":"SERIES","source_id":"","display_order":0}""").sourceId)
    }

    @Test
    fun `a recitation keeps its first segment`() {
        val s = session("""{"id":"s","session_type":"RECITATION","source_id":"t","display_order":0,"first_segment":{"id":"seg","content":"om"}}""")

        assertEquals(RecitationFirstSegment("seg", "om"), routineItemFromSessionDto(s).firstSegment)
    }

    // Time block title

    private fun dto(title: String?): TimeBlockDto = requireNotNull(
        TimeBlockDto.fromJson(
            json("""{"id":"tb-1","time":"20:00","time_int":2000,${title?.let { "\"title\":\"$it\"," } ?: ""}"notification_enabled":true,"sessions":[]}"""),
        ),
    )

    @Test
    fun `carries the API title onto the block`() {
        assertEquals("Vesak Day Practice", routineBlockFromDto(dto("Vesak Day Practice"))?.title)
    }

    @Test
    fun `treats a missing or blank API title as unset`() {
        assertNull(routineBlockFromDto(dto(null))?.title)
        assertNull(routineBlockFromDto(dto("   "))?.title)
    }

    @Test
    fun `sends the title on create or update and omits it when unset`() {
        assertEquals("Vesak Day Practice", (routineBlockToRequest(block(title = "Vesak Day Practice")).toJson()["title"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertFalse("title" in routineBlockToRequest(block()).toJson())
    }

    @Test
    fun `normalizeTitle trims and collapses blanks to null`() {
        assertEquals("Evening", RoutineBlock.normalizeTitle("  Evening  "))
        assertNull(RoutineBlock.normalizeTitle("   "))
        assertNull(RoutineBlock.normalizeTitle(""))
        assertNull(RoutineBlock.normalizeTitle(null))
    }

    // Whole routine (Android cases)

    @Test
    fun `a routine response becomes blocks by time with sessions by display order`() {
        val response = RoutineResponse.fromJson(
            json(
                """{"id":"r-1","skip":0,"limit":20,"total":2,"time_blocks":[
                  {"id":"tb-evening","time":"20:00","time_int":2000,"notification_enabled":true,"sessions":[
                    {"id":"b","session_type":"SERIES","source_id":"second","display_order":1},
                    {"id":"a","session_type":"SERIES","source_id":"first","display_order":0}]},
                  {"id":"tb-morning","time":"06:30","time_int":630,"notification_enabled":false,"sessions":[]}]}""",
            ),
        )

        val routine = routineDataFromApiResponse(response)

        assertEquals("r-1", routine.apiRoutineId)
        assertEquals(listOf("tb-morning", "tb-evening"), routine.blocks.map { it.id })
        assertEquals(LocalTime.of(6, 30), routine.blocks.first().time)
        assertEquals("tb-morning", routine.blocks.first().apiTimeBlockId)
        assertFalse(routine.blocks.first().notificationEnabled)
        assertEquals(listOf("first", "second"), routine.blocks.last().items.map { it.id })
    }

    @Test
    fun `no routine is an empty one`() {
        assertEquals(RoutineData(), routineDataFromApiResponse(null))
    }

    @Test
    fun `unreadable blocks and sessions are skipped, not fatal`() {
        val response = RoutineResponse.fromJson(
            json(
                """{"id":"r-1","time_blocks":[
                  {"time":"07:00","time_int":700,"sessions":[]},
                  {"id":"tb-bad-time","time_int":2575,"sessions":[]},
                  {"id":"tb-ok","time":"07:15","sessions":[{"session_type":"PLAN"},{"id":"s","source_id":"x"},{"id":"ok","session_type":"PLAN","source_id":"p"}]}]}""",
            ),
        )

        val routine = routineDataFromApiResponse(response)

        assertEquals(listOf("tb-ok"), routine.blocks.map { it.id })
        assertEquals(LocalTime.of(7, 15), routine.blocks.single().time)
        assertEquals(listOf("p"), routine.blocks.single().items.map { it.id })
    }

    @Test
    fun `a routine without an id cannot be read`() {
        assertNull(RoutineResponse.fromJson(json("""{"time_blocks":[]}""")))
    }

    @Test
    fun `notification ids match the Flutter app's for the same block`() {
        // Values computed with Flutter's `_generateStableNotificationId` in Dart.
        assertEquals(731048, RoutineBlock.stableNotificationId("3f2b8c1e-9a4d-4e6b-8c2f-1d5e7a9b0c3d"))
        assertEquals(853407, RoutineBlock.stableNotificationId("tb-1"))
        assertEquals(307429, RoutineBlock.stableNotificationId(""))
    }
}
