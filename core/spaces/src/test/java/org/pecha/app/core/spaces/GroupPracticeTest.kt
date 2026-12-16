package org.pecha.app.core.spaces

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.model.ResponsiveImage
import org.pecha.app.core.plans.DifficultyLevel

/** Ported from Flutter `group_recitation_collection_audio_test.dart`, plus practice and feed cases from the Dart models. */
class GroupPracticeTest {
    // Chant books

    @Test fun `chant items carry their text, and studio audio does not count toward the badge`() {
        val c = parseGroupRecitationCollection(
            json(
                """{"id":"collection-1","group_id":"group-1","name":"Morning","items":[{"id":"chant-1","text_id":"text-1","title":"Aspiration",
                "display_order":1,"audio":[{"id":"audio-1","asset_url":"https://cdn/prayer.mp3"}]}]}""",
            ),
        )
        assertEquals("text-1", c.items.single().textId)
        assertEquals(0, c.audioItemCount)
        assertEquals(1, c.itemCount)
    }

    @Test fun `a list row uses audio_item_count, else reads as no audio`() {
        assertEquals(3, parseGroupRecitationCollection(json("""{"id":"c","group_id":"g","name":"Evening","item_count":9,"audio_item_count":3}""")).audioItemCount)
        assertFalse(parseGroupRecitationCollection(json("""{"id":"c","group_id":"g","name":"Evening","item_count":9}""")).hasAudio)
    }

    @Test fun `chant recordings keep the order sent, name the reciter and drop unplayable ones`() {
        val item = parseGroupRecitationCollection(
            json(
                """{"id":"c","items":[{"id":"b","display_order":2},{"id":"a","display_order":1,"audio":[
                {"id":"r1","url":" https://cdn/1.mp3 ","reciter_name":" Lama ","title":"T1"},
                {"id":"r2","asset_url":"https://cdn/2.mp3","reciter_name":"","title":" Second "},
                {"id":"r3","url":"  "},{"url":"https://cdn/4.mp3"}]}]}""",
            ),
        ).items.first()
        assertEquals("a", item.id)
        assertEquals("en", item.language)
        assertEquals(listOf("r1", "r2"), item.audio.map { it.id })
        assertEquals("Lama", item.audio[0].title)
        assertEquals("https://cdn/1.mp3", item.audio[0].url)
        assertEquals("Second", item.audio[1].title)
    }

    // Practices

