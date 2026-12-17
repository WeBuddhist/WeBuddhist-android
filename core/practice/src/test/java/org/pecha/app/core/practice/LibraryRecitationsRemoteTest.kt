package org.pecha.app.core.practice

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.library.FakeLibraryApi
import org.pecha.app.core.library.ok
import org.pecha.app.core.library.pageJson
import org.pecha.app.core.library.textJson

/**
 * Ported from Flutter
 * `test/features/library/data/adapters/library_recitations_remote_datasource_test.dart`
 * (WeBuddhist-app 19a2d0e2a). Flutter's two stored-page tests (issue #1128)
 * run against [RecitationsRepository], which keys the stored list by the
 * remote's cache params here.
 */
class LibraryRecitationsRemoteTest {
    private fun libraryRoutes(): Map<String, (FakeLibraryApi.Request) -> FakeLibraryApi.Reply> = mapOf(
        "/v2/texts" to { r ->
            val offset = r.query["offset"]?.single()
            when {
                r.query["title"]?.single() == "zzz" -> ok(pageJson(emptyList(), limit = 20))
                offset == "3" -> ok(pageJson(listOf(textJson("NOED2", language = "en")), hasMore = true, offset = 3, limit = 20))
                offset == "20" -> ok(pageJson(listOf(textJson("T3", language = "en", editions = listOf("E3"))), offset = 20, limit = 20))
                else -> ok(
                    pageJson(
                        listOf(
                            textJson("T1", language = "en", editions = listOf("E1")),
                            textJson("T2", language = "en", editions = listOf("E2")),
                            textJson("NOED", language = "en"),
                        ),
                        hasMore = true,
                        limit = 20,
                    ),
                )
            }
        },
    )

    private fun book(id: String, name: String, count: Int) = MyRecitationCollection(id = id, name = name, imgUrl = "https://img.test/$id.webp", itemCount = count)

    /** 21 books over two pages. */
    private val books = FakeChantBooksRemote().apply {
        onList = { skip, _, _, _ ->
            if (skip == 0) {
                MyRecitationCollectionsPage(List(20) { book("c$it", "name $it", it) }, skip = 0, limit = 20, total = 21)
            } else {
                MyRecitationCollectionsPage(listOf(book("c20", "last", 3)), skip = 20, limit = 20, total = 21)
            }
        }
    }

    private val library = FakeLibraryApi(libraryRoutes())

    private fun TestScope.remote(api: FakeLibraryApi = library, tagId: String? = "TAG", traditionTagIds: List<String> = emptyList()) =
        LibraryRecitationsRemote(api.repository(this), books, tagId, traditionTagIds = { traditionTagIds })

    private fun RecitationsPage.ids() = recitations.map { it.textId }

    private fun FakeLibraryApi.textRequests() = requests.filter { it.path == "/v2/texts" }

    @Test
    fun `without a chants tag the list fails to load, not to build`() = runTest {
        val failure = runCatching { remote(tagId = null).fetchRecitationsPage(RecitationsQuery(language = "en")) }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals(0, library.count("/v2/texts"))
    }

    @Test
    fun `maps library texts to recitations keyed by edition id`() = runTest {
        val page = remote().fetchRecitationsPage(RecitationsQuery(language = "en", skip = 0, limit = 20))

        assertEquals(
            mapOf("language" to listOf("en"), "tag_id" to listOf("TAG"), "license" to listOf("cc0", "public"), "limit" to listOf("20"), "offset" to listOf("0")),
            library.textRequests().single().query,
        )
        // The list is one call: no per-chant preview fetches.
        assertEquals(listOf("/v2/texts"), library.requests.map { it.path })
        // NOED has no edition, so it is not listed.
        assertEquals(listOf("E1", "E2"), page.ids())
        assertEquals("Title T1", page.recitations.first().title)
        assertEquals("en", page.recitations.first().language)
        assertNull(page.recitations.first().firstSegment)
        assertTrue(page.collections.isEmpty())
        assertEquals(0, page.skip)
        // The dropped text still counts towards the library offset.
        assertEquals(3, page.nextSkip)
        assertTrue(page.hasMore)
    }

    @Test
    fun `a page of texts without editions still advances the offset`() = runTest {
        val page = remote().fetchRecitationsPage(RecitationsQuery(language = "en", skip = 3, limit = 20))

        assertTrue(page.recitations.isEmpty())
        assertEquals(4, page.nextSkip)
        assertTrue(page.hasMore)
    }

    @Test
    fun `the last page reports no more and includes collections`() = runTest {
        val page = remote().fetchRecitationsPage(RecitationsQuery(language = "en", skip = 20, limit = 20, includeCollections = true))

        assertEquals(listOf("E3"), page.ids())
        assertEquals(21, page.nextSkip)
        assertFalse(page.hasMore)
        assertEquals(21, page.collections.size)
        val last = page.collections.last()
        assertEquals("c20", last.collectionId)
        assertEquals("last", last.name)
        assertEquals(3, last.itemCount)
        assertEquals("https://img.test/c20.webp", last.imageUrl)
    }

    @Test
    fun `search passes the title filter and skips one-character queries`() = runTest {
        val remote = remote()

        val none = remote.fetchRecitationsPage(RecitationsQuery(language = "en", search = "zzz"))
        assertEquals(listOf("zzz"), library.textRequests().single().query["title"])
        assertTrue(none.recitations.isEmpty())
        assertFalse(none.hasMore)

        val short = remote.fetchRecitationsPage(RecitationsQuery(language = "en", search = "z"))
        assertEquals(1, library.textRequests().size)
        assertTrue(short.recitations.isEmpty())
    }

