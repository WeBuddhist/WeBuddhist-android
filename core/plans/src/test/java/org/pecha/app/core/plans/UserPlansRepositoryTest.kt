package org.pecha.app.core.plans

import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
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
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.NotFoundFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ValidationException

/**
 * Ported from Flutter `day_locked_refusal_test.dart` (enrolled days)
 * (WeBuddhist-app d3a07e671), plus the pending action queue, which Flutter
 * does not test, and the stored copies.
 */
class UserPlansRepositoryTest {
    private val remote = FakeUserPlansRemote()
    private val plansRemote = FakePlansRemote()
    private val dao = FakeScreenCacheDao()
    private val pending = FakePendingPlanActionDao()
    private var userId: String? = "user-1"

    private fun TestScope.repository(): UserPlansRepository {
        val store = ScreenCacheStore(dao, backgroundScope)
        return UserPlansRepository(remote, store, pending, PlansRepository(plansRemote, store), currentUserId = { userId }, nowMs = { 1_000 })
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    private fun Outcome<*>.failure() = (this as Outcome.Error).failure

    private val expectedLock = DayLock(DayLockMode.LOCKED_UNTIL, Instant.parse("2026-12-08T05:00:00Z"))
    private val dayLocked = AuthorizationException(
        "Forbidden",
        DAY_LOCKED,
        json("""{"code":"DAY_LOCKED","lock_mode":"LOCKED_UNTIL","unlocks_at":"2026-12-08T05:00:00Z"}"""),
    )
    private val dayKey = ScreenCacheKey.user("user_plan_day", "user-1", "all", params = listOf("p1", "4"))

    // Locked days

    @Test
    fun `a stored day is followed by its lock, and dropped`() = runTest {
        dao.put(dayKey, """{"id":"d4","day_number":4,"tasks":[],"is_completed":false}""")
        remote.onDay = { _, _ -> throw dayLocked }

        val results = repository().watchDay("p1", 4).toList()

        assertEquals(2, results.size)
        assertTrue(results.first() is Outcome.Success)
        assertEquals(expectedLock, results.last().failure().dayLock)
        assertNull(dao.entries[dayKey])
    }

    @Test
    fun `refreshing a locked day returns its lock and drops the stored copy`() = runTest {
        dao.put(dayKey, """{"id":"d4","day_number":4}""")
        remote.onDay = { _, _ -> throw dayLocked }

        assertEquals(expectedLock, repository().refreshDay("p1", 4).failure().dayLock)
        assertNull(dao.entries[dayKey])
    }

    @Test
    fun `a fetched day's lock is written into the catalogue's days list`() = runTest {
        val daysKey = ScreenCacheKey.public("plan_days", "all", params = listOf("p1"))
        dao.put(daysKey, """{"days":[{"id":"d4","day_number":4,"lock_mode":"LOCKED"}]}""")
        remote.onDay = { _, _ -> json("""{"id":"d4","day_number":4,"lock_mode":"OPEN"}""") }

        repository().refreshDay("p1", 4)

        assertTrue(dao.entries.getValue(daysKey).contains("\"OPEN\""))
    }

    // Signed out

    @Test
    fun `signed out, nothing is read, sent or queued`() = runTest {
        userId = null
        val repository = repository()

        assertTrue(repository.watchUserPlans("en").first().failure() is AuthenticationFailure)
        assertTrue(repository.refreshDay("p1", 1).failure() is AuthenticationFailure)
        assertTrue(repository.completeTask("t1").failure() is AuthenticationFailure)
        assertEquals(emptyList<String>(), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    // Actions and the queue

    @Test
    fun `a sent action leaves the queue`() = runTest {
        assertEquals(Outcome.Success(Unit), repository().completeSubTask("s1"))

        assertEquals(listOf("completeSubTask s1"), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `a failed action stays queued`() = runTest {
        remote.onAction = { _, _ -> throw NetworkException("offline") }

        val result = repository().completeTask("t1")

        assertTrue(result.failure() is NetworkFailure)
        assertEquals(listOf(PendingPlanActionRow(1, "user-1", "completeTask", "t1", 1_000)), pending.rows)
    }

    @Test
    fun `queued actions are sent in order before the user's plans are fetched`() = runTest {
        remote.onAction = { _, _ -> throw NetworkException("offline") }
        val repository = repository()
        repository.subscribeToPlan("p1")
        repository.completeTask("t1")
        repository.deleteTask("t2")
        remote.calls.clear()
        remote.onAction = { _, _ -> }
        remote.onUserPlans = { _, _, _, _ -> json("""{"plans":[],"total":0,"skip":0,"limit":20}""") }

        repository.refreshUserPlans("en")

        assertEquals(listOf("enroll p1", "completeTask t1", "deleteTask t2", "userPlans en null null null"), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `the queue stops at the first action that fails, keeping the rest`() = runTest {
        remote.onAction = { _, _ -> throw NetworkException("offline") }
        val repository = repository()
        repository.unenrollFromPlan("p1")
        repository.completeSubTask("s1")
        remote.onAction = { name, _ -> if (name == "completeSubTask") throw NetworkException("offline") }

        repository.flushPendingPlanActions()

        assertEquals(listOf("completeSubTask"), pending.rows.map { it.type })
    }

    @Test
    fun `an action the server refuses for good is dropped, and the queue goes on`() = runTest {
        remote.onAction = { _, _ -> throw NetworkException("offline") }
        val repository = repository()
        repository.completeTask("t1")
        repository.completeTask("t2")
        repository.completeSubTask("s1")
        remote.calls.clear()
        remote.onAction = { _, id ->
            when (id) {
                "t1" -> throw NotFoundException("Task not found")
                "t2" -> throw AuthorizationException("Not your plan")
            }
        }

        repository.flushPendingPlanActions()

        assertEquals(listOf("completeTask t1", "completeTask t2", "completeSubTask s1"), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `an action the server already has counts as sent`() = runTest {
        remote.onAction = { _, _ -> throw NetworkException("offline") }
        val repository = repository()
        repository.subscribeToPlan("p1")
        repository.completeTask("t1")
        repository.unenrollFromPlan("p2")
        repository.completeTask("t3")
        remote.calls.clear()
        remote.onAction = { name, _ ->
            when (name) {
                "enroll", "completeTask" -> throw ValidationException("Already", statusCode = 409)
                "unenroll" -> throw NotFoundException("Not enrolled")
            }
        }

        repository.flushPendingPlanActions()

        assertEquals(4, remote.calls.size)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `a session problem keeps the queue as it is`() = runTest {
        remote.onAction = { _, _ -> throw NetworkException("offline") }
        val repository = repository()
        repository.completeTask("t1")
        repository.completeTask("t2")
        remote.onAction = { _, _ -> throw AuthorizationException("Forbidden", sentWithBearer = false) }

        repository.flushPendingPlanActions()

        assertEquals(listOf("t1", "t2"), pending.rows.map { it.targetId })
    }

    @Test
    fun `joining a plan already joined succeeds and queues nothing`() = runTest {
        remote.onAction = { _, _ -> throw ValidationException("Already enrolled", statusCode = 409) }

        assertEquals(Outcome.Success(Unit), repository().subscribeToPlan("p1"))
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `an action refused for good reports it and is not left queued`() = runTest {
        remote.onAction = { _, _ -> throw NotFoundException("Task not found") }

        val result = repository().completeTask("t1")

        assertTrue(result.failure() is NotFoundFailure)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `a new action goes after the older queued ones`() = runTest {
        remote.onAction = { _, _ -> throw NetworkException("offline") }
        val repository = repository()
        repository.unenrollFromPlan("p1")
        remote.calls.clear()
        remote.onAction = { _, _ -> }

        assertEquals(Outcome.Success(Unit), repository.subscribeToPlan("p1"))

        // Left, then joined again, as the user did: not joined, then left.
        assertEquals(listOf("unenroll p1", "enroll p1"), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `a new action is not sent twice by a queue send at the same time`() = runTest {
        val onTheWire = CompletableDeferred<Unit>()
        remote.onAction = { _, _ -> onTheWire.await() }
        val repository = repository()

        val acting = async { repository.completeTask("t1") }
        runCurrent()
        val flushing = launch { repository.flushPendingPlanActions() }
        runCurrent()
        onTheWire.complete(Unit)
        acting.await()
        flushing.join()

        assertEquals(listOf("completeTask t1"), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `an older action that cannot go yet keeps the new one queued behind it`() = runTest {
        remote.onAction = { _, _ -> throw NetworkException("offline") }
        val repository = repository()
        repository.completeTask("t1")
        remote.calls.clear()
        remote.onAction = { _, id -> if (id == "t1") throw NetworkException("offline") }

        val result = repository.completeTask("t2")

        assertTrue(result.failure() is NetworkFailure)
        assertEquals(listOf("completeTask t1"), remote.calls)
        assertEquals(listOf("t1", "t2"), pending.rows.map { it.targetId })
    }

    @Test
    fun `each account has its own queue`() = runTest {
        remote.onAction = { _, _ -> throw NetworkException("offline") }
        val repository = repository()
        repository.completeTask("t1")
        userId = "user-2"
        remote.onAction = { _, _ -> }
        remote.calls.clear()

        repository.flushPendingPlanActions()

        assertEquals(emptyList<String>(), remote.calls)
        assertEquals(listOf("user-1"), pending.rows.map { it.userId })
    }

    // Stored copies

    @Test
    fun `a first page without a series is also stored as the unpaged list`() = runTest {
        remote.onUserPlans = { _, _, _, _ -> json("""{"plans":[{"id":"p1","title":"Lojong","started_at":"2026-09-01T00:00:00Z"}],"total":1,"skip":0,"limit":20}""") }
        val repository = repository()

        repository.refreshUserPlans("en", skip = 0, limit = 20)

        assertEquals(listOf("p1"), repository.userPlans("en")!!.read()!!.userPlans.map { it.id })
    }

    @Test
    fun `progress reads one object or a list`() {
        val row = """{"id":"g","user_id":"u","plan_id":"p","started_at":"2026-09-01T00:00:00Z"}"""

        assertEquals(listOf("g"), progressOf(Json.parseToJsonElement(row)).map { it.id })
        assertEquals(listOf("g", "g"), progressOf(Json.parseToJsonElement("[$row,$row,{}]")).map { it.id })
    }

    @Test
    fun `completion status is stored per user and plan`() = runTest {
        remote.onCompletionStatus = { json("""{"days":[{"day_number":1,"is_completed":true}]}""") }

        assertEquals(mapOf(1 to true), repository().refreshCompletionStatus("p1").value())
        assertTrue(dao.entries.containsKey(ScreenCacheKey.user("plan_completion_status", "user-1", "all", params = listOf("p1"))))
    }
}
