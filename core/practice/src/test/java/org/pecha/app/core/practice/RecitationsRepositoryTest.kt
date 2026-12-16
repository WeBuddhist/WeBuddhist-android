package org.pecha.app.core.practice

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.Outcome

/** Ported from Flutter `recitations_repository_test.dart` (WeBuddhist-app d3a07e671), plus Android cases. */
class RecitationsRepositoryTest {
    private val remote = FakeRecitationsRemote()
    private val dao = FakeScreenCacheDao()
    private val key = ScreenCacheKey.public("recitations", "en")

    private fun TestScope.repository() = RecitationsRepository(remote, ScreenCacheStore(dao, backgroundScope))

    private fun chant(id: String, title: String) = Recitation(textId = id, title = title, language = "en")

    private fun serve(vararg chants: Recitation) {
        remote.onFetch = { RecitationsPage(chants.toList(), limit = 20) }
    }

    private fun Outcome<List<Recitation>>.titles() = (this as? Outcome.Success)?.value?.map { it.title }.orEmpty()

    @Test
    fun `watch shows the stored list, then the changed server list`() = runTest {
        dao.put(key, """[{"text_id":"1","title":"Old","language":"en"}]""")
        serve(chant("1", "Old"), chant("2", "New"))

        val seen = repository().watchRecitations("en").take(2).toList()

        assertEquals(listOf(listOf("Old"), listOf("Old", "New")), seen.map { it.titles() })
        assertTrue(remote.queries.single().noCache)
        assertEquals("en", remote.queries.single().language)
    }

    @Test
    fun `refresh writes the store and an open stream picks it up`() = runTest {
        serve(chant("1", "A"))
        val repository = repository()
        val seen = mutableListOf<Outcome<List<Recitation>>>()
        backgroundScope.launch { repository.watchRecitations("en").collect { seen += it } }
        runCurrent()

        serve(chant("1", "A"), chant("2", "B"))
        val result = repository.refreshRecitations("en")
        runCurrent()

        assertEquals(listOf("A", "B"), result.titles())
        assertEquals(listOf("A", "B"), seen.last().titles())
    }

    @Test
    fun `a first load with no network is a network failure`() = runTest {
        remote.onFetch = { throw NetworkException("offline") }

        val first = repository().watchRecitations("en").first()

        assertTrue((first as Outcome.Error).failure is NetworkFailure)
    }

    @Test
    fun `search is network only and keeps the query`() = runTest {
        serve(chant("1", "Tara"))

        val result = repository().getRecitations("en", searchQuery = "Ta")

        assertEquals(listOf("Tara"), result.titles())
        assertEquals("Ta", remote.queries.single().search)
        assertFalse(remote.queries.single().noCache)
        assertTrue(dao.entries.isEmpty())
    }

    @Test
    fun `the remote's filters are part of the stored key`() = runTest {
        remote.cacheKeyParams = listOf("chants-and-t1")
        serve(chant("1", "A"))

        repository().refreshRecitations("en")

        assertEquals(setOf(ScreenCacheKey.public("recitations", "en", params = listOf("chants-and-t1"))), dao.entries.keys)
    }

    @Test
    fun `a chant without a text id is dropped, not a crash`() {
        val page = RecitationsPage.fromJson(
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"recitations":[{"title":"No id"},{"text_id":"t1","title":"Tara","display_order":2}],"skip":0,"total":5}""",
            ) as kotlinx.serialization.json.JsonObject,
        )

        assertEquals(listOf("t1"), page.recitations.map { it.textId })
        assertEquals(2, page.recitations.single().displayOrder)
        assertTrue(page.hasMore)
    }

    @Test
    fun `a recitation survives the stored form`() {
        val chant = Recitation("t1", "Tara", "https://img", RecitationFirstSegment("s1", "om"), "bo", 3)

        assertEquals(chant, Recitation.fromJson(chant.toJson()))
    }
}
