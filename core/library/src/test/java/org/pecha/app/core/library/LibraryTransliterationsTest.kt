package org.pecha.app.core.library

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ported from Flutter `test/features/library/data/repositories/library_transliterations_test.dart`
 * (WeBuddhist-app 19a2d0e2a).
 *
 * Root `root`: three verses, the second a yig-chung instruction the
 * publisher gave no phonetics for. `en` renders it; `fr` has gone stale and
 * still names a verse the root no longer has.
 */
class LibraryTransliterationsTest {
    private val rootContent = "ཀཀཀཁཁཁགགག"
    private val enContent = "ka ka|ga ga|old"

    private fun edition(
        id: String,
        type: String = "critical",
        script: String? = null,
        phoneticsFor: String? = null,
        of: String? = null,
        stale: Boolean = false,
        transliterations: List<String> = emptyList(),
    ) = mapOf(
        "id" to id,
        "text_id" to "t1",
        "type" to type,
        "script" to script,
        "phonetics_for" to phoneticsFor,
        "source" to "https://kagyumonlam.org",
        "transliteration_of" to of?.let { mapOf("edition_id" to it, "stale" to stale) },
        "transliterations" to transliterations,
    )

    private fun routes(): Map<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mapOf(
        "/v2/texts/t1" to { _ ->
            // The library lists a text's transliterations first.
            ok(mapOf("id" to "t1", "title" to mapOf("bo" to "སྨོན་ལམ།"), "language" to "bo", "editions" to listOf("fr", "en", "root"), "transliterations" to listOf("fr", "en")))
        },
        "/v2/editions/root" to { _ -> ok(edition("root", transliterations = listOf("fr", "en"))) },
        "/v2/editions/en" to { _ -> ok(edition("en", type = "transliteration", script = "Latn", phoneticsFor = "english", of = "root")) },
        "/v2/editions/plain" to { _ -> ok(edition("plain")) },
        "/v2/editions/root/transliterations" to { _ ->
            ok(
                listOf(
                    edition("en", type = "transliteration", script = "Latn", phoneticsFor = "english", of = "root"),
                    edition("fr", type = "transliteration", script = "Latn", phoneticsFor = "french", of = "root", stale = true),
                ),
            )
        },
        "/v2/editions/root/segmentation/segments" to { _ ->
            ok(pageJson(listOf(segmentJson("r1", "1-1", listOf(listOf(0, 3))), segmentJson("r2", "1-2", listOf(listOf(3, 6))), segmentJson("r3", "1-3", listOf(listOf(6, 9))))))
        },
        "/v2/editions/en/segmentation/segments" to { _ ->
            ok(
                pageJson(
                    listOf(
                        segmentJson("e1", "1-1", listOf(listOf(0, 2), listOf(3, 5))),
                        segmentJson("e3", "1-3", listOf(listOf(6, 11))),
                        // A verse the root has since lost.
                        segmentJson("e9", "1-9", listOf(listOf(12, 15))),
                    ),
                ),
            )
        },
        "/v2/editions/root/content" to { r -> ok(r.slice(rootContent)) },
        "/v2/editions/en/content" to { r -> ok(r.slice(enContent)) },
    )

    private fun TestScope.repo(api: FakeLibraryApi = FakeLibraryApi(routes())) = api.repository(this)

    @Test
    fun `an edition says what it transliterates and for whom`() {
        val parsed = LibraryEdition.fromJson(jsonOf(edition("fr", type = "transliteration", script = "Latn", phoneticsFor = "french", of = "root", stale = true)) as JsonObject)!!

        assertTrue(parsed.isTransliteration)
        assertEquals("french", parsed.phoneticsFor)
        assertEquals(LibraryTransliterationSource("root", stale = true), parsed.transliterationOf)
        val root = LibraryEdition.fromJson(jsonOf(edition("root", transliterations = listOf("fr", "en"))) as JsonObject)!!
        assertFalse(root.isTransliteration)
        assertEquals(listOf("fr", "en"), root.transliterations)
    }

    @Test
    fun `a library without the field lists every edition as before`() {
        val text = LibraryText.fromJson(jsonOf(mapOf("id" to "t1", "title" to mapOf("bo" to "x"), "language" to "bo", "editions" to listOf("a", "b"))) as JsonObject)!!

        assertEquals(listOf("a", "b"), text.editions)
        assertTrue(text.transliterations.isEmpty())
    }

    @Test
    fun `a text id opens the Tibetan edition, not its phonetics`() = runTest {
        assertEquals("root", repo().resolveEdition("t1").id)
    }

    @Test
    fun `a transliteration opened by its id opens what it renders`() = runTest {
        assertEquals("root", repo().resolveEdition("en").id)
    }

    @Test
    fun `an edition with none costs no request`() = runTest {
        val api = FakeLibraryApi(routes())

        assertTrue(repo(api).getTransliterations("plain").isEmpty())
        assertEquals(0, api.count("/v2/editions/plain/transliterations"))
    }

    @Test
    fun `lists an edition's transliterations once`() = runTest {
        val api = FakeLibraryApi(routes())
        val repository = repo(api)

        val listed = repository.getTransliterations("root")
        repository.getTransliterations("root")

        assertEquals(listOf("en", "fr"), listed.map { it.id })
        assertTrue(listed.last().transliterationOf!!.stale)
        assertEquals(1, api.count("/v2/editions/root/transliterations"))
    }

    @Test
    fun `matches lines to verses by reference`() = runTest {
        val lines = repo().getTransliterationLines("root", "en")

        // Two lines of one verse stay two lines; the instruction has no
        // phonetics, and the verse the root lost is left out.
        assertEquals(mapOf("r1" to "ka<br>ka", "r3" to "ga ga"), lines)
    }

    @Test
    fun `keeps the lines for the next verse that asks`() = runTest {
        val api = FakeLibraryApi(routes())
        val repository = repo(api)

        repository.getTransliterationLines("root", "en")
        repository.getTransliterationLines("root", "en")

        assertEquals(1, api.count("/v2/editions/en/content"))
        assertEquals(1, api.count("/v2/editions/en/segmentation/segments"))
    }
}
