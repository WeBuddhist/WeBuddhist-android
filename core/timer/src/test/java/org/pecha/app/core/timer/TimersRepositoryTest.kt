package org.pecha.app.core.timer

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ValidationFailure
import org.pecha.app.core.timer.FakeTimersRemote.Companion.page
import org.pecha.app.core.timer.FakeTimersRemote.Companion.timerJson

/**
 * Ported from Flutter `timers_repository_duplicate_test.dart`
 * (WeBuddhist-app d3a07e671), all 7 tests; plus the stored list, its
 * patching after a write, and the queue of finished sessions.
 */
class TimersRepositoryTest {
    private val dao = FakeScreenCacheDao()
    private val remote = FakeTimersRemote()
    private val pending = FakePendingTimerStopDao()
    private var userId: String? = "user-1"
    private val firstPage = ScreenCacheKey.user("preset_timers", "user-1", "all", params = listOf("0", "$TIMERS_PAGE_LIMIT"))

    private fun TestScope.repository() =
        TimersRepository(remote, ScreenCacheStore(dao, backgroundScope), pending, currentUserId = { userId }, nowMs = { 1_000 })

    private fun cache(vararg timers: kotlinx.serialization.json.JsonObject) = dao.put(firstPage, page(*timers).toString())

    private fun stored(): List<String> =
        Json.parseToJsonElement(dao.entries.getValue(firstPage)).jsonObject["timers"].toString().let { raw ->
            Regex("\"id\":\"([^\"]+)\"").findAll(raw).map { it.groupValues[1] }.toList()
        }

    private fun Outcome<*>.isDuplicate() = ((this as? Outcome.Error)?.failure as? ValidationFailure)?.code == TIMER_DUPLICATE_SETUP

    private val creates get() = remote.calls.count { it.startsWith("create") }
    private val updates get() = remote.calls.count { it.startsWith("update") }

    // Duplicate check

    @Test
    fun `create is blocked when duration, sound, and title match`() = runTest {
        cache(timerJson("a", ambientSoundId = "rain", description = "Morning"))

        val result = repository().createUserTimer("20 minutes", "Morning", 1_200_000, "rain")

        assertTrue(result.isDuplicate())
        assertEquals(0, creates)
    }

    @Test
    fun `create is allowed when only the title differs`() = runTest {
        cache(timerJson("a", ambientSoundId = "rain", description = "Morning"))

        val result = repository().createUserTimer("20 minutes", "Evening", 1_200_000, "rain")

        assertTrue(result is Outcome.Success)
        assertEquals(1, creates)
    }

    @Test
    fun `presets never count as duplicates`() = runTest {
        cache(timerJson("p", type = PRESET_TIMER_TYPE_PRESET))

        assertTrue(repository().createUserTimer("20 minutes", "", 1_200_000, null) is Outcome.Success)
    }

    @Test
    fun `an older duplicate can still be saved without changes`() = runTest {
        cache(timerJson("a"), timerJson("b"))

        val result = repository().updateUserTimer("a", "20 minutes", "", 1_200_000, null)

        assertTrue(result is Outcome.Success)
        assertEquals(1, updates)
    }

    @Test
    fun `an older duplicate can be renamed apart`() = runTest {
        cache(timerJson("a"), timerJson("b"))

        assertTrue(repository().updateUserTimer("a", "20 minutes", "Morning", 1_200_000, null) is Outcome.Success)
    }

    @Test
    fun `an edit into another timer's setup is blocked`() = runTest {
        cache(timerJson("a", description = "Morning"), timerJson("b", description = "Evening"))

        val result = repository().updateUserTimer("a", "20 minutes", "Evening", 1_200_000, null)

        assertTrue(result.isDuplicate())
        assertEquals(0, updates)
    }

    @Test
    fun `with no cached list the save goes through`() = runTest {
        assertTrue(repository().createUserTimer("20 minutes", "", 1_200_000, null) is Outcome.Success)
    }

    // The stored list

    @Test
    fun `timers are stored per account`() = runTest {
        remote.onTimers = { _, _ -> page(timerJson("a")) }

        val shown = repository().watchPresetTimers().first()

        assertEquals(listOf("a"), (shown as Outcome.Success).value.map { it.id })
        assertEquals(listOf("a"), stored())
        assertEquals(listOf("timers 0 100"), remote.calls)
    }

