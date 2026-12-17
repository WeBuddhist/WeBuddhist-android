package org.pecha.app.core.library

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ported from Flutter `test/features/library/data/models/library_models_test.dart`
 * (WeBuddhist-app 19a2d0e2a), plus the defensive cases of the Kotlin port
 * (a missing id, transliterations out of editions, audio, recordings, search).
 */
class LibraryModelsTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val textJson = """
        {"bdrc":null,"title":{"en":"Aspiration Prayer from the Bodhicharyāvatāra"},"alt_titles":null,
         "language":"en","commentary_of":null,"translation_of":"17Ui1qnL3NJCnEowPZ2ZQ",
         "category_id":"LCorCb2K98p3TICt3UCDm","license":"public","id":"1JV8GzsC9Q938KzIMd5ul",
         "contributions":[],"commentaries":[],"translations":[],"editions":["9AcmJNU0rKeRKbBjSmDhf"],
         "tag_ids":["ZPcgMZgVJxAMQ7rpfW72a","FZ5STsdU0eLvo7Nb2CpvH"]}
    """

    private fun text(vararg overrides: Pair<String, String>): LibraryText {
        val base = json(textJson).toMutableMap()
        overrides.forEach { (key, value) -> base[key] = Json.parseToJsonElement(value) }
        return LibraryText.fromJson(JsonObject(base))!!
    }

    // LibraryText

    @Test
    fun `parses the texts payload`() {
        val text = text()

        assertEquals("1JV8GzsC9Q938KzIMd5ul", text.id)
        assertEquals("Aspiration Prayer from the Bodhicharyāvatāra", text.displayTitle)
        assertEquals("en", text.language)
        assertEquals("17Ui1qnL3NJCnEowPZ2ZQ", text.translationOf)
        assertEquals("9AcmJNU0rKeRKbBjSmDhf", text.primaryEditionId)
        assertEquals("public", text.license)
        assertTrue("FZ5STsdU0eLvo7Nb2CpvH" in text.tagIds)
        assertTrue(text.isTranslation)
        assertTrue(text.translations.isEmpty())
    }

    @Test
    fun `a root text and a translation are both versions`() {
        assertFalse(text().isCommentary)
        assertFalse(text("translation_of" to "null").isCommentary)
    }

    @Test
    fun `commentary_of marks a commentary`() {
        assertTrue(text("commentary_of" to "\"17Ui1qnL3NJCnEowPZ2ZQ\"").isCommentary)
    }

    @Test
    fun `falls back to any title when none matches the language`() {
        assertEquals("बोधिचर्यावतारको प्रणिधान", text("title" to """{"ne":"बोधिचर्यावतारको प्रणिधान"}""").displayTitle)
    }

    @Test
    fun `has no edition when the list is empty`() {
        assertNull(text("editions" to "[]").primaryEditionId)
    }

    @Test
    fun `transliterations are kept out of the editions`() {
        val text = text("editions" to """["tl1","e1"]""", "transliterations" to """["tl1"]""")

        assertEquals(listOf("e1"), text.editions)
        assertEquals(listOf("tl1"), text.transliterations)
    }

    @Test
    fun `a text without an id does not parse`() {
        assertNull(LibraryText.fromJson(json("""{"title":{"en":"x"}}""")))
    }

    @Test
    fun `texts compare by id`() {
        assertEquals(text(), text("title" to """{"en":"Other"}"""))
    }

    @Test
    fun `LibraryTextPage parses paging fields`() {
        val page = LibraryTextPage.fromJson(json("""{"items":[$textJson],"has_more":true,"offset":0,"limit":20}"""))

        assertEquals(1, page.items.size)
        assertTrue(page.hasMore)
        assertEquals(0, page.offset)
        assertEquals(20, page.limit)
    }

    @Test
    fun `a page drops items without an id and defaults its paging fields`() {
        val page = LibraryTextPage.fromJson(json("""{"items":[$textJson,{"title":{}}]}"""))

        assertEquals(1, page.items.size)
        assertFalse(page.hasMore)
        assertEquals(2, page.limit)
    }

    // LibrarySegment

    @Test
    fun `parses lines and exposes the span bounds`() {
        val segment = LibrarySegment.fromJson(
            json("""{"lines":[{"start":0,"end":37},{"start":37,"end":91}],"id":"dxA4tm5T2bOxqwDdnGymO","type":"verse","reference":"1"}"""),
        )!!

        assertEquals("1", segment.reference)
        assertEquals(2, segment.lines.size)
        assertEquals(0, segment.spanStart)
        assertEquals(91, segment.spanEnd)
        assertNull(segment.editionId)
    }

    @Test
    fun `parses related segment ids`() {
        val segment = LibrarySegment.fromJson(
            json(
                """{"lines":[{"start":0,"end":28}],"id":"DieBc2Srw8bL2zrK0uHQt","type":"verse","reference":"1",
                   "segmentation_id":"S9EcFJ7nhnsj8oIVZeKZ2","edition_id":"f7qs8kKZMFZ30ynqq7cif",
                   "text_id":"17Ui1qnL3NJCnEowPZ2ZQ","tag_ids":null}""",
            ),
        )!!

        assertEquals("f7qs8kKZMFZ30ynqq7cif", segment.editionId)
        assertEquals("17Ui1qnL3NJCnEowPZ2ZQ", segment.textId)
        assertEquals("S9EcFJ7nhnsj8oIVZeKZ2", segment.segmentationId)
    }

    @Test
    fun `segments compare by id`() {
        val a = LibrarySegment(id = "x", type = "", reference = "", lines = emptyList())
        val b = LibrarySegment(id = "x", type = "verse", reference = "2", lines = emptyList())

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    @Test
    fun `a numeric reference reads as its text and a segment without lines has no span`() {
        val segment = LibrarySegment.fromJson(json("""{"id":"s","reference":3}"""))!!

        assertEquals("3", segment.reference)
        assertEquals("", segment.type)
        assertNull(segment.spanStart)
        assertNull(segment.spanEnd)
    }

    // LibraryAlignmentPage

    @Test
    fun `LibraryAlignmentPage parses the pairs and skips malformed ones`() {
        val page = LibraryAlignmentPage.fromJson(
            json(
                """{"items":[
                     {"source_segment":{"id":"59ETmX5S84LvstcM28WXY","type":"verse","reference":"1-1","lines":[{"start":0,"end":26}],"edition_id":"CSltOB4nbWbB81lwGtCrO"},
                      "target_segment":{"id":"9j5CWIuKlBFG77GkI17tr","type":"verse","reference":"1-1","lines":[{"start":0,"end":30}],"edition_id":"Zy1qLwjjwqZ6819190azQ"}},
                     {"source_segment":{"id":"alone"}}
                   ],"has_more":true,"offset":0,"limit":500}""",
            ),
        )

        val pair = page.items.single()
        assertEquals("59ETmX5S84LvstcM28WXY", pair.source.id)
        assertEquals("9j5CWIuKlBFG77GkI17tr", pair.target.id)
        assertEquals("Zy1qLwjjwqZ6819190azQ", pair.target.editionId)
        assertEquals(30, pair.target.spanEnd)
        assertTrue(page.hasMore)
    }

    // LibraryEdition

    @Test
    fun `LibraryEdition parses the source`() {
        val edition = LibraryEdition.fromJson(
            json("""{"type":"critical","source":"https://dharmamitra.org","id":"9AcmJNU0rKeRKbBjSmDhf","text_id":"1JV8GzsC9Q938KzIMd5ul"}"""),
        )!!

        assertEquals("https://dharmamitra.org", edition.source)
        assertEquals("1JV8GzsC9Q938KzIMd5ul", edition.textId)
        assertFalse(edition.isTransliteration)
    }

    @Test
    fun `a transliteration edition names the edition it renders`() {
        val edition = LibraryEdition.fromJson(
            json("""{"id":"tl","text_id":"t","type":"transliteration","script":"Latn","phonetics_for":"en","transliteration_of":{"edition_id":"e1","stale":true}}"""),
        )!!

        assertTrue(edition.isTransliteration)
        assertEquals(LibraryTransliterationSource("e1", stale = true), edition.transliterationOf)
        assertEquals("Latn", edition.script)
    }

    @Test
    fun `a transliteration source without an edition id is ignored`() {
        val edition = LibraryEdition.fromJson(json("""{"id":"e","transliteration_of":{"stale":false}}"""))!!

        assertNull(edition.transliterationOf)
        assertFalse(edition.isTransliteration)
    }

    // HTML helpers

    @Test
    fun `escapes markup and joins lines with breaks`() {
        assertEquals("a &amp; b<br>&lt;i&gt;c&lt;/i&gt;", libraryLinesToHtml(listOf("a & b", "", "<i>c</i>")))
    }

    @Test
    fun `reader segment exposes html`() {
        val segment = LibraryReaderSegment(id = "s", reference = "1", type = "verse", number = 1, lines = listOf("one", "two"), spanStart = 0, spanEnd = 7)

        assertEquals("one<br>two", segment.html)
    }

    @Test
    fun `reader segment keeps html given to it`() {
        val segment = LibraryReaderSegment(
            id = "s", reference = "1", type = "verse", number = 1, lines = listOf("one", "two"), spanStart = 0, spanEnd = 7,
            markedHtml = "one<br><span class=\"yigchung\">two</span>",
        )

        assertEquals("one<br><span class=\"yigchung\">two</span>", segment.html)
    }

    // LibraryYigchung

    @Test
    fun `yigchung parses its span`() {
        val yigchung = LibraryYigchung.fromJson(
            json("""{"span":{"start":2917,"end":3084},"metadata":null,"id":"J75VmkfRfGgwfSdrOMeul","edition_id":"15wVPrtIrRTkGcJvzN4Jo","text_id":"ensaae8K1Hi0n1Wv2JF6o"}"""),
        )

        assertEquals("J75VmkfRfGgwfSdrOMeul", yigchung.id)
        assertEquals("15wVPrtIrRTkGcJvzN4Jo", yigchung.editionId)
        assertEquals("ensaae8K1Hi0n1Wv2JF6o", yigchung.textId)
        assertEquals(LibraryLineSpan(2917, 3084), yigchung.span)
    }

    @Test
    fun `a yigchung with no span is empty`() {
        assertEquals(LibraryLineSpan(0, 0), LibraryYigchung.fromJson(json("""{"id":"x"}""")).span)
    }

    // LibraryTableOfContents

    @Test
    fun `parses nested headings with their spans`() {
        val toc = LibraryTableOfContents.fromJson(
            json(
                """{"id":"Lkvj4CoCjpiOmJPsWd5Ls","edition_id":"BtqPpZvVCamzWXhjObYka","text_id":"W5o6Tyq3hhQDxhmvdoS7B",
                   "sections":[{"id":"3DCy0SjQWuUsdyMcjvANE","title":{"en":"Praises to the Twenty-One Tārās"},"span":{"start":0,"end":5048},
                     "subsections":[{"id":"39KdL1g4CwJD0ughZAPbm","title":{"en":"Meaning of the Title"},"span":{"start":0,"end":197},"subsections":[]}]}]}""",
            ),
        )

        assertEquals("BtqPpZvVCamzWXhjObYka", toc.editionId)
        val top = toc.sections.single()
        assertEquals("Praises to the Twenty-One Tārās", top.titleFor("en"))
        assertEquals(0, top.spanStart)
        assertEquals(5048, top.spanEnd)
        val sub = top.subsections.single()
        assertEquals("39KdL1g4CwJD0ughZAPbm", sub.id)
        assertTrue(196 in sub)
        assertFalse(197 in sub)
        assertTrue(sub.subsections.isEmpty())
    }

    @Test
    fun `titles fall back to any language and tolerate missing fields`() {
        val section = LibraryTocSection.fromJson(json("""{"id":"x","title":{"bo":"ཀ","en":""}}"""))!!

        assertEquals("ཀ", section.titleFor("en"))
        assertEquals(0, section.spanStart)
        assertEquals(0, section.spanEnd)
        assertNull(LibraryTocSection.fromJson(json("""{"id":"y","title":{}}"""))!!.titleFor("en"))
    }

    // Recordings and audio

    @Test
    fun `a recording reads its title in the asked language, else English`() {
        val recording = LibraryRecording.fromJson(
            json("""{"id":"r","title":{"en":"Morning","bo":"ཞོགས་པ"},"duration_ms":61000.0,"edition_id":"e","audio_id":"a","text_id":"t","format":"mp3"}"""),
        )!!

        assertEquals("ཞོགས་པ", recording.titleIn("bo"))
        assertEquals("Morning", recording.titleIn("zh-Hant"))
        assertEquals(61000, recording.durationMs)
    }

    @Test
    fun `pickLocalized compares the main language tag`() {
        assertEquals("中文", pickLocalized(mapOf("en" to "English", "zh-Hant" to " 中文 "), "zh"))
        assertEquals("", pickLocalized(mapOf("bo" to " "), "en"))
    }

    @Test
    fun `an audio lists its named performers`() {
        val audio = LibraryAudio.fromJson(
            json("""{"id":"a","text_id":"t","contributions":[{"type":"person","name":{"en":"Lama"}},{"type":"ai"}],"recordings":["r1","r2"]}"""),
        )!!

        assertEquals(listOf("Lama"), audio.performerNames)
        assertEquals(listOf("r1", "r2"), audio.recordingIds)
    }

    @Test
    fun `an audio url reads expires_in and expires_at`() {
        val url = LibraryAudioUrl.fromJson(json("""{"url":" https://s3/x.mp3 ","expires_at":"2026-12-17T10:00:00Z","expires_in":900}"""))

        assertEquals("https://s3/x.mp3", url.url)
        assertEquals(900, url.expiresIn)
        assertEquals(Instant.parse("2026-12-17T10:00:00Z"), url.expiresAt)
    }

    // Search, languages, related editions

    @Test
    fun `a search hit parses its segments and score`() {
        val hit = LibrarySearchResult.fromJson(
            json("""{"text_id":"t","edition_id":"e","segment_ids":["s1"],"context_span":{"start":0,"end":5},"score":1,"context":"hello"}"""),
        )

        assertEquals(LibrarySearchResult("t", "e", listOf("s1"), "hello", 1.0), hit)
    }

    @Test
    fun `commentary count includes nested translations`() {
        val segment = LibrarySegment(id = "s", type = "", reference = "", lines = emptyList(), textId = "t1")
        val translation = LibraryRelatedEdition("e2", text = null, segments = listOf(segment))
        val commentary = LibraryRelatedEdition("e1", text = null, segments = listOf(segment)).withTranslations(listOf(translation))
        val resources = LibrarySegmentResources(emptyList(), listOf(commentary), emptyList(), hasRootWork = false)

        assertEquals(2, resources.commentaryEditionCount)
        assertEquals("t1", commentary.textId)
        assertEquals(listOf(commentary), resources.of(LibraryResourceKind.COMMENTARY))
    }

    @Test
    fun `a related edition with no text and no segments has an empty text id`() {
        assertEquals("", LibraryRelatedEdition("e", text = null, segments = emptyList()).textId)
    }
}