    @Test fun `a practice reads its type and its content`() {
        val p = parseGroupPractice(
            json(
                """{"type":"Accumulator","practice_at":"2026-12-01T00:00:00Z","is_joined":true,"group_id":"g","group_name":"Space",
                "accumulator":{"id":"a1","title":"Mani","group_id":"g"}}""",
            ),
        )
        assertEquals(GroupPracticeType.ACCUMULATOR, p.type)
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), p.practiceAt)
        assertTrue(p.isJoined)
        assertEquals("Mani", p.accumulator?.title)
        assertNull(p.series)
    }

    @Test fun `an unknown practice type is a series`() {
        assertEquals(GroupPracticeType.SERIES, parseGroupPractice(json("""{"type":"retreat"}""")).type)
    }

    @Test fun `a space's plan opens as a catalogue plan on its calendar day`() {
        val plan = parseGroupPractice(
            json(
                """{"type":"plan","plan":{"id":"p","title":"Lojong","description":"d","language":"bo","difficulty_level":"INTERMEDIATE",
                "image_url":"https://img/p.webp","total_days":21,"start_date":"2026-05-14T00:00:00Z","author":{"id":"u","firstname":"Pema","lastname":"Chödrön"}}}""",
            ),
        ).plan!!.toPlan()

        assertEquals(LocalDate.of(2026, 5, 14), plan.startDate)
        assertEquals(DifficultyLevel.INTERMEDIATE, plan.difficulty)
        assertEquals(ResponsiveImage.uniform("https://img/p.webp"), plan.coverImage)
        assertEquals("u" to "Pema Chödrön", plan.authorId to plan.authorName)
        assertEquals(listOf("Lojong", "bo", "21"), listOf(plan.title, plan.language, plan.totalDays.toString()))
        assertNull(parseGroupPractice(json("""{"type":"plan","plan":{"id":"p","image_url":""}}""")).plan!!.toPlan().let { it.coverImage ?: it.author })
    }

    @Test fun `a plan practice reads its author's name`() {
        val plan = parseGroupPractice(json("""{"type":"plan","plan":{"id":"p","title":"Lojong","author":{"id":"u","firstname":"Pema","lastname":"Chödrön"}}}""")).plan
        assertEquals("Pema Chödrön", plan?.authorName)
        assertEquals("u", plan?.authorId)
        assertEquals("en", plan?.language)
        assertNull(parseGroupPractice(json("""{"type":"plan","plan":{"id":"p","author":{"firstname":" ","lastname":""}}}""")).plan?.authorName)
    }

    @Test fun `a series practice reads per-language metadata`() {
        val series = parseGroupPractice(json("""{"type":"series","series":{"id":"s","metadata":[{"language":"en","title":"E"},{"language":"bo","title":"བ"}]}}"""), "bo").series
        assertEquals("བ", series?.title)
    }

    @Test fun `the practices page says whether there is more`() {
        val page = parseGroupPracticesPage(json("""{"practices":[{"type":"series"}],"total":3,"skip":1,"limit":1}"""))
        assertEquals(1, page.practices.size)
        assertTrue(page.hasMore)
    }

    // Feed

    @Test fun `a feed post takes the item's space name and avatar when it has none`() {
        val item = parseConnectFeedItem(
            json("""{"type":"post","feed_at":"2026-12-02T00:00:00Z","group_id":"g","group_name":"Space","group_avatar_url":"https://a","post":{"id":"p1","group_name":""}}"""),
            "en",
        )
        assertEquals(ConnectFeedItemType.POST, item.type)
        assertEquals("Space", item.post?.groupName)
        assertEquals("https://a", item.post?.groupAvatarUrl)
        assertEquals("post:p1", item.dedupeKey)
        assertEquals(Instant.parse("2026-12-02T00:00:00Z"), item.sortDate)
    }

    @Test fun `a feed event keeps its own space name`() {
        val item = parseConnectFeedItem(
            json("""{"type":"event","group_name":"Wrapper","event":{"id":"e1","group_name":"Own","start_date":"2026-12-03T00:00:00Z"}}"""),
            "en",
        )
        assertEquals("Own", item.event?.groupName)
        assertEquals("event:e1", item.dedupeKey)
        assertEquals(Instant.parse("2026-12-03T00:00:00Z"), item.sortDate)
    }

    @Test fun `the page drops items missing the content their type names`() {
        val page = parseConnectFeedPage(
            json("""{"items":[{"type":"post"},{"type":"post","post":{"id":"p"}},{"type":"event"},{"type":"video","event":{"id":"e"}}],"total":10}"""),
            "en",
        )
        assertEquals(listOf("post:p", "event:e"), page.items.map { it.dedupeKey })
        assertEquals(2, page.limit)
        assertTrue(page.hasMore)
    }

    @Test fun `a merged practice keys by its content and dates by when it happened`() {
        val practice = GroupPractice(
            type = GroupPracticeType.COLLECTION,
            practiceAt = Instant.parse("2026-12-04T00:00:00Z"),
            groupId = "g",
            collection = GroupRecitationCollection(id = "c1", groupId = "g", name = "Book"),
        )
        val item = ConnectFeedItem.fromPractice(practice)
        assertEquals("practice:c1", item.dedupeKey)
        assertEquals("", item.groupName)
        assertEquals(Instant.parse("2026-12-04T00:00:00Z"), item.sortDate)
    }

    @Test fun `a practice item reads the nested practice when sent, else the item itself`() {
        val nested = parseConnectFeedItem(json("""{"type":"practice","practice":{"type":"plan","plan":{"id":"p"}}}"""), "en")
        assertEquals(GroupPracticeType.PLAN, nested.practice?.type)
        assertEquals("practice:p", nested.dedupeKey)
        val flat = parseConnectFeedItem(json("""{"type":"practice","practice_at":"2026-12-05T00:00:00Z","series":{"id":"s"}}"""), "en")
        assertEquals("practice:s", flat.dedupeKey)
        assertEquals(Instant.parse("2026-12-05T00:00:00Z"), flat.feedAt)
    }
}
