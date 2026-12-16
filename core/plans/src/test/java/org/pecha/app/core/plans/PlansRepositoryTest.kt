package org.pecha.app.core.plans

import java.time.Instant
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.Outcome

/**
 * Ported from Flutter `day_locked_refusal_test.dart` (preview days) and
 * `plan_day_lock_storage_test.dart` (WeBuddhist-app d3a07e671), plus the
 * catalogue's stored copies.
 */
class PlansRepositoryTest {
    private val remote = FakePlansRemote()
    private val dao = FakeScreenCacheDao()

    private fun TestScope.repository() = PlansRepository(remote, ScreenCacheStore(dao, backgroundScope))

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val expectedLock = DayLock(DayLockMode.LOCKED_UNTIL, Instant.parse("2026-12-08T05:00:00Z"))
    private val dayLocked = AuthorizationException(
        "Forbidden",
        DAY_LOCKED,
        json("""{"error":"Forbidden","code":"DAY_LOCKED","lock_mode":"LOCKED_UNTIL","unlocks_at":"2026-12-08T05:00:00Z"}"""),
    )

    private val dayKey = ScreenCacheKey.public("plan_day", "all", params = listOf("p1", "4"))
    private val daysKey = ScreenCacheKey.public("plan_days", "all", params = listOf("p1"))

    private fun Outcome<*>.lock() = (this as? Outcome.Error)?.failure?.dayLock

    // Locked days

    @Test
    fun `a stored day is followed by its lock, and dropped`() = runTest {
        dao.put(dayKey, """{"id":"d4","day_number":4,"tasks":[]}""")
        remote.onPlanDay = { _, _ -> throw dayLocked }

        val results = repository().watchPlanDay("p1", 4).toList()

        assertEquals(2, results.size)
        assertTrue(results.first() is Outcome.Success)
        assertEquals(expectedLock, results.last().lock())
        assertNull(dao.entries[dayKey])
    }

    @Test
    fun `a later write does not undo the lock`() = runTest {
        remote.onPlanDay = { _, _ ->
            // A days list storing the day again while the refusal lands.
            dao.put(dayKey, """{"id":"d4","day_number":4,"tasks":[]}""")
            throw dayLocked
        }

        val results = repository().watchPlanDay("p1", 4).toList()

        assertEquals(1, results.size)
        assertEquals(expectedLock, results.single().lock())
    }

    @Test
    fun `refreshing a locked day returns its lock and drops the stored copy`() = runTest {
        dao.put(dayKey, """{"id":"d4","day_number":4}""")
        remote.onPlanDay = { _, _ -> throw dayLocked }

        assertEquals(expectedLock, repository().refreshPlanDay("p1", 4).lock())
        assertNull(dao.entries[dayKey])
    }

    @Test
    fun `a fetched day's lock replaces the stored list's`() = runTest {
        dao.put(daysKey, """{"days":[{"id":"d1","day_number":1,"lock_mode":"LOCKED"},{"id":"d2","day_number":2,"title":"Two","lock_mode":"LOCKED"}]}""")
        val repository = repository()

        remote.onPlanDay = { _, _ -> json("""{"id":"d2","day_number":2,"lock_mode":"OPEN"}""") }
        repository.refreshPlanDay("p1", 2)
        var days = repository.planDays("p1").read()!!
        assertEquals(listOf(DayLockMode.LOCKED, DayLockMode.OPEN), days.map { it.lock.mode })
        assertEquals("Two", days[1].title)

        remote.onPlanDay = { _, _ -> json("""{"id":"d2","day_number":2}""") }
        repository.refreshPlanDay("p1", 2)
        days = repository.planDays("p1").read()!!
        assertEquals(DayLock.NONE, days[1].lock)
    }

    @Test
    fun `a fetched day's lock does nothing without a stored list`() = runTest {
        repository().saveDayLock("p1", 2, DayLock.NONE)

        assertNull(dao.entries[daysKey])
    }

    // Stored copies

    @Test
    fun `a page of plans also stores each plan`() = runTest {
        remote.onPlans = { json("""{"plans":[{"id":"p1","title":"Lojong"},{"title":"no id"}],"total":2,"skip":0,"limit":20}""") }
        val repository = repository()

        val plans = (repository.refreshPlans(PlansQuery("en", tag = "mind")) as Outcome.Success).value

        assertEquals(listOf("p1"), plans.map { it.id })
        assertEquals("Lojong", repository.plan("p1").read()?.title)
        assertTrue(dao.entries.containsKey(ScreenCacheKey.public("plans", "en", params = listOf("0", "20", "mind", ""))))
    }

    @Test
    fun `a plan's days also store each day`() = runTest {
        remote.onPlanDays = { json("""{"days":[{"id":"d1","day_number":1,"title":"One"},{"id":"d2","day_number":2}]}""") }
        val repository = repository()

        repository.refreshPlanDays("p1")

        assertEquals("One", repository.planDay("p1", 1).read()?.title)
        assertEquals(2, repository.planDay("p1", 2).read()?.dayNumber)
    }

    @Test
    fun `an open day shows stored first, then the server's`() = runTest {
        dao.put(dayKey, """{"id":"d4","day_number":4,"title":"Old"}""")
        remote.onPlanDay = { _, _ -> json("""{"id":"d4","day_number":4,"title":"New"}""") }

        val repository = repository()
        val results = repository.watchPlanDay("p1", 4).take(2).toList()

        assertEquals(listOf("Old", "New"), results.map { (it as Outcome.Success).value.title })
    }
}
