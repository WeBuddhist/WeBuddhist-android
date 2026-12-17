package org.pecha.app.core.reader

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.library.FakeLibraryApi
import org.pecha.app.core.library.alignmentJson
import org.pecha.app.core.library.ok
import org.pecha.app.core.library.pageJson
import org.pecha.app.core.library.segmentJson
import org.pecha.app.core.library.textJson
import org.pecha.app.core.library.threeVerses

/**
 * Ported from Flutter
 * `test/features/library/data/adapters/library_reader_settings_remote_datasource_test.dart`
 * (WeBuddhist-app 19a2d0e2a), plus the stored transliterations.
 */
class LibraryReaderSettingsRemoteTest {
    private fun routes(): Map<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mapOf(
        "/v2/editions/E1" to { _ -> ok(mapOf("id" to "E1", "text_id" to "T1")) },
        "/v2/editions/E3" to { _ -> ok(mapOf("id" to "E3", "text_id" to "T2")) },
        "/v2/editions/E2" to { _ -> ok(mapOf("id" to "E2", "text_id" to "R", "source" to "https://src")) },
        "/v2/texts/T1" to { _ -> ok(textJson("T1", language = "en", translationOf = "R", editions = listOf("E1"))) },
        "/v2/texts/T2" to { _ -> ok(textJson("T2", language = "en", translationOf = "R", editions = listOf("E3"))) },
        "/v2/texts/T3" to { _ -> ok(textJson("T3", language = "ne", translationOf = "R")) },
        "/v2/texts/R" to { _ -> ok(textJson("R", editions = listOf("E2"), translations = listOf("T1", "T2", "T3"))) },
        "/v2/languages" to { _ -> ok(listOf(mapOf("code" to "bo", "name" to "tibetan"), mapOf("code" to "en", "name" to "english"))) },
    )

    private fun TestScope.remote(api: FakeLibraryApi = FakeLibraryApi(routes())) = LibraryReaderSettingsRemote(api.repository(this))

    @Test
    fun `languages list the root language first, counting editions`() = runTest {
        val response = remote().fetchLanguages("E1")

        assertEquals("E1", response.textId)
        assertEquals("Title T1", response.title)
        // T3 has no edition, so Nepali is not offered.
        assertEquals(listOf("bo", "en"), response.availableLanguages.map { it.code })
        assertEquals(listOf(1, 2), response.availableLanguages.map { it.versionCount })
        assertEquals(listOf("Tibetan", "English"), response.availableLanguages.map { it.label })
    }

    @Test
    fun `versions are edition ids with the opened edition first`() = runTest {
        val remote = remote()

        val fromE1 = remote.fetchVersions("E1", "en")
        assertEquals(listOf("E1", "E3"), fromE1.availableVersions.map { it.id })
        assertEquals("Title T1", fromE1.availableVersions.first().title)

        assertEquals(listOf("E3", "E1"), remote.fetchVersions("E3", "en").availableVersions.map { it.id })

        val tibetan = remote.fetchVersions("E1", "bo")
        assertEquals(listOf("E2"), tibetan.availableVersions.map { it.id })
        assertEquals("Title R", tibetan.availableVersions.single().title)
    }

    @Test
    fun `a translation of a translation names the edition it was made from`() = runTest {
        val remote = remote(
            FakeLibraryApi(
                mapOf(
                    "/v2/editions/E-sa" to { _ -> ok(mapOf("id" to "E-sa", "text_id" to "SA")) },
                    "/v2/editions/E-bo" to { _ -> ok(mapOf("id" to "E-bo", "text_id" to "BO")) },
                    "/v2/editions/E-en" to { _ -> ok(mapOf("id" to "E-en", "text_id" to "EN")) },
                    "/v2/texts/SA" to { _ -> ok(textJson("SA", language = "sa", editions = listOf("E-sa"), translations = listOf("BO"))) },
                    "/v2/texts/BO" to { _ -> ok(textJson("BO", translationOf = "SA", editions = listOf("E-bo"), translations = listOf("EN"))) },
                    "/v2/texts/EN" to { _ -> ok(textJson("EN", language = "en", translationOf = "BO", editions = listOf("E-en"))) },
                ),
            ),
        )

        assertEquals("E-bo", remote.fetchVersionInfo("E-en").parentId)
        assertEquals("E-sa", remote.fetchVersionInfo("E-bo").parentId)
        assertEquals("E-bo", remote.fetchVersions("E-en", "en").availableVersions.single().parentId)

        val languages = remote.fetchLanguages("E-en")
        assertEquals(listOf("bo", "en", "sa"), languages.availableLanguages.map { it.code })
        // The Sanskrit root is only ever an original; the Tibetan is a translation.
        assertEquals(listOf(1, 1, 0), languages.availableLanguages.map { it.translationCount })
        assertTrue(remote.fetchVersions("E-en", "sa").availableVersions.single().isRoot)
        assertFalse(remote.fetchVersions("E-en", "bo").availableVersions.single().isRoot)
    }