    @Test
    fun `signed out the timers are not read`() = runTest {
        userId = null
        val repository = repository()

        assertTrue((repository.watchPresetTimers().first() as Outcome.Error).failure is AuthenticationFailure)
        assertTrue((repository.createUserTimer("x", "", 1, null) as Outcome.Error).failure is AuthenticationFailure)
        assertTrue(remote.calls.isEmpty())
    }

    @Test
    fun `a created timer is added to the stored list even when the refetch fails`() = runTest {
        cache(timerJson("a"))
        remote.onTimers = { _, _ -> throw NetworkException("offline") }

        val created = repository().createUserTimer("5 minutes", "Evening", 300_000, null)

        assertEquals("new", (created as Outcome.Success).value.id)
        assertEquals(listOf("a", "new"), stored())
    }

    @Test
    fun `an edited timer keeps its place`() = runTest {
        cache(timerJson("a"), timerJson("b"), timerJson("c"))
        remote.onTimers = { _, _ -> throw NetworkException("offline") }

        repository().updateUserTimer("b", "5 minutes", "Evening", 300_000, null)

        assertEquals(listOf("a", "b", "c"), stored())
        assertTrue(dao.entries.getValue(firstPage).contains("Evening"))
    }

    @Test
    fun `a deleted timer leaves the stored list, and the server's list follows`() = runTest {
        cache(timerJson("a"), timerJson("b"))
        remote.onTimers = { _, _ -> page(timerJson("a")) }

        val result = repository().deleteUserTimer("b")

        assertEquals(Outcome.Success(Unit), result)
        assertEquals(listOf("a"), stored())
        assertEquals(listOf("delete b", "timers 0 100"), remote.calls)
    }

    @Test
    fun `a failed write changes nothing stored`() = runTest {
        cache(timerJson("a"))
        remote.onDelete = { throw NetworkException("offline") }

        assertTrue(repository().deleteUserTimer("a") is Outcome.Error)
        assertEquals(listOf("a"), stored())
        assertEquals(listOf("delete a"), remote.calls)
    }

    // Finished sessions

    @Test
    fun `a finished session is sent and leaves the queue`() = runTest {
        val result = repository().stopUserTimer("t1", 600_000)

        assertEquals(Outcome.Success(Unit), result)
        assertEquals(listOf("stop t1 600000"), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `offline a session stays queued, and is sent first next time`() = runTest {
        remote.onStop = { _, _ -> throw NetworkException("offline") }
        val repository = repository()

        assertEquals(Outcome.Success(Unit), repository.stopUserTimer("t1", 60_000)) // not the caller's failure
        assertEquals(listOf(PendingTimerStopRow(1, "user-1", "t1", 60_000, 1_000)), pending.rows)

        remote.onStop = { _, _ -> }
        repository.stopUserTimer("t2", 120_000)

        assertEquals(listOf("stop t1 60000", "stop t1 60000", "stop t2 120000"), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `a failure stops the flush, keeping the order`() = runTest {
        pending.insert(PendingTimerStopRow(userId = "user-1", timerId = "t1", durationMs = 1, createdAtMs = 1))
        pending.insert(PendingTimerStopRow(userId = "user-1", timerId = "t2", durationMs = 2, createdAtMs = 2))
        remote.onStop = { id, _ -> if (id == "t1") throw NetworkException("offline") }

        repository().flushPendingTimerStops()

        assertEquals(listOf("stop t1 1"), remote.calls)
        assertEquals(listOf("t1", "t2"), pending.rows.map { it.timerId })
    }

    @Test
    fun `a session for a gone timer is dropped`() = runTest {
        pending.insert(PendingTimerStopRow(userId = "user-1", timerId = "gone", durationMs = 1, createdAtMs = 1))
        pending.insert(PendingTimerStopRow(userId = "user-1", timerId = "t2", durationMs = 2, createdAtMs = 2))
        remote.onStop = { id, _ -> if (id == "gone") throw NotFoundException("gone") }

        repository().flushPendingTimerStops()

        assertEquals(listOf("stop gone 1", "stop t2 2"), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `only the current account's sessions are sent`() = runTest {
        pending.insert(PendingTimerStopRow(userId = "user-2", timerId = "other", durationMs = 1, createdAtMs = 1))

        repository().flushPendingTimerStops()

        assertTrue(remote.calls.isEmpty())
        assertEquals(1, pending.rows.size)
        userId = null
        assertNull(repository().presetTimers())
    }
}