    @Test
    fun `chants still list when the collections request fails`() = runTest {
        books.onList = { _, _, _, _ -> throw ServerException("boom", 500) }

        val page = remote().fetchRecitationsPage(RecitationsQuery(language = "en", skip = 0, limit = 20, includeCollections = true))

        assertEquals(listOf("E1", "E2"), page.ids())
        assertTrue(page.collections.isEmpty())
    }

    @Test
    fun `a chant failure surfaces alone, collections errors handled`() = runTest {
        books.onList = { _, _, _, _ -> throw ServerException("boom", 500) }
        val down = FakeLibraryApi(mapOf("/v2/texts" to { _ -> ok(mapOf("detail" to "down"), code = 503) }))

        val failure = runCatching { remote(down).fetchRecitationsPage(RecitationsQuery(language = "en", includeCollections = true)) }.exceptionOrNull()

        assertTrue(failure is ServerException)
        assertEquals(503, (failure as ServerException).statusCode)
    }

    @Test
    fun `no tradition filter - only the chants tag, only the license cache param`() = runTest {
        val remote = remote()
        assertEquals(listOf("license-cc0-public"), remote.cacheKeyParams)

        remote.fetchRecitationsPage(RecitationsQuery(language = "en"))

        assertEquals(listOf("TAG"), library.textRequests().single().query["tag_id"])
        assertFalse("tag_id_match" in library.textRequests().single().query)
    }

    @Test
    fun `one tradition is a second tag_id - chants AND tradition`() = runTest {
        val remote = remote(traditionTagIds = listOf("TI"))
        assertEquals(listOf("license-cc0-public", "chants-and-TI"), remote.cacheKeyParams)

        val page = remote.fetchRecitationsPage(RecitationsQuery(language = "en", skip = 0, limit = 20))

        assertEquals(listOf("TAG", "TI"), library.textRequests().single().query["tag_id"])
        assertFalse("tag_id_match" in library.textRequests().single().query)
        assertEquals(listOf("E1", "E2"), page.ids())
        assertEquals(3, page.nextSkip)
    }

    @Test
    fun `several traditions are one OR group - chants AND (TI OR PA)`() = runTest {
        val remote = remote(traditionTagIds = listOf("TI", "PA", "TI"))
        assertEquals(listOf("license-cc0-public", "chants-and-TI-PA"), remote.cacheKeyParams)

        val page = remote.fetchRecitationsPage(RecitationsQuery(language = "en", skip = 0, limit = 20))

        // One request, filtered by the library; duplicates are dropped.
        val query = library.textRequests().single().query
        assertEquals(listOf("TAG", "TI,PA"), query["tag_id"])
        assertEquals(listOf("0"), query["offset"])
        assertEquals(listOf("20"), query["limit"])
        assertEquals(listOf("E1", "E2"), page.ids())
        assertEquals(3, page.nextSkip)
        assertTrue(page.hasMore)
    }

    @Test
    fun `the traditions are read on every call`() = runTest {
        var traditions = emptyList<String>()
        val remote = LibraryRecitationsRemote(library.repository(this), books, "TAG", traditionTagIds = { traditions })

        remote.fetchRecitationsPage(RecitationsQuery(language = "en"))
        traditions = listOf("TI")
        remote.fetchRecitationsPage(RecitationsQuery(language = "en"))

        assertEquals(listOf(listOf("TAG"), listOf("TAG", "TI")), library.textRequests().map { it.query["tag_id"] })
        assertEquals(listOf("license-cc0-public", "chants-and-TI"), remote.cacheKeyParams)
    }

    @Test
    fun `collections stop when the server ignores skip`() = runTest {
        books.onList = { _, _, _, _ -> MyRecitationCollectionsPage(listOf(book("c0", "only", 1)), skip = 0, limit = 20, total = 99) }

        val page = remote().fetchRecitationsPage(RecitationsQuery(language = "en", skip = 0, limit = 20, includeCollections = true))

        assertEquals(listOf("c0"), page.collections.map { it.collectionId })
        assertEquals(2, books.calls.count { it.startsWith("list") })
    }

    // Stored chant lists (Flutter issue #1128)

    private fun storedList(ids: List<String>) = JsonArray(ids.map { Recitation(textId = it, title = "Chant $it", language = "en").toJson() }).toString()

    @Test
    fun `a list stored before the license filter is never shown`() = runTest {
        val dao = FakeScreenCacheDao()
        // The key a list stored without the license filter would have.
        dao.put(ScreenCacheKey.public("recitations", "en"), storedList(listOf("COPYRIGHTED")))
        // Offline: every request fails, so only stored lists could show.
        val offline = FakeLibraryApi()
        val repository = RecitationsRepository(remote(offline), ScreenCacheStore(dao, backgroundScope))

        val result = repository.refreshRecitations("en")

        assertTrue(result is Outcome.Error)
        assertNull(repository.recitations("en").read())
    }

    @Test
    fun `a list stored with the license filter still shows offline`() = runTest {
        val dao = FakeScreenCacheDao()
        dao.put(ScreenCacheKey.public("recitations", "en", params = listOf("license-cc0-public")), storedList(listOf("FREE")))
        val repository = RecitationsRepository(remote(FakeLibraryApi()), ScreenCacheStore(dao, backgroundScope))

        assertEquals(listOf("FREE"), repository.recitations("en").read()?.map { it.textId })
    }
}
