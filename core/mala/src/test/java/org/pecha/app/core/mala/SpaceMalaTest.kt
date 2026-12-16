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

/**
 * Ported from Flutter `space_mantra_model_test.dart` and
 * `mala_request_model_test.dart` (WeBuddhist-app d3a07e671). The `toJson`
 * round trips are not ported: nothing writes these models back.
 */
class SpaceMalaTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val en = """{"language":"EN","title":"Medicine Buddha","mantra":"ཏདྱ་ཐཱ།","pronunciation":"Tadyatha"}"""
    private val bo = """{"language":"BO","title":"སྨན་བླ།","mantra":"ཏདྱ་ཐཱ།","pronunciation":null}"""

    private fun mantra(metadata: String = "[$en,$bo]", id: String = "m1") = SpaceMantra.fromJson(
        json(
            """{"id":"$id","metadata":$metadata,"mala_image_id":"s1","mala_image_url":"https://s3/bead.webp",
               "deity_image":{"thumbnail":"https://s3/t.webp","medium":"https://s3/m.webp","original":"https://s3/o.webp"},"owner_group_id":"g1"}""",
        ),
    )

    // Space mantras

    @Test
    fun `tolerates missing and wrong-typed fields`() {
        val model = SpaceMantra.fromJson(json("""{"id":"m1","metadata":["junk",{}],"deity_image":"nope"}"""))

        assertEquals("", model.metadata.single().language)
        assertNull(model.deityImage)
        assertNull(model.malaImageUrl)
    }

    @Test
    fun `picks the content language`() {
        val mala = mantra().toMala("bo")!!

        assertEquals("སྨན་བླ།", mala.title)
        assertNull(mala.pronunciation)
        assertEquals("https://s3/bead.webp", mala.beadImageUrl)
        assertEquals("https://s3/m.webp", mala.deityImage?.medium)
    }

    @Test
    fun `falls back to English, then the first language`() {
        assertEquals("Medicine Buddha", mantra().toMala("hi")!!.title)
        assertEquals("སྨན་བླ།", mantra("[$bo]").toMala("hi")!!.title)
    }

    @Test
    fun `is null without an id or a language`() {
        assertNull(mantra(id = "").toMala("en"))
        assertNull(mantra("[]").toMala("en"))
    }

    @Test
    fun `a list may be wrapped or bare`() {
        assertEquals(listOf("a"), SpaceMantra.listOf(Json.parseToJsonElement("""{"mantras":[{"id":"a"}]}""")).map { it.id })
        assertEquals(listOf("b"), SpaceMantra.listOf(Json.parseToJsonElement("""[{"id":"b"},"junk"]""")).map { it.id })
    }

    @Test
    fun `language codes are upper-cased and hyphenated`() {
        assertEquals("EN", mantraLanguageCode("en"))
        assertEquals("ZH-HANS", mantraLanguageCode("zh-hans"))
        assertEquals("ZH-HANS", mantraLanguageCode("zh_Hans"))
    }

    // Draft

    @Test
    fun `a draft needs a name and the original script`() {
        assertTrue(SpaceMalaDraft(name = "a", script = "b").canSubmit)
        assertFalse(SpaceMalaDraft(name = " ", script = "b").canSubmit)
        assertFalse(SpaceMalaDraft(name = "a", script = "").canSubmit)
        assertFalse(SpaceMalaDraft(name = "a", script = " ", pronunciations = mapOf("en" to "om")).canSubmit)
        assertTrue(SpaceMalaDraft(name = "a", script = "b", pronunciations = mapOf("en" to "om")).canSubmit)
    }

    @Test
    fun `a draft starts at 108 beads with no notes`() {
        val draft = SpaceMalaDraft(name = "a", script = "b")

        assertEquals(108, draft.beadsPerRound)
        assertEquals("", draft.notes)
        assertEquals(listOf(108, 54, 27, 21), SpaceMalaDraft.BEADS_PER_ROUND_OPTIONS)
    }

    // Requests

    private val request = json(
        """{"id":"r1","space_id":"g1","status":"CHANGES_REQUESTED","name":"Medicine Buddha",
           "mantras":[{"original_script":"ཏདྱ་ཐཱ།","pronunciations":[{"language":"EN","text":"Tadyatha"}]}],
           "beads_per_round":54,"mala_image_id":"s1","mala_skin":{"id":"s1","name":"jade","url":"https://s3/s1.webp"},
           "background_image_key":"images/k.webp",
           "background_image":{"thumbnail":"https://s3/t.webp","medium":"https://s3/m.webp","original":"https://s3/o.webp"},
           "notes":"Monthly puja","audience":"SPACE","reply":"Please add the Sanskrit script too.","mantra_id":null,
           "requester":{"id":"u1","first_name":"Ana","last_name":null},
           "submitted_at":"2026-12-07T10:00:00Z","reviewed_at":"2026-12-08T09:00:00Z",
           "created_at":"2026-12-07T10:00:00Z","updated_at":"2026-12-08T09:00:00Z"}""",
    )

    @Test
    fun `a request reads every field it keeps`() {
        val r = MalaRequest.fromJson(request)

        assertEquals("r1", r.id)
        assertEquals("g1", r.spaceId)
        assertEquals(MalaRequestStatus.CHANGES_REQUESTED, r.status)
        assertEquals("ཏདྱ་ཐཱ།", r.mantras.single().originalScript)
        assertEquals(MalaRequestPronunciation("EN", "Tadyatha"), r.mantras.single().pronunciations.single())
        assertEquals(54, r.beadsPerRound)
        assertEquals("s1", r.malaSkinId)
        assertEquals("https://s3/s1.webp", r.malaSkinUrl)
        assertEquals("https://s3/m.webp", r.backgroundImage?.medium)
        assertEquals("Please add the Sanskrit script too.", r.reply)
        assertNull(r.mantraId)
        assertEquals(Instant.parse("2026-12-07T10:00:00Z"), r.submittedAt)
    }

    @Test
    fun `a sparse request falls back to safe defaults`() {
        val r = MalaRequest.fromJson(json("""{"id":"r1"}"""))

        assertEquals("", r.name)
        assertTrue(r.mantras.isEmpty())
        assertEquals(SpaceMalaDraft.DEFAULT_BEADS_PER_ROUND, r.beadsPerRound)
        assertNull(r.backgroundImage)
        assertEquals(MalaRequestStatus.UNKNOWN, r.status)
    }

    @Test
    fun `blank request text reads as null`() {
        val r = MalaRequest.fromJson(json("""{"id":"r1","space_id":"g1","status":"IN_REVIEW","name":"Tara","notes":" ","reply":"","background_image":{}}"""))

        assertNull(r.notes)
        assertNull(r.reply)
        assertNull(r.submittedAt)
        assertNull(r.backgroundImage)
    }

    @Test
    fun `knows the four statuses and nothing else`() {
        assertEquals(MalaRequestStatus.IN_REVIEW, MalaRequestStatus.of("IN_REVIEW"))
        assertEquals(MalaRequestStatus.CHANGES_REQUESTED, MalaRequestStatus.of("CHANGES_REQUESTED"))
        assertEquals(MalaRequestStatus.APPROVED, MalaRequestStatus.of("APPROVED"))
        assertEquals(MalaRequestStatus.REJECTED, MalaRequestStatus.of("REJECTED"))
        assertEquals(MalaRequestStatus.UNKNOWN, MalaRequestStatus.of("ARCHIVED"))
        assertEquals(MalaRequestStatus.UNKNOWN, MalaRequestStatus.of(null))
    }

    // Request body

    @Test
    fun `the body sends one mantra with the typed pronunciations`() {
        val body = malaRequestBody(
            SpaceMalaDraft(
                name = " Tara ",
                script = " ༀ་ཏཱ་རེ། ",
                pronunciations = linkedMapOf("en" to " Om Tare ", "zh" to "", "zh_Hans" to "a"),
                malaSkinId = "s1",
                beadsPerRound = 27,
                notes = " From our lineage ",
            ),
            backgroundImageKey = "images/k.webp",
        )

        assertEquals(
            json(
                """{"name":"Tara","mantras":[{"original_script":"ༀ་ཏཱ་རེ།","pronunciations":[{"language":"EN","text":"Om Tare"},{"language":"ZH-HANS","text":"a"}]}],
                   "beads_per_round":27,"mala_image_id":"s1","background_image_key":"images/k.webp","notes":"From our lineage","audience":"SPACE"}""",
            ),
            body,
        )
    }

    @Test
    fun `the body leaves out the skin, image and blank notes when not set`() {
        val body = malaRequestBody(SpaceMalaDraft(name = "Tara", script = "x", notes = "  "))

        assertEquals(listOf("name", "mantras", "beads_per_round", "audience"), body.keys.toList())
        assertEquals("108", body["beads_per_round"].toString())
        assertEquals("[]", body["mantras"]!!.toString().substringAfter("\"pronunciations\":").substringBefore("}"))
    }

    @Test
    fun `the body keeps the first of two spellings of one language`() {
        val body = malaRequestBody(SpaceMalaDraft(name = "Tara", script = "x", pronunciations = linkedMapOf("zh-hans" to "a", "zh_Hans" to "b")))

        assertTrue(body.toString().contains("""[{"language":"ZH-HANS","text":"a"}]"""))
        assertFalse(body.toString().contains(""""text":"b""""))
    }
}
