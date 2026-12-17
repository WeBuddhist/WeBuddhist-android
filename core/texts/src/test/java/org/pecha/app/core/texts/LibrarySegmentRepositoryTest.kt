package org.pecha.app.core.texts

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.library.FakeLibraryApi
import org.pecha.app.core.library.ok
import org.pecha.app.core.library.pageJson
import org.pecha.app.core.library.segmentJson
import org.pecha.app.core.library.textJson

/**
 * Ported from Flutter
 * `test/features/library/data/adapters/library_segment_repository_test.dart`
 * (WeBuddhist-app 19a2d0e2a).
 *
 * s1 is a verse of a Tibetan root; r1 is another edition of it, r2/r3 two
 * consecutive segments of a commentary on it.
 */
class LibrarySegmentRepositoryTest {
    private fun TestScope.repository() = LibrarySegmentRepository(
        FakeLibraryApi(
            mapOf(
                "/v2/segments/s1" to { _ -> ok(segmentJson("s1", "1", listOf(listOf(0, 3)), textId = "root", editionId = "e-root0")) },
                "/v2/segments/s1/related" to { _ ->
                    ok(
                        pageJson(
                            listOf(
                                segmentJson("r1", "1", listOf(listOf(0, 3)), textId = "trans", editionId = "e-root"),
                                segmentJson("r3", "2", listOf(listOf(6, 9)), textId = "comm", editionId = "e-comm"),
                                segmentJson("r2", "1", listOf(listOf(0, 3), listOf(3, 6)), textId = "comm", editionId = "e-comm"),
                            ),
                            limit = 20,
                        ),
                    )
                },
                "/v2/segments/r1" to { _ -> ok(segmentJson("r1", "1", listOf(listOf(0, 3)), textId = "root", editionId = "e-root")) },
                "/v2/texts/root" to { _ -> ok(textJson("root")) },
                "/v2/texts/trans" to { _ -> ok(textJson("trans", translationOf = "root")) },
                "/v2/texts/comm" to { _ -> ok(textJson("comm", commentaryOf = "root", language = "en")) },
                "/v2/segments/r1/content" to { _ -> ok("བདག") },
                "/v2/editions/e-root/content" to { _ -> ok("བདག") },
                "/v2/editions/e-comm/content" to { _ -> ok("abcdefghi") },
                "/v2/editions/e-root" to { _ -> ok(mapOf("id" to "e-root", "text_id" to "trans", "source" to "https://src")) },
                "/v2/editions/e-comm" to { _ -> ok(mapOf("id" to "e-comm", "text_id" to "comm")) },
            ),
        ).repository(this),
    )

    @Test
    fun `one commentary card holds its segments in reading order`() = runTest {
        val response = repository().getSegmentCommentaries("s1")

        assertEquals("s1", response.parentSegment.segmentId)
        val commentary = response.commentaries.single()
        assertEquals("comm", commentary.textId)
        assertEquals("Title comm", commentary.title)
        assertEquals("en", commentary.language)
        assertEquals("public", commentary.license)
        assertNull(commentary.source)
        assertEquals(2, commentary.count)
        assertEquals(listOf("r2", "r3"), commentary.segments.map { it.segmentId })
        assertEquals(listOf("abc<br>def", "ghi"), commentary.segments.map { it.content })
        assertTrue(commentary.translations.isEmpty())
    }

    @Test
    fun `translations carry the edition source`() = runTest {
        val translation = repository().getSegmentTranslations("s1").translations.single()

        assertEquals("trans", translation.textId)
        assertEquals("e-root", translation.editionId)
        assertEquals("bo", translation.language)
        assertEquals("https://src", translation.source)
        assertEquals("r1", translation.segments.single().id)
        assertEquals("བདག", translation.segments.single().content)
    }

    @Test
    fun `info counts editions and a root has no root text`() = runTest {
        val repository = repository()

        val info = repository.getSegmentInfo("s1")

        assertEquals("s1", info.segmentId)
        assertEquals(1, info.translations)
        assertEquals(1, info.translationEditionIds.size)
        assertEquals(0, info.versionsBesides("e-root"))
        assertEquals(1, info.relatedText.commentaries)
        assertEquals(0, info.relatedText.rootText)
        assertFalse(info.relatedText.hasRootText)
        assertTrue(info.videos.isEmpty())
        assertTrue(repository.getSegmentRootTexts("s1").translations.isEmpty())
    }

    @Test
    fun `segment detail resolves the text title`() = runTest {
        val detail = repository().getSegmentWithTextDetails("r1")

        assertEquals("r1", detail.id)
        assertEquals("བདག", detail.content)
        assertEquals("Title root", detail.textTitle)
    }
}
