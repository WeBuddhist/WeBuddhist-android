package org.pecha.app.core.plans

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.model.ResponsiveImage

/**
 * Ported from Flutter `plan_video_model_test.dart` (WeBuddhist-app
 * d3a07e671), plus the plan, day, task and subtask parsing of the Dart
 * models, which Flutter does not test.
 */
class PlanModelsTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    // Videos

    @Test
    fun `a video round-trips through its stored form`() {
        val stored = json("""{"id":"v1","url":"https://youtu.be/dQw4w9WgXcQ","video_id":"dQw4w9WgXcQ","title":"Session 1","display_order":2}""")

        val video = PlanVideo.fromJson(stored)!!

        assertEquals(listOf("v1", "dQw4w9WgXcQ", "Session 1", "2"), listOf(video.id, video.videoId, video.title, video.displayOrder.toString()))
        assertEquals("https://img.youtube.com/vi/dQw4w9WgXcQ/hqdefault.jpg", video.thumbnailUrl)
        assertEquals(stored, video.toJson())
    }

    @Test
    fun `a missing video_id reads as empty`() {
        val video = PlanVideo.fromJson(json("""{"id":"v1","url":"https://youtu.be/dQw4w9WgXcQ","video_id":null,"title":null}"""))!!

        assertEquals("", video.videoId)
        assertEquals(0, video.displayOrder)
    }

    // Plans

    @Test
    fun `a plan reads its cover, author, tags and calendar start`() {
        val plan = Plan.fromJson(
            json(
                """{"id":"p1","title":"Lojong","description":"Mind training","language":"bo","difficulty_level":"beginner",
                "image":{"thumbnail":"t","medium":"m","original":"o"},"total_days":21,"display_order":2,
                "tags":[{"id":"tag1","name":"Compassion"},{"name":"no id"}],
                "author":{"id":"a1","firstname":"Pema","lastname":"Chödrön"},"start_date":"2026-05-14T00:00:00.000Z"}""",
            ),
        )!!

        assertEquals(DifficultyLevel.BEGINNER, plan.difficulty)
        assertEquals(ResponsiveImage("t", "m", "o"), plan.coverImage)
        assertEquals("t", plan.coverImageUrl)
        assertEquals(listOf("Compassion"), plan.tags.map { it.name })
        assertEquals("a1" to "Pema", plan.authorId to plan.authorName)
        assertEquals(LocalDate.of(2026, 5, 14), plan.startDate)
        assertEquals(2, plan.displayOrder)
    }

    @Test
    fun `a legacy cover is a single url, in image or image_url`() {
        assertEquals(ResponsiveImage.uniform("u"), Plan.fromJson(json("""{"id":"p","image":"u"}"""))!!.coverImage)
        assertEquals(ResponsiveImage.uniform("u"), Plan.fromJson(json("""{"id":"p","image":"","image_url":"u"}"""))!!.coverImage)
        assertNull(Plan.fromJson(json("""{"id":"p","image":{},"image_url":""}"""))!!.coverImage)
    }

    @Test
    fun `missing fields read as empty, a plan without an id is dropped`() {
        val plan = Plan.fromJson(json("""{"id":"p"}"""))!!

        assertEquals(Plan(id = "p", title = ""), plan)
        assertEquals(DifficultyLevel.ALL_LEVELS, plan.difficulty)
        assertNull(plan.authorName)
        assertEquals(listOf("p2"), PlansPage.fromJson(json("""{"plans":[{"title":"x"},{"id":"p2"}],"total":2,"skip":0,"limit":20}""")).plans.map { it.id })
    }

    @Test
    fun `difficulty reads any case`() {
        assertEquals(DifficultyLevel.ADVANCED, DifficultyLevel.of("ADVANCED"))
        assertEquals(DifficultyLevel.INTERMEDIATE, DifficultyLevel.of("Intermediate"))
        assertEquals(DifficultyLevel.ALL_LEVELS, DifficultyLevel.of("all"))
    }

    @Test
    fun `plans with an order come first, by that order`() {
        val plans = listOf(Plan("a", "", displayOrder = null), Plan("b", "", displayOrder = 2), Plan("c", "", displayOrder = 1), Plan("d", ""))

        assertEquals(listOf("c", "b", "a", "d"), Plan.sortedByDisplayOrder(plans).map { it.id })
    }

    // The user's plans

    @Test
    fun `a user plan starts on its start date, else the day it was begun`() {
        val zone = ZoneId.of("America/Toronto")
        val begun = UserPlan.fromJson(json("""{"id":"p","total_days":7,"started_at":"2026-09-02T02:00:00Z"}"""))!!
        val fixed = UserPlan.fromJson(json("""{"id":"p","started_at":"2026-09-02T02:00:00Z","start_date":"2026-09-10T00:00:00Z"}"""))!!

        assertEquals(LocalDate.of(2026, 9, 1), begun.effectiveStartDate(zone))
        assertEquals(LocalDate.of(2026, 9, 10), fixed.effectiveStartDate(zone))
    }

    @Test
    fun `a user plan without started_at reads as begun now`() {
        val now = Instant.parse("2026-12-16T08:00:00Z")

        assertEquals(now, UserPlan.fromJson(json("""{"id":"p"}"""), now = { now })!!.startedAt)
    }

    @Test
    fun `progress needs an id and started_at`() {
        val progress = PlanProgress.fromJson(
            json("""{"id":"g","user_id":"u","plan_id":"p","plan":{"id":"p","title":"Lojong"},"started_at":"2026-09-01T00:00:00Z","streak_count":3,"is_completed":false}"""),
        )!!

        assertEquals("Lojong", progress.plan?.title)
        assertEquals(3, progress.streakCount)
        assertNull(PlanProgress.fromJson(json("""{"id":"g"}""")))
    }

    @Test
    fun `an author page reads its social profiles`() {
        val author = Author.fromJson(json("""{"id":"a","firstname":"Pema","lastname":"Chödrön","social_profiles":[{"account":"x","url":"https://x"}]}"""))!!

        assertEquals("Pema Chödrön", author.fullName)
        assertEquals("", author.email)
        assertFalse(author.hasBio)
        assertEquals(listOf(SocialProfile("x", "https://x")), author.socialProfiles)
    }

    // Days, tasks and subtasks

    private val subtasks = """[
        {"id":"s1","content_type":"GROUP_ACCUMULATION","reference":{"id":"acc-1","title":"Mani","group_id":"g"},"reference_id":"old"},
        {"id":"s2","content_type":"group_collection","reference_id":"book-1"},
        {"id":"s3","content_type":"TIMER","duration_ms":600000,"content":null},
        {"id":"s4","content_type":"TIMER","duration_ms":500},
        {"id":"s5","content_type":"SOURCE_REFERENCE","source_text_id":"t","segment_ids":["a","b"],"audio_url":"https://a.mp3","start_ms":10,"end_ms":20},
        {"content_type":"TEXT"}]"""

    @Test
    fun `a day's subtasks name what they point at`() {
        val day = PlanDay.fromJson(json("""{"id":"d1","day_number":1,"tasks":[{"id":"t1","title":"Morning","subtasks":$subtasks,"settings":{"is_live":true,"commentary_text_id":" "}}]}"""))!!
        val task = day.tasks!!.single()
        val (s1, s2, s3, s4, s5) = task.subtasks

        assertEquals(5, task.subtasks.size)
        assertEquals("acc-1", s1.groupAccumulationId)
        assertNull(s1.groupCollectionId)
        assertEquals("book-1", s2.groupCollectionId)
        assertEquals(600_000, s3.timerDurationMs)
        assertNull(s4.timerDurationMs)
        assertTrue(s5.hasOwnAudio)
        assertEquals(listOf("a", "b"), s5.fields.segmentIds)
        assertEquals(TaskSettings(isLive = true), task.settings)
    }

    @Test
    fun `a day keeps its tasks and subtasks through its stored form`() {
        val day = PlanDay.fromJson(json("""{"id":"d1","day_number":1,"audio_url":"https://d.mp3","tasks":[{"id":"t1","title":"Morning","subtasks":$subtasks,"settings":{"is_live":true}}]}"""))!!

        assertEquals(day, PlanDay.fromJson(day.toJson()))
        assertTrue(day.hasAudio)
    }

    @Test
    fun `a day list without tasks keeps them unknown`() {
        assertNull(PlanDay.fromJson(json("""{"id":"d1","day_number":1}"""))!!.tasks)
        assertNull(PlanDay.fromJson(json("""{"id":"d1"}""")))
    }

    @Test
    fun `the user's day reads completion and its subtasks`() {
        val day = UserPlanDay.fromJson(
            json("""{"id":"d1","day_number":2,"is_completed":true,"tasks":[{"id":"t1","title":"Morning","display_order":1,"is_completed":true,"sub_tasks":$subtasks}]}"""),
        )!!
        val task = day.tasks.single()

        assertTrue(day.isCompleted && task.isCompleted)
        assertEquals("acc-1", task.subTasks.first().groupAccumulationId)
        assertEquals("", task.subTasks[2].content)
    }

    @Test
    fun `completion status maps day numbers`() {
        assertEquals(mapOf(1 to true, 2 to false), dayCompletionStatusOf(json("""{"days":[{"day_number":1,"is_completed":true},{"day_number":2},{"is_completed":true}]}""")))
    }

    @Test
    fun `the featured day reads its timers`() {
        val day = FeaturedDay.fromJson(json("""{"id":"f","day_number":3,"tasks":[{"id":"t","title":"Sit","display_order":1,"subtasks":[{"id":"s","content_type":"TIMER","content":null,"duration_ms":60000}]}]}"""))!!

        assertEquals(60_000, day.tasks.single().subtasks.single().timerDurationMs)
    }
}
