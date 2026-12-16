package org.pecha.app.core.practice

import java.time.LocalTime
import kotlinx.coroutines.flow.first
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
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.NotFoundFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.error.ServerFailure
import org.pecha.app.core.error.ValidationException
import org.pecha.app.core.error.ValidationFailure

/**
 * Ported from Flutter `routine_repository_cache_test.dart` (WeBuddhist-app
 * d3a07e671), plus the failure codes of `routineFailureOf` (Flutter tests
 * them through `edit_routine_error_text_test`) and Android cases.
 */
class RoutineRepositoryTest {
    private val remote = FakeRoutineRemote()
    private val dao = FakeScreenCacheDao()
    private var userId: String? = "user-1"
    private val key = "v1:u:user-1:en:user_routine"

    private fun TestScope.repository() = RoutineRepository(remote, ScreenCacheStore(dao, backgroundScope), currentUserId = { userId })

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun routine(id: String, vararg blocks: String) =
        json("""{"id":"$id","skip":0,"limit":20,"total":${blocks.size},"time_blocks":[${blocks.joinToString(",")}]}""")

    private fun block(id: String, timeInt: Int) =
        """{"id":"$id","time":"","time_int":$timeInt,"notification_enabled":true,"sessions":[]}"""

    private val request = routineBlockToRequest(RoutineBlock(time = LocalTime.of(6, 0)))

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    private fun Outcome<*>.failure() = (this as Outcome.Error).failure

    @Test
    fun `stored routine shows first, then the server routine`() = runTest {
        dao.put(key, routine("old").toString())
        remote.onUserRoutine = { routine("new") }

        val seen = repository().watchUserRoutine("en").take(2).toList()

        assertEquals(listOf("old", "new"), seen.map { it.value().apiRoutineId })
        assertEquals(listOf("userRoutine en 0 20"), remote.calls)
    }

    @Test
    fun `signed-out users get an authentication failure, no request`() = runTest {
        userId = null

        val result = repository().watchUserRoutine("en").first()

        assertTrue(result.failure() is AuthenticationFailure)
        assertTrue(repository().refreshUserRoutine("en").failure() is AuthenticationFailure)
        assertEquals(emptyList<String>(), remote.calls)
    }

    @Test
    fun `no routine yet is stored and shown as an empty routine`() = runTest {
        remote.onUserRoutine = { null }
        val repository = repository()

        assertEquals(RoutineData(), repository.refreshUserRoutine("en").value())
        assertEquals("{}", dao.entries[key])
        assertEquals(RoutineData(), repository.userRoutine("en")?.read())
    }

    @Test
    fun `the stored routine is per user and language, as served`() = runTest {
        remote.onUserRoutine = { routine("r-1", block("tb-1", 630)) }

        val routine = repository().refreshUserRoutine("bo").value()

        assertEquals(listOf("tb-1"), routine.blocks.map { it.id })
        assertEquals("r-1", RoutineResponse.fromJson(json(dao.entries.getValue("v1:u:user-1:bo:user_routine")))?.id)
    }

    @Test
    fun `a response without an id is a failed fetch, not an empty routine`() = runTest {
        dao.put(key, routine("kept").toString())
        remote.onUserRoutine = { json("""{"time_blocks":[]}""") }

        val result = repository().refreshUserRoutine("en")

        assertTrue(result is Outcome.Error)
        assertEquals("kept", RoutineResponse.fromJson(json(dao.entries.getValue(key)))?.id)
    }

    @Test
    fun `reading from the network is not stored`() = runTest {
        remote.onUserRoutine = { routine("r-1", block("tb-2", 2000), block("tb-1", 600)) }

        val routine = repository().getUserRoutine("en").value()

        assertEquals(listOf("tb-1", "tb-2"), routine.blocks.map { it.id })
        assertTrue(dao.entries.isEmpty())
    }

    // Changes

    @Test
    fun `creating the routine answers both ids`() = runTest {
        remote.onCreateRoutine = { routine("r-1", block("tb-1", 600)) }

        assertEquals(CreatedRoutine("r-1", "tb-1"), repository().createRoutineWithTimeBlock(request).value())
        assertEquals(listOf("createRoutine 06:00"), remote.calls)
    }

