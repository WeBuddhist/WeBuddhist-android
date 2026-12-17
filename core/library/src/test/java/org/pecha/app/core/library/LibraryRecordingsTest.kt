package org.pecha.app.core.library

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.pecha.app.core.network.RequestFlags

/**
 * Ported from Flutter `test/features/library/data/repositories/library_recordings_test.dart`
 * (WeBuddhist-app 19a2d0e2a). The audio link is served from `content/url`
 * here (Flutter: `audio-url`); the fallback is tested in [LibraryRemoteTest].
 */
class LibraryRecordingsTest {
    private fun recording(id: String, audioId: String = "aud-1", editionId: String? = "ed-1") = mapOf(
        "id" to id,
        "title" to mapOf("en" to "Voice only"),
        "duration_ms" to 218636,
        "audio_id" to audioId,
        "text_id" to "text-1",
        "edition_id" to editionId,
        "format" to "m4a",
        "size_bytes" to 3536961,
    )

    private fun chantText(vararg audios: String, editions: List<String> = emptyList()) =
        mapOf("id" to "text-1", "title" to mapOf("bo" to "x"), "language" to "bo", "editions" to editions, "audios" to audios.toList())

    private val edition = "/v2/editions/ed-1" to { _: FakeLibraryApi.Request -> ok(mapOf("id" to "ed-1", "text_id" to "text-1")) }

    private fun TestScope.repo(api: FakeLibraryApi) = api.repository(this)

    @Test
    fun `parse a recording and pick a localized title`() {
        val parsed = LibraryRecording.fromJson(jsonOf(recording("rec-1")) as JsonObject)!!

        assertEquals(218636, parsed.durationMs)
        assertEquals("Voice only", parsed.titleIn("bo"))
        val values = mapOf("zh-Hant" to "藏", "en" to "Tibetan", "bo" to "")
        assertEquals("藏", pickLocalized(values, "zh"))
        assertEquals("Tibetan", pickLocalized(values, "bo"))
        assertEquals("Tibétain", pickLocalized(mapOf("fr" to "Tibétain"), "bo"))
        assertEquals("", pickLocalized(emptyMap(), "en"))
    }

