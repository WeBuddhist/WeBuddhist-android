package org.pecha.app.core.share

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Flutter `share_counts_provider_test`. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShareCountsTest {
    /** Each call waits until the test answers it. */
    private class FakeService : ShareCountService {
        val fetches = mutableListOf<CompletableDeferred<Int?>>()
        val tracks = mutableListOf<CompletableDeferred<Int?>>()

        override suspend fun fetchCount(surface: ShareSurface, contentId: String): Int? =
            CompletableDeferred<Int?>().also { fetches += it }.await()

        override suspend fun trackShare(surface: ShareSurface, contentId: String, format: String?, channel: String?): Int? =
            CompletableDeferred<Int?>().also { tracks += it }.await()
    }

    private val service = FakeService()
    private lateinit var scope: CoroutineScope
    private lateinit var counts: ShareCounts

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        // Unconfined: like Dart, a launched job runs at once up to its first wait.
        scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())
        counts = ShareCounts(service, scope)
        body()
        scope.cancel()
    }

    private fun shown(): Int? = counts.counts.value[ShareCounts.Key(ShareSurface.Post, "p")]

    private fun share(base: Int? = null) = counts.recordShare(ShareSurface.Post, "p", base = base)

    private fun load() = counts.load(ShareSurface.Post, "p")

    private fun observe(count: Int) = counts.observe(ShareSurface.Post, listOf("p" to count))

    @Test
    fun `a share shows at once, then takes the server count`() = test {
        val done = share(base = 3)
        assertEquals(4, shown())
        service.tracks.single().complete(9)
        done.join()
        assertEquals(9, shown())
    }

    @Test
    fun `an uncounted repeat goes back down`() = test {
        val done = share(base = 3)
        service.tracks.single().complete(3)
        done.join()
        assertEquals(3, shown())
    }

    @Test
    fun `a failed share is undone and the count read again`() = test {
        val done = share(base = 3)
        service.tracks.single().complete(null)
        runCurrent()
        assertEquals(3, shown())
        service.fetches.single().complete(null)
        done.join()
        assertEquals(3, shown())
    }

    @Test
    fun `a share before the count is known shows no made-up number`() = test {
        val loading = load()
        val done = share()
        assertNull(shown())
        service.tracks.single().complete(8)
        done.join()
        assertEquals(8, shown())
        service.fetches.single().complete(7)
        loading.join()
        assertEquals(8, shown())
    }

    @Test
    fun `a read that started before a share is ignored`() = test {
        val loading = load()
        val done = share(base = 2)
        service.fetches.single().complete(50)
        loading.join()
        assertEquals(3, shown())
        service.tracks.single().complete(3)
        done.join()
        assertEquals(3, shown())
    }

    @Test
    fun `overlapping shares that both fail leave nothing behind`() = test {
        val first = share(base = 2)
        val second = share(base = 2)
        assertEquals(4, shown())
        service.tracks.single().complete(null)
        runCurrent()
        service.tracks.last().complete(null)
        runCurrent()
        service.fetches.forEach { it.complete(null) }
        joinAll(first, second)
        assertEquals(2, shown())
    }

    @Test
    fun `shares of one item go out one at a time`() = test {
        val seen = mutableListOf<Int?>()
        val watcher = scope.launch { counts.counts.collect { seen += it[ShareCounts.Key(ShareSurface.Post, "p")] } }
        seen.clear() // the value it starts with, as Flutter's fireImmediately: false
        val first = share(base = 3)
        // A refreshed base that already includes the first share.
        val second = share(base = 4)
        assertEquals(1, service.tracks.size)
        service.tracks[0].complete(4)
        runCurrent()
        assertEquals(2, service.tracks.size)
        service.tracks[1].complete(5)
        joinAll(first, second)
        assertEquals(listOf(4, 5), seen)
        watcher.cancel()
    }

    @Test
    fun `a share of another item does not wait`() = test {
        share(base = 1)
        counts.recordShare(ShareSurface.Post, "other", base = 1)
        assertEquals(2, service.tracks.size)
    }

    @Test
    fun `reads in flight are shared, until a share begins`() = test {
        val loads = mutableListOf(load(), load())
        assertEquals(1, service.fetches.size)
        share(base = 1)
        loads += load()
        assertEquals(2, service.fetches.size)
        service.fetches.forEach { it.complete(1) }
        loads.joinAll()
        load()
        assertEquals(3, service.fetches.size)
    }

    @Test
    fun `a fetched count is shared and never lowers a newer one`() = test {
        observe(7)
        assertEquals(7, shown())
        observe(3)
        assertEquals(7, shown())
        observe(0)
        assertEquals(7, shown())
    }

    @Test
    fun `a fetched count is not added to a pending share`() = test {
        val done = share(base = 3)
        // May already include the share in flight.
        observe(4)
        assertEquals(4, shown())
        service.tracks.single().complete(4)
        done.join()
        assertEquals(4, shown())
        observe(9)
        assertEquals(9, shown())
    }

    @Test
    fun `a count fetched during a failed share is kept`() = test {
        val first = share(base = 3)
        val second = share()
        observe(9)
        observe(8)
        service.tracks[0].complete(null)
        runCurrent()
        // The second share is still pending.
        assertEquals(4, shown())
        service.tracks[1].complete(null)
        runCurrent()
        assertEquals(9, shown())
        service.fetches.forEach { it.complete(null) }
        joinAll(first, second)
        assertEquals(9, shown())
    }

    @Test
    fun `one list updates every item in a single change`() = test {
        val before = counts.counts.value
        counts.observe(ShareSurface.Post, listOf("p" to 1, "q" to 2, "r" to 0))
        val after = counts.counts.value
        assertEquals(2, after.size)
        counts.observe(ShareSurface.Post, listOf("p" to 1, "q" to 2))
        assert(before !== after && counts.counts.value === after)
    }

    @Test
    fun `a reply after the store is gone is dropped`() = test {
        val done = share(base = 1)
        scope.cancel()
        service.tracks.single().complete(2)
        done.join()
        assertEquals(2, shown())
    }

    @Test
    fun `the count drawn is the larger of the item's own and the one known`() {
        assertNull(ShareCounts.shownCount(null, 0))
        assertEquals(3, ShareCounts.shownCount(null, 3))
        assertEquals(5, ShareCounts.shownCount(5, 3))
    }
}
