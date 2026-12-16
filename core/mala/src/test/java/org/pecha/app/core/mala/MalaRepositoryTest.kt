package org.pecha.app.core.mala

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.Outcome

/**
 * Ported from Flutter `mala_catalogue_cache_test.dart` (WeBuddhist-app
 * d3a07e671), 6 of its 10 tests; plus the seed and the counts. Not ported:
 * the three tests of the older shared catalogue caches (v1, v2), which the
 * Hive move-over does not bring here, and clearing on sign-out, which the
 * screen cache does for every account-scoped copy.
 */
class MalaRepositoryTest {
    private val dao = FakeScreenCacheDao()
    private val remote = FakeMalaRemote()
    private val countDao = FakeMalaCountDao()
    private val counts = MalaCountStore(countDao, FakeGroupMalaCountDao())
    private var userId: String? = "u1"

    private fun TestScope.repository() = MalaRepository(remote, ScreenCacheStore(dao, backgroundScope), counts, currentUserId = { userId })

    private fun preset(id: String, lastUsedAt: String? = null) =
        """{"id":"$id","mantra":{"id":"m-$id"},"last_used_at":${lastUsedAt?.let { "\"$it\"" } ?: "null"}}"""

    private fun page(vararg rows: String): JsonObject = Json.parseToJsonElement("""{"accumulators":[${rows.joinToString(",")}],"total":${rows.size}}""").jsonObject

    private fun offline(): Nothing = throw NetworkException("offline")

    private val presets get() = remote.calls.count { it.startsWith("presets") }

    private fun stored(user: String, language: String) = dao.entries[ScreenCacheKey.user("mala_catalogue", user, language)]

    // The catalogue

    @Test
    fun `offline with no cache at all still fails`() = runTest {
        remote.onPresets = { _, _ -> offline() }

        val result = repository().watchCatalogue("en").first()

        assertTrue((result as Outcome.Error).failure is NetworkFailure)
    }

    @Test
    fun `an online load stores the catalogue for the account and language`() = runTest {
        remote.onPresets = { _, _ -> page(preset("new")) }

        val result = repository().watchCatalogue("en").first()

        assertEquals(listOf("new"), (result as Outcome.Success).value.presets.map { it.presetId })
        assertNotNull(stored("u1", "en"))
    }

    @Test
    fun `the stored catalogue shows first, then the server's`() = runTest {
        remote.onPresets = { _, _ -> page(preset("old")) }
        val repository = repository()
        repository.refreshCatalogue("en")
        remote.onPresets = { _, _ -> page(preset("new")) }

        val shown = repository.watchCatalogue("en").take(2).toList()

        assertEquals(listOf(listOf("old"), listOf("new")), shown.map { (it as Outcome.Success).value.presets.map { p -> p.presetId } })
    }

    @Test
    fun `one account never reads another's cached usage`() = runTest {
        remote.onPresets = { _, _ -> page(preset("a", lastUsedAt = "2026-11-18T07:42:10+00:00")) }
        val repository = repository()
        repository.refreshCatalogue("en")

        userId = "u2"
        remote.onPresets = { _, _ -> offline() }

        assertNull(stored("u2", "en"))
        assertTrue(repository.watchCatalogue("en").first() is Outcome.Error) // offline, and u1's is not u2's
    }

    @Test
    fun `without an account or with a search, nothing is cached`() = runTest {
        remote.onPresets = { _, _ -> page(preset("a")) }
        val repository = repository()

        userId = null
        assertTrue(repository.watchCatalogue("en").first() is Outcome.Success)
        userId = "u1"
        assertTrue(repository.presets("en", search = "tara") is Outcome.Success)

        assertTrue(dao.entries.keys.none { "mala_catalogue" in it })
        assertEquals(listOf("presets en null false false", "presets en tara false false"), remote.calls)
    }

    @Test
    fun `refresh stores fresh usage and joins a running one`() = runTest {
        val gate = CompletableDeferred<Unit>()
        remote.onPresets = { _, _ -> gate.await(); page(preset("a", lastUsedAt = "2026-11-20T07:00:00+00:00")) }
        val repository = repository()

        val first = async { repository.refreshCatalogue("en") }
        val second = async { repository.refreshCatalogue("en") }
        runCurrent()
        gate.complete(Unit)
        first.await()
        second.await()

        assertEquals(1, presets)
        val stored = repository.catalogue("en")!!.read()!!
        assertEquals(java.time.Instant.parse("2026-11-20T07:00:00Z"), stored.presets.single().lastUsedAt)

        remote.onPresets = { _, _ -> offline() }
        assertTrue(repository.refreshCatalogue("en") is Outcome.Error)
        assertEquals(2, presets) // a finished refresh is not reused
        assertNotNull(repository.catalogue("en")!!.read()) // and a failed one keeps the stored copy
    }

    @Test
    fun `a first load and a refresh at once download it once`() = runTest {
        val gate = CompletableDeferred<Unit>()
        remote.onPresets = { _, _ -> gate.await(); page(preset("a")) }
        val repository = repository()

        val load = async { repository.watchCatalogue("en").first() }
        val refresh = async { repository.refreshCatalogue("en") }
        runCurrent()
        gate.complete(Unit)

        assertEquals(listOf("a"), (load.await() as Outcome.Success).value.presets.map { it.presetId })
        assertTrue(refresh.await() is Outcome.Success)
        assertEquals(1, presets)
    }