    @Test
    fun `lists the edition's recordings, then the text's others`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                edition,
                "/v2/editions/ed-1/recordings" to { _ -> ok(listOf(recording("rec-1"))) },
                "/v2/texts/text-1" to { _ -> ok(chantText("aud-1", "aud-2")) },
                "/v2/audios/aud-2/recordings" to { _ ->
                    // rec-1 listed twice by the server: kept once.
                    ok(listOf(recording("rec-2", audioId = "aud-2", editionId = "ed-other"), recording("rec-1")))
                },
            ),
        )
        val repository = repo(api)

        assertEquals(listOf("rec-1", "rec-2"), repository.getChantRecordings("ed-1").map { it.id })
        // aud-1 is already covered by the edition's own recording.
        assertEquals(0, api.count("/v2/audios/aud-1/recordings"))

        repository.getChantRecordings("ed-1")
        assertEquals(1, api.count("/v2/editions/ed-1/recordings"))
    }

    @Test
    fun `a chant with no recordings reads as an empty list`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                edition,
                "/v2/editions/ed-1/recordings" to { _ -> ok(emptyList<Any>()) },
                "/v2/texts/text-1" to { _ -> ok(chantText()) },
            ),
        )
        val repository = repo(api)

        assertTrue(repository.getChantRecordings("ed-1").isEmpty())
        assertFalse(repository.hasChantRecordings("ed-1"))
    }

    @Test
    fun `hasChantRecordings reads the text's performances`() = runTest {
        val api = FakeLibraryApi(mapOf(edition, "/v2/texts/text-1" to { _ -> ok(chantText("aud-1")) }))
        val repository = repo(api)

        assertTrue(repository.hasChantRecordings("ed-1"))
        assertEquals(0, api.count("/v2/editions/ed-1/recordings"))
        // An unknown chant counts as none instead of failing the list.
        assertFalse(repository.hasChantRecordings("missing"))
    }

    @Test
    fun `getRecordingAudioUrl asks again every time, past the HTTP cache`() = runTest {
        var served = 0
        val api = FakeLibraryApi(
            mapOf("/v2/recordings/rec-1/content/url" to { _ -> ok(mapOf("url" to "https://s3/rec-1?sig=${++served}", "expires_at" to "2026-12-17T10:00:00Z")) }),
        )
        val repository = repo(api)

        assertTrue(repository.getRecordingAudioUrl("rec-1").endsWith("sig=1"))
        assertTrue(repository.getRecordingAudioUrl("rec-1").endsWith("sig=2"))
        assertTrue(api.requests.all { it.flags == RequestFlags(noCache = true) })
    }

    @Test
    fun `calls each recordings endpoint`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                "/v2/editions/ed-1/recordings" to { _ -> ok(listOf(recording("rec-1"))) },
                "/v2/audios/aud-1/recordings" to { _ -> ok(listOf(recording("rec-1"))) },
                "/v2/texts/text-1/audios" to { _ -> ok(listOf(mapOf("id" to "aud-1", "title" to mapOf("en" to "Sung"), "recordings" to listOf("rec-1")))) },
            ),
        )
        val remote = ApiLibraryRemote(api)

        assertEquals("rec-1", remote.fetchEditionRecordings("ed-1").single().id)
        assertEquals("rec-1", remote.fetchAudioRecordings("aud-1").single().id)
        assertEquals(listOf("rec-1"), remote.fetchTextAudios("text-1").single().recordingIds)
        assertEquals(
            listOf("/v2/editions/ed-1/recordings", "/v2/audios/aud-1/recordings", "/v2/texts/text-1/audios"),
            api.requests.map { it.path },
        )
    }

    @Test
    fun `an older text id resolves to its first edition`() = runTest {
        val api = FakeLibraryApi(
            mapOf(
                edition,
                "/v2/texts/text-1" to { _ -> ok(chantText("aud-1", editions = listOf("ed-1"))) },
                "/v2/editions/ed-1/recordings" to { _ -> ok(listOf(recording("rec-1"))) },
            ),
        )
        val repository = repo(api)

        assertEquals("rec-1", repository.getChantRecordings("text-1").single().id)
        assertTrue(repository.hasChantRecordings("text-1"))
    }

    @Test
    fun `an edition with no list of its own uses the text's`() = runTest {
        // No /recordings route: the server answers 404.
        val api = FakeLibraryApi(
            mapOf(
                edition,
                "/v2/texts/text-1" to { _ -> ok(chantText("aud-1")) },
                "/v2/audios/aud-1/recordings" to { _ -> ok(listOf(recording("rec-9", editionId = "ed-other"))) },
            ),
        )

        val recordings = repo(api).getChantRecordings("ed-1")

        assertEquals("rec-9", recordings.single().id)
        assertEquals("ed-other", recordings.single().editionId)
    }

    @Test
    fun `an unknown chant fails the lookup and is retried later`() = runTest {
        val api = FakeLibraryApi()
        val repository = repo(api)

        repeat(2) {
            try {
                repository.getChantRecordings("missing")
                fail("expected a failure")
            } catch (_: Exception) {
            }
        }
        assertEquals(2, api.count("/v2/editions/missing"))
    }

    @Test
    fun `a server error on the list is not hidden as no recordings`() = runTest {
        val api = FakeLibraryApi(mapOf(edition, "/v2/editions/ed-1/recordings" to { _ -> ok(mapOf("detail" to "boom"), code = 500) }))

        try {
            repo(api).getChantRecordings("ed-1")
            fail("expected a failure")
        } catch (_: Exception) {
        }
    }

    @Test
    fun `getTextAudios lists performances, none when unknown`() = runTest {
        val api = FakeLibraryApi(
            mapOf("/v2/texts/text-1/audios" to { _ -> ok(listOf(mapOf("id" to "aud-1", "title" to mapOf("en" to "Sung"), "recordings" to listOf("rec-1")))) }),
        )
        val repository = repo(api)

        assertEquals("aud-1", repository.getTextAudios("text-1").single().id)
        assertTrue(repository.getTextAudios("missing").isEmpty())
    }

    @Test
    fun `an empty audio link is an error, not a blank url`() = runTest {
        val api = FakeLibraryApi(mapOf("/v2/recordings/rec-1/content/url" to { _ -> ok(mapOf("url" to " ")) }))

        try {
            repo(api).getRecordingAudioUrl("rec-1")
            fail("expected a failure")
        } catch (_: Exception) {
        }
    }
}
