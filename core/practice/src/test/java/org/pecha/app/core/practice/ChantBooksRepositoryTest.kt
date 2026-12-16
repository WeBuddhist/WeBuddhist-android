package org.pecha.app.core.practice

import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.PartialCollectionCreateFailure

/**
 * Ported from Flutter `own_chant_books_test.dart` and
 * `fresh_audio_url_test.dart` (WeBuddhist-app d3a07e671), plus
 * `createCollectionWithItems` and the stored detail, which Flutter does
 * not test.
 */
class ChantBooksRepositoryTest {
    private val remote = FakeChantBooksRemote()
    private val dao = FakeScreenCacheDao()

    private fun TestScope.repository() = ChantBooksRepository(remote, ScreenCacheStore(dao, backgroundScope), currentUserId = { "user-1" })

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    private fun Outcome<*>.failure() = (this as Outcome.Error).failure

    /** A server holding [count] books, reporting [count] as the total. */
    private fun books(count: Int) {
        remote.onList = { skip, limit, _, _ ->
            MyRecitationCollectionsPage((skip until minOf(skip + limit, count)).map { MyRecitationCollection("b$it", "Book $it") }, skip, limit, count)
        }
    }

    // Lists

    @Test
    fun `reads every page of the user's own books`() = runTest {
        books(120)

        val result = repository().getOwnCollections(pageSize = 50).value()

        assertEquals(List(120) { "b$it" }, result.map { it.id })
        assertEquals(listOf("list 0 50 OWN me", "list 50 50 OWN me", "list 100 50 OWN me"), remote.calls)
    }

    @Test
    fun `stops after maxPages even if the total says there is more`() = runTest {
        books(1000)

        repository().getOwnCollections(pageSize = 10, maxPages = 3)

        assertEquals(3, remote.calls.size)
    }

    @Test
    fun `reads every page of a space's books as that space`() = runTest {
        books(70)

        val result = repository().getSpaceCollections("s1", pageSize = 50).value()

        assertEquals(70, result.size)
        assertEquals(listOf("list 0 50 null s1", "list 50 50 null s1"), remote.calls)
    }

    // Fresh audio links

    private fun bookWith(url: String) = json("""{"id":"c1","name":"n","items":[{"id":"i1","text_id":"t1","audio":[{"id":"a1","title":"A","url":"$url"}]}]}""")

    @Test
    fun `reads the new link from the book`() = runTest {
        remote.onDetailJson = { _, _ -> bookWith("https://s3/a1?sig=new") }

        assertEquals("https://s3/a1?sig=new", repository().freshAudioUrl("c1", "a1"))
        assertEquals(listOf("detail c1 false"), remote.calls)
    }

    @Test
    fun `a draft is read in its admins' view`() = runTest {
        remote.onDetailJson = { _, manage -> if (manage) bookWith("https://s3/a1?sig=new") else throw NotFoundException("draft") }

        assertEquals("https://s3/a1?sig=new", repository().freshAudioUrl("c1", "a1"))
        assertEquals(listOf("detail c1 false", "detail c1 true"), remote.calls)
    }

    @Test
    fun `a recording the book no longer offers fails`() = runTest {
        remote.onDetailJson = { _, _ -> bookWith("https://s3/a1") }

        try {
            repository().freshAudioUrl("c1", "x")
            fail("expected a failure")
        } catch (_: IllegalStateException) {
        }
    }

    // Creating with chants

    @Test
    fun `creates the book, then adds its chants`() = runTest {
        val book = repository().createCollectionWithItems("Refuge", "", listOf("t1", "t2")).value()

        assertEquals("new", book.id)
        assertEquals(listOf("create Refuge me", "addItems new t1,t2"), remote.calls)
    }

    @Test
    fun `a failed create adds nothing`() = runTest {
        remote.onCreate = { _, _, _ -> throw NetworkException("offline") }

        val result = repository().createCollectionWithItems("Refuge", "", listOf("t1"))

        assertTrue(result is Outcome.Error)
        assertEquals(listOf("create Refuge me"), remote.calls)
    }

    @Test
    fun `chants that fail to add leave the book's id for a retry`() = runTest {
        remote.onAddItems = { _, _ -> throw NetworkException("offline") }

        val failure = repository().createCollectionWithItems("Refuge", "", listOf("t1")).failure()

        assertEquals("new", (failure as PartialCollectionCreateFailure).collectionId)
    }

    @Test
    fun `a retry adds only the missing chants, without a second book`() = runTest {
        remote.onDetailJson = { _, _ -> json("""{"id":"c1","name":"Saved","items":[{"id":"i1","text_id":"t1"}]}""") }

        val book = repository().createCollectionWithItems("Edited", "", listOf("t1", "t2"), existingCollectionId = " c1 ").value()

        assertEquals("Saved", book.name)
        assertEquals(listOf("detail c1 false", "addItems c1 t2"), remote.calls)
    }

    @Test
    fun `a retry that cannot read the book still targets it`() = runTest {
        remote.onDetailJson = { _, _ -> throw NetworkException("offline") }

        val book = repository().createCollectionWithItems("Refuge", "", listOf("t1"), existingCollectionId = "c1", owner = ChantBookOwner.Space("s1")).value()

        assertEquals(MyRecitationCollection(id = "c1", name = "Refuge", imgUrl = "", spaceId = "s1"), book)
        assertEquals(listOf("detail c1 true", "addItems c1 t1"), remote.calls)
    }

    // Stored copies

    @Test
    fun `a book's detail shows stored first, the admin view stored apart`() = runTest {
        dao.put("v1:u:user-1:all:recitation_collection:c1", """{"id":"c1","name":"Old"}""")
        remote.onDetailJson = { _, manage -> json("""{"id":"c1","name":"${if (manage) "Draft" else "New"}"}""") }
        val repository = repository()

        val seen = repository.watchCollectionDetail("c1").take(2).toList()
        repository.refreshCollectionDetail("c1", manage = true)

        assertEquals(listOf("Old", "New"), seen.map { it.value().name })
        assertEquals(setOf("v1:u:user-1:all:recitation_collection:c1", "v1:u:user-1:all:recitation_collection:c1:manage"), dao.entries.keys)
    }

    @Test
    fun `the completion day count is stored as served`() = runTest {
        remote.onCompletionDaysJson = { json("""{"collection_id":"c1","day_count":3}""") }

        assertEquals(3, repository().refreshCompletionDaysCount("c1").value())
        assertEquals(setOf("v1:u:user-1:all:recitation_collection_days:c1"), dao.entries.keys)
    }
}