    @Test
    fun `a translation names the root edition as its parent`() = runTest {
        val remote = remote()

        val translation = remote.fetchVersionInfo("E1")
        // An edition id, not a text id.
        assertEquals("E2", translation.parentId)
        assertEquals("Title T1", translation.title)
        assertNull(remote.fetchVersionInfo("E2").parentId)
        assertEquals(listOf("E2", "E2"), remote.fetchVersions("E2", "en").availableVersions.map { it.parentId })
    }

    // A translation covering little of the original.
    //
    // The root (E-root) has three verses. English is aligned to all of them,
    // Mongolian to the first only (a homage line), Chinese has no alignment
    // but numbers all three, Hindi numbers only the first.

    private fun coverageRoutes(): MutableMap<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mutableMapOf(
        "/v2/editions/E-root" to { _ -> ok(mapOf("id" to "E-root", "text_id" to "R")) },
        "/v2/texts/R" to { _ -> ok(textJson("R", editions = listOf("E-root"), translations = listOf("EN", "MN", "ZH", "HI"))) },
        "/v2/texts/EN" to { _ -> ok(textJson("EN", language = "en", translationOf = "R", editions = listOf("E-en"))) },
        "/v2/texts/MN" to { _ -> ok(textJson("MN", language = "mn", translationOf = "R", editions = listOf("E-mn"))) },
        "/v2/texts/ZH" to { _ -> ok(textJson("ZH", language = "zh", translationOf = "R", editions = listOf("E-zh"))) },
        "/v2/texts/HI" to { _ -> ok(textJson("HI", language = "hi", translationOf = "R", editions = listOf("E-hi"))) },
        "/v2/editions/E-root/segmentation/segments" to { _ -> ok(pageJson(threeVerses("r"))) },
        "/v2/editions/E-zh/segmentation/segments" to { _ -> ok(pageJson(threeVerses("z"))) },
        "/v2/editions/E-hi/segmentation/segments" to { _ -> ok(pageJson(listOf(segmentJson("h1", "1", listOf(listOf(0, 3)))))) },
        "/v2/editions/E-root/alignments/E-en" to { _ -> ok(pageJson(listOf(alignmentJson("r1", "e1"), alignmentJson("r2", "e2"), alignmentJson("r3", "e3")))) },
        "/v2/editions/E-root/alignments/E-mn" to { _ -> ok(pageJson(listOf(alignmentJson("r1", "m1")))) },
        "/v2/editions/E-root/alignments/E-zh" to { _ -> ok(pageJson(emptyList())) },
        "/v2/editions/E-zh/alignments/E-root" to { _ -> ok(pageJson(emptyList())) },
        "/v2/editions/E-root/alignments/E-hi" to { _ -> ok(pageJson(emptyList())) },
        "/v2/editions/E-hi/alignments/E-root" to { _ -> ok(pageJson(emptyList())) },
    )

    @Test
    fun `a translation covering little is not counted as a translation language`() = runTest {
        val languages = remote(FakeLibraryApi(coverageRoutes())).fetchLanguages("E-root")

        // By the alignment: English all, Mongolian one verse of three. By verse number: Chinese all, Hindi one.
        assertEquals(mapOf("bo" to 0, "en" to 1, "hi" to 0, "mn" to 0, "zh" to 1), languages.availableLanguages.associate { it.code to it.translationCount })
    }

