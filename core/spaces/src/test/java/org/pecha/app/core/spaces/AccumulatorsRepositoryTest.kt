package org.pecha.app.core.spaces

import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.AuthorizationFailure
import org.pecha.app.core.error.Outcome

/** Flutter has no repository test for accumulators; these check what `GroupAccumulatorRepositoryImpl` does. */
class AccumulatorsRepositoryTest {
    private val remote = FakeAccumulatorsRemote()
    private val dao = FakeScreenCacheDao()

    private fun TestScope.repository() = AccumulatorsRepository(remote, ScreenCacheStore(dao, backgroundScope), currentUserId = { "u1" })

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    @Test fun `the detail shows the stored copy, then the network's, with the total only it sends`() = runTest {
        dao.put("v1:u:u1:en:group_accumulator:a1", """{"id":"a1","target_count":100,"total_count":10}""")
        remote.onDetail = { json("""{"id":"a1","target_count":100,"total_count":20,"total_today_count":3}""") }
        val seen = repository().watchDetail("a1", "en").take(2).toList().map { it.value() }
        assertEquals(listOf(10, 20), seen.map { it.accumulator.totalCount })
        assertEquals(3, seen.last().totalTodayCount)
        assertEquals(20, seen.last().accumulator.progressPercent)
    }

    @Test fun `each ranking has its own first page, later pages are not stored`() = runTest {
        remote.onMembers = { _, skip, sort -> json("""{"members":[{"user_id":"${sort.name}-$skip"}],"member_count":30,"total":30}""") }
        val repository = repository()
        repository.members("a1", skip = 0, limit = 20, sortBy = GroupAccumulatorMemberSort.TODAY)
        repository.members("a1", skip = 0, limit = 20, sortBy = GroupAccumulatorMemberSort.TOTAL)
        repository.members("a1", skip = 20, limit = 20, sortBy = GroupAccumulatorMemberSort.TOTAL)
        assertEquals("TODAY-0", repository.readStoredMembers("a1", GroupAccumulatorMemberSort.TODAY)?.members?.single()?.userId)
        assertEquals("TOTAL-0", repository.readStoredMembers("a1", GroupAccumulatorMemberSort.TOTAL)?.members?.single()?.userId)
        assertEquals(
            setOf("v1:u:u1::group_accumulator_members:a1:today", "v1:u:u1::group_accumulator_members:a1:total"),
            dao.entries.keys,
        )
    }

    @Test fun `the list's first page is stored per space and language`() = runTest {
        remote.onList = { _, _ -> json("""{"accumulators":[{"id":"a1"}],"total":1}""") }
        val repository = repository()
        assertEquals("a1", repository.listFirstPage("g1", "bo", 20).refresh().value().accumulators.single().id)
        assertTrue(dao.entries.containsKey("v1:u:u1:bo:group_accumulators:g1"))
        // Later pages, and the paged list's own reads, go to the network.
        repository.list("g1", "bo", skip = 20, limit = 20)
        assertEquals(listOf("list g1 0 20 bo", "list g1 20 20 bo"), remote.calls)
        assertNull(repository.readStoredMembers("a1", GroupAccumulatorMemberSort.TODAY))
    }

    @Test fun `joining and ending answer as outcomes`() = runTest {
        remote.onDelete = { throw AuthorizationException("Forbidden") }
        val repository = repository()
        assertTrue(repository.join("a1") is Outcome.Success)
        assertTrue((repository.delete("a1") as Outcome.Error).failure is AuthorizationFailure)
        assertEquals(listOf("join a1", "delete a1"), remote.calls)
    }
}