    @Test
    fun `a shared first load still reports being offline`() = runTest {
        val gate = CompletableDeferred<Unit>()
        remote.onPresets = { _, _ -> gate.await(); offline() }
        val repository = repository()

        // The refresh starts first; the load joins it.
        val refresh = async { repository.refreshCatalogue("en") }
        val load = async { repository.watchCatalogue("en").first() }
        runCurrent()
        gate.complete(Unit)

        assertTrue(refresh.await() is Outcome.Error)
        assertTrue(load.await() is Outcome.Error)
        assertEquals(1, presets)
    }

    @Test
    fun `joined space accumulations are stored per preset and language`() = runTest {
        remote.onGroups = { Json.parseToJsonElement("""{"groups":[{"group_accumulator_id":"ga","group_id":"g"}]}""").jsonObject }

        val groups = repository().refreshJoinedAccumulatorGroups("p1", "bo")

        assertEquals(listOf("ga"), (groups as Outcome.Success).value.map { it.groupAccumulatorId })
        assertEquals(listOf("groups p1 true bo"), remote.calls)
        assertNotNull(dao.entries[ScreenCacheKey.user("joined_accumulator_groups", "u1", "bo", params = listOf("p1"))])
    }

    // The user's counts

    @Test
    fun `no accumulator yet reads as zero`() = runTest {
        assertEquals(Outcome.Success(MalaCount(total = 0)), repository().detail("p1"))
    }

    @Test
    fun `seed adopts the server's larger count while an accumulator is active`() = runTest {
        countDao.upsert(MalaCountRow("u1", "p1", total = 30, syncedTotal = 20, accumulatorId = "acc-1"))
        remote.onDetail = { Json.parseToJsonElement("""{"accumulator_id":"acc-1","current_count":100,"total_counted":400,"mala_image_url":"bead"}""").jsonObject }

        val seeded = (repository().seed("p1") as Outcome.Success).value

        assertEquals(MalaCountRow("u1", "p1", total = 100, syncedTotal = 100, totalCounted = 400, accumulatorId = "acc-1", beadImageUrl = "bead"), seeded.count)
        assertNull(seeded.failure)
    }

    @Test
    fun `seed keeps offline taps ahead of the server unsent`() = runTest {
        countDao.upsert(MalaCountRow("u1", "p1", total = 30, syncedTotal = 20, accumulatorId = "acc-1"))
        remote.onDetail = { Json.parseToJsonElement("""{"accumulator_id":"acc-1","current_count":20}""").jsonObject }

        val seeded = (repository().seed("p1") as Outcome.Success).value.count

        assertEquals(30, seeded.total)
        assertEquals(20, seeded.syncedTotal)
        assertTrue(seeded.isDirty)
    }

    @Test
    fun `seed without a server accumulator ignores its stale count`() = runTest {
        countDao.upsert(MalaCountRow("u1", "p1", total = 4))
        remote.onDetail = { Json.parseToJsonElement("""{"accumulator_id":null,"current_count":250,"total_counted":900}""").jsonObject }

        val seeded = (repository().seed("p1") as Outcome.Success).value.count

        assertEquals(4, seeded.total) // a reset elsewhere does not bring the old tally back
        assertEquals(0, seeded.syncedTotal)
        assertEquals(900, seeded.totalCounted)
    }

    @Test
    fun `seed offline shows the stored count and says why`() = runTest {
        countDao.upsert(MalaCountRow("u1", "p1", total = 7, beadImageUrl = "old"))
        remote.onDetail = { offline() }

        val seeded = (repository().seed("p1", beadImageUrl = "catalogue") as Outcome.Success).value

        assertEquals(7, seeded.count.total)
        assertEquals("old", seeded.count.beadImageUrl)
        assertTrue(seeded.failure is NetworkFailure)
    }

    @Test
    fun `seed keeps the catalogue's bead when there is none yet`() = runTest {
        val seeded = (repository().seed("p1", beadImageUrl = "catalogue") as Outcome.Success).value

        assertEquals("catalogue", seeded.count.beadImageUrl)
    }

    @Test
    fun `signed out nothing is counted or seeded`() = runTest {
        userId = null
        val repository = repository()

        assertNull(repository.count("p1"))
        assertTrue((repository.seed("p1") as Outcome.Error).failure is AuthenticationFailure)
        assertTrue(countDao.rows.value.isEmpty())
        assertTrue(remote.calls.isEmpty())
    }

    @Test
    fun `counting adds to the stored total and shows it`() = runTest {
        val repository = repository()

        repository.count("p1")
        repository.count("p1", beads = 108)
        repository.count("p1", beads = 0)

        assertEquals(109, repository.observeCount("p1").first().total)
        assertTrue(remote.calls.isEmpty()) // sending is the engine's
    }

    @Test
    fun `pruning keeps unsent counts`() = runTest {
        countDao.upsert(MalaCountRow("u1", "sent", total = 5, syncedTotal = 5))
        countDao.upsert(MalaCountRow("u1", "unsent", total = 6, syncedTotal = 5))
        countDao.upsert(MalaCountRow("u2", "other", total = 5, syncedTotal = 5))

        repository().pruneSynced()

        assertEquals(setOf("u1" to "unsent", "u2" to "other"), countDao.rows.value.keys)
    }
}