    @Test
    fun `a routine that already exists has its own code`() = runTest {
        remote.onCreateRoutine = { throw ValidationException("Routine already exists for this user", statusCode = 409) }

        val failure = repository().createRoutineWithTimeBlock(request).failure()

        assertEquals(ValidationFailure("Routine already exists for this user", ROUTINE_ALREADY_EXISTS_CODE), failure)
    }

    @Test
    fun `a created routine without its block is a server failure`() = runTest {
        remote.onCreateRoutine = { routine("r-1") }

        assertTrue(repository().createRoutineWithTimeBlock(request).failure() is ServerFailure)
    }

    @Test
    fun `adding a block answers its id`() = runTest {
        remote.onCreateTimeBlock = { _, _ -> json(block("tb-9", 600)) }

        assertEquals("tb-9", repository().createTimeBlock("r-1", request).value())
    }

    @Test
    fun `a block at a taken time has its own code, on create and update`() = runTest {
        val conflict = ValidationException("Time block with this time already exists", statusCode = 409)
        remote.onCreateTimeBlock = { _, _ -> throw conflict }
        remote.onUpdateTimeBlock = { _, _, _ -> throw conflict }
        val repository = repository()

        assertEquals(ROUTINE_TIME_CONFLICT_CODE, (repository.createTimeBlock("r-1", request).failure() as ValidationFailure).code)
        assertEquals(ROUTINE_TIME_CONFLICT_CODE, (repository.updateTimeBlock("r-1", "tb-1", request).failure() as ValidationFailure).code)
    }

    @Test
    fun `other failures are mapped as everywhere`() = runTest {
        remote.onUpdateTimeBlock = { _, _, _ -> throw ValidationException("Bad session", statusCode = 400) }
        remote.onDeleteTimeBlock = { _, _ -> throw NotFoundException("Routine or time block not found") }
        remote.onCreateTimeBlock = { _, _ -> throw NetworkException("No connection") }
        val repository = repository()

        assertNull((repository.updateTimeBlock("r-1", "tb-1", request).failure() as ValidationFailure).code)
        assertTrue(repository.deleteTimeBlock("r-1", "tb-1").failure() is NotFoundFailure)
        assertTrue(repository.createTimeBlock("r-1", request).failure() is NetworkFailure)
    }

    @Test
    fun `a 422 is a validation failure, as Flutter's datasource makes it`() = runTest {
        remote.onCreateTimeBlock = { _, _ -> throw ServerException("HTTP 422: Validation error", 422) }

        assertTrue(repository().createTimeBlock("r-1", request).failure() is ValidationFailure)
    }

    @Test
    fun `changes do not touch the stored routine`() = runTest {
        dao.put(key, routine("r-1", block("tb-1", 600)).toString())
        val repository = repository()

        repository.updateTimeBlock("r-1", "tb-1", request)
        repository.deleteTimeBlock("r-1", "tb-1")

        assertEquals(routine("r-1", block("tb-1", 600)).toString(), dao.entries[key])
        assertEquals(listOf("updateTimeBlock r-1 tb-1 06:00", "deleteTimeBlock r-1 tb-1"), remote.calls)
    }

    // Routine info

    @Test
    fun `routine info is stored per user, and no routine yet is zero of each`() = runTest {
        remote.onRoutineInfo = { Json.parseToJsonElement("""{"series_count":2,"recitation_count":3}""").jsonObject }
        val info = (repository().refreshRoutineInfo() as Outcome.Success).value

        assertEquals(RoutineInfo(seriesCount = 2, recitationCount = 3), info)
        assertEquals(5, info.totalCount)
        assertTrue(dao.entries.containsKey("v1:u:user-1:all:routine_info"))

        remote.onRoutineInfo = { null }
        assertEquals(RoutineInfo(0, 0), (repository().refreshRoutineInfo() as Outcome.Success).value)
    }

    @Test
    fun `signed out, routine info asks for nothing`() = runTest {
        userId = null

        assertTrue(repository().watchRoutineInfo().first().failure() is AuthenticationFailure)
        assertEquals(emptyList<String>(), remote.calls)
    }
}