    @Test
    fun `a translation covering little is not offered as a version, so the reader never opens it`() = runTest {
        val remote = remote(FakeLibraryApi(coverageRoutes()))

        assertTrue(remote.fetchVersions("E-root", "mn").availableVersions.isEmpty())
        assertEquals(listOf("E-en"), remote.fetchVersions("E-root", "en").availableVersions.map { it.id })
    }

    @Test
    fun `opened on its own, a thin translation is still its own first version`() = runTest {
        val routes = coverageRoutes().apply { put("/v2/editions/E-mn") { _ -> ok(mapOf("id" to "E-mn", "text_id" to "MN")) } }

        assertEquals(listOf("E-mn"), remote(FakeLibraryApi(routes)).fetchVersions("E-mn", "mn").availableVersions.map { it.id })
    }

    @Test
    fun `a language stops at its first edition that covers`() = runTest {
        val api = FakeLibraryApi(
            coverageRoutes().apply { put("/v2/texts/EN") { _ -> ok(textJson("EN", language = "en", translationOf = "R", editions = listOf("E-en", "E-en2"))) } },
        )

        val languages = remote(api).fetchLanguages("E-root")

        assertTrue(languages.availableLanguages.first { it.code == "en" }.translationCount > 0)
        assertEquals(0, api.count("/v2/editions/E-root/alignments/E-en2"))
    }

    @Test
    fun `a translation is measured once, and the text being read stays in memory`() = runTest {
        val api = FakeLibraryApi(coverageRoutes())
        // Room for one edition's verses: the one being read.
        val library = api.repository(this, segmentCacheSize = 1)
        library.getEditionSegments("E-root")
        val remote = LibraryReaderSettingsRemote(library)

        remote.fetchLanguages("E-root")
        remote.fetchLanguages("E-root")
        library.getEditionSegments("E-root")

        // Never pushed out of the cache.
        assertEquals(1, api.count("/v2/editions/E-root/segmentation/segments"))
        // Measured once a session.
        assertEquals(1, api.count("/v2/editions/E-zh/segmentation/segments"))
    }

    @Test
    fun `a translation that cannot be measured is offered, not hidden`() = runTest {
        val routes = coverageRoutes().apply {
            remove("/v2/editions/E-root/alignments/E-mn")
            remove("/v2/editions/E-root/segmentation/segments")
        }

        val languages = remote(FakeLibraryApi(routes)).fetchLanguages("E-root")

        assertEquals(1, languages.availableLanguages.first { it.code == "mn" }.translationCount)
    }

    @Test
    fun `scripts are empty and version info carries the source`() = runTest {
        val remote = remote()

        assertTrue(remote.fetchScripts("E1", "bo").availableScripts.isEmpty())
        val info = remote.fetchVersionInfo("E2")
        assertEquals("E2", info.id)
        assertEquals("bo", info.language)
        assertEquals("https://src", info.sourceLink)
    }

    @Test
    fun `stored transliterations are read from the edition, audience normalized`() = runTest {
        val api = FakeLibraryApi(
            routes() + mapOf(
                "/v2/editions/E2" to { _ -> ok(mapOf("id" to "E2", "text_id" to "R", "transliterations" to listOf("TL1"))) },
                "/v2/editions/E2/transliterations" to { _ ->
                    ok(
                        listOf(
                            mapOf(
                                "id" to "TL1", "text_id" to "R", "type" to "transliteration", "script" to "Latn", "phonetics_for" to "english",
                                "source" to "https://kagyumonlam.org", "transliteration_of" to mapOf("edition_id" to "E2", "stale" to true),
                            ),
                        ),
                    )
                },
            ),
        )

        val transliteration = remote(api).fetchTransliterations("E2").single()

        assertEquals("TL1", transliteration.editionId)
        assertEquals("en", transliteration.audience)
        assertEquals("Latn", transliteration.script)
        assertTrue(transliteration.stale)
        assertEquals("library:en:Latn:https://kagyumonlam.org", transliteration.pickId)
    }
}
