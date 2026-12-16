package org.pecha.app.core.practice

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.NotFoundFailure
import org.pecha.app.core.error.Outcome

/** Flutter has no repository test for bookmarks; these check what `BookmarkRepository` does. */
class BookmarksRepositoryTest {
    private val remote = FakeBookmarksRemote()
    private val dao = FakeScreenCacheDao()
    private var userId: String? = "user-1"

    private fun TestScope.repository() = BookmarksRepository(remote, ScreenCacheStore(dao, backgroundScope), currentUserId = { userId })

    private fun rows(vararg ids: String): JsonArray = Json.parseToJsonElement(
        ids.joinToString(",", "[", "]") { """{"id":"$it","type":"TIMER","source_id":"t-$it","created_at":"2026-09-01T08:00:00Z"}""" },
    ).jsonArray

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    private fun Outcome<*>.failure() = (this as Outcome.Error).failure

    @Test
    fun `stored bookmarks show first, then the server's`() = runTest {
        dao.put("v1:u:user-1:bo:bookmarks", rows("old").toString())
        remote.onBookmarks = { rows("old", "new") }

        val seen = repository().watchBookmarks("bo").take(2).toList()

        assertEquals(listOf(listOf("old"), listOf("old", "new")), seen.map { o -> o.value().map { it.id } })
        assertEquals(listOf("bookmarks bo"), remote.calls)
    }

    @Test
    fun `without a content language the list is stored under all`() = runTest {
        remote.onBookmarks = { rows("b-1") }

        repository().refreshBookmarks(null)

        assertTrue(dao.entries.containsKey("v1:u:user-1:all:bookmarks"))
    }

    @Test
    fun `unreadable rows are dropped, the rest shown`() = runTest {
        remote.onBookmarks = { Json.parseToJsonElement("""[{"id":"x"},${rows("b-1")[0]},3]""").jsonArray }

        assertEquals(listOf("b-1"), repository().refreshBookmarks("en").value().map { it.id })
    }

    @Test
    fun `signed-out users get an authentication failure, no request`() = runTest {
        userId = null

        assertTrue(repository().watchBookmarks("en").first().failure() is AuthenticationFailure)
        assertTrue(repository().refreshBookmarks("en").failure() is AuthenticationFailure)
        assertEquals(emptyList<String>(), remote.calls)
    }

    @Test
    fun `fetching from the network is not stored`() = runTest {
        remote.onBookmarks = { rows("b-1") }

        assertEquals(1, repository().fetchBookmarks("en").value().size)
        assertTrue(dao.entries.isEmpty())
    }

    @Test
    fun `save, check and remove answer as outcomes`() = runTest {
        remote.onExists = { id, _ -> BookmarkExistsResult(true, "b-$id") }
        remote.onDelete = { throw NotFoundException("Bookmark not found") }
        val repository = repository()

        assertTrue(repository.createBookmark(BookmarkType.TEXT, "text-1", "Heart Sutra") is Outcome.Success)
        assertEquals(BookmarkExistsResult(true, "b-text-1"), repository.checkBookmarkExists("text-1", BookmarkType.TEXT).value())
        assertTrue(repository.deleteBookmark("b-text-1").failure() is NotFoundFailure)
        assertEquals(listOf("create TEXT text-1 Heart Sutra", "exists text-1 TEXT", "delete b-text-1"), remote.calls)
    }
}
