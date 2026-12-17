package org.pecha.app.core.texts

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.Outcome

/**
 * Ported from Flutter
 * `test/features/texts/data/repositories/texts_repository_cache_test.dart`
 * (WeBuddhist-app 19a2d0e2a), plus the failures the repository absorbs.
 */
class TextsRepositoryTest {
    private class FakeTextRemote : TextRemote {
        var page: ReaderResponse? = null
        var error: Exception? = null
        var calls = 0

        override suspend fun fetchTextDetails(params: TextDetailsParams): ReaderResponse {
            calls++
            error?.let { throw it }
            return page!!
        }

        override suspend fun multilingualSearch(query: String, language: String?, textId: String?): MultilingualSearchResponse =
            throw error ?: UnsupportedOperationException()

        override suspend fun alignSegment(segmentId: String, sourceTextId: String, targetTextId: String): String? {
            error?.let { throw it }
            return null
        }

        override suspend fun fetchOutline(textId: String, versionId: String?): TextOutline = throw error ?: UnsupportedOperationException()
    }

    private val dao = FakeScreenCacheDao()
    private val remote = FakeTextRemote()
    private val params = TextDetailsParams(textId = "E1", language = "en")

    private fun TestScope.repository() = TextsRepository(remote, ScreenCacheStore(dao, backgroundScope), backgroundScope)

    private fun page(content: String, partial: Boolean = false) = ReaderResponse(
        textDetail = TextDetail(
            id = "E1", title = "Title", language = "en", type = "text", groupId = "", isPublished = true,
            createdDate = "", updatedDate = "", publishedDate = "", publishedBy = "",
        ),
        content = Toc(id = "E1", textId = "T1", sections = listOf(Section(id = "E1", sectionNumber = 1, segments = listOf(Segment("E1-1", 1, content))))),
        size = 20,
        paginationDirection = "next",
        currentSegmentPosition = 1,
        lastSegmentPosition = 1,
        totalSegments = 1,
        isPartial = partial,
    )

    private fun Outcome<ReaderResponse>.content() = (this as Outcome.Success).value.content.sections.first().segments.first().content

    private fun stored(): ReaderResponse = ReaderResponse.fromJson(Json.parseToJsonElement(dao.entries.values.single()).jsonObject)

    @Test
    fun `first load fetches and stores the page`() = runTest {
        remote.page = page("a")

        val result = repository().fetchTextDetails(params)

        assertEquals("a", result.content())
        assertEquals(page("a"), stored())
        assertEquals(TextsRepository.pageKey(params), dao.entries.keys.single())
    }

    @Test
    fun `a stored page returns at once and refreshes in the background`() = runTest {
        val repository = repository()
        remote.page = page("a")
        repository.fetchTextDetails(params)
        remote.page = page("b")

        val result = repository.fetchTextDetails(params)

        assertEquals("a", result.content())
        runCurrent()
        assertEquals(2, remote.calls)
        assertEquals(page("b"), stored())
    }

    @Test
    fun `a partial page never replaces a stored complete one`() = runTest {
        val repository = repository()
        remote.page = page("a")
        repository.fetchTextDetails(params)
        remote.page = page("b", partial = true)

        val result = repository.fetchTextDetails(params, forceRefresh = true)

        assertEquals("a", result.content())
        assertEquals(page("a"), stored())
    }

    @Test
    fun `a partial page is stored when there is nothing better`() = runTest {
        remote.page = page("b", partial = true)

        repository().fetchTextDetails(params)

        assertTrue(stored().isPartial)
    }

    @Test
    fun `offline with a stored page still opens it`() = runTest {
        val repository = repository()
        remote.page = page("a")
        repository.fetchTextDetails(params)
        remote.error = NetworkException("offline")

        assertEquals("a", repository.fetchTextDetails(params).content())
        runCurrent()
        assertEquals(page("a"), stored())
    }

    @Test
    fun `offline with nothing stored is a network failure`() = runTest {
        remote.error = NetworkException("offline")

        val result = repository().fetchTextDetails(params)

        assertTrue((result as Outcome.Error).failure is NetworkFailure)
    }

    @Test
    fun `a failed alignment or outline counts as none, a failed search is an error`() = runTest {
        val repository = repository()
        remote.error = NetworkException("offline")

        assertNull(repository.alignSegment("s1", "E1", "E2"))
        assertTrue(repository.fetchOutline("E1").isEmpty)
        assertTrue((repository.multilingualSearch("q") as Outcome.Error).failure is NetworkFailure)
    }
}
