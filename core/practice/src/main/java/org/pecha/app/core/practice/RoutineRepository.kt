package org.pecha.app.core.practice

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.ExceptionMapper
import org.pecha.app.core.error.Failure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.error.ValidationException
import org.pecha.app.core.error.ValidationFailure

/** [ValidationFailure.code] of a time block at a time another block of the routine has (409). */
const val ROUTINE_TIME_CONFLICT_CODE = "routine_time_conflict"

/** [ValidationFailure.code] of creating a routine for a user who has one (409). */
const val ROUTINE_ALREADY_EXISTS_CODE = "routine_already_exists"

/** What `POST /routines` made. */
data class CreatedRoutine(val routineId: String, val timeBlockId: String)

/**
 * The signed-in user's routine: stored copy first, then the server's; and
 * creating, changing and deleting its time blocks. Ported from Flutter
 * `RoutineApiRepositoryImpl` (WeBuddhist-app d3a07e671).
 *
 * Changes do not touch the stored routine; callers refresh it after one, as
 * Flutter's do. Signed out, there is no routine and nothing is requested.
 */
class RoutineRepository(
    private val remote: RoutineRemote,
    private val store: ScreenCacheStore,
    private val currentUserId: () -> String?,
) {
    /**
     * Stored per user and language as the API sent it. "No routine yet" is
     * stored as `{}`, which reads as an empty routine; a response without an
     * id is a failed fetch, as in Flutter.
     */
    fun userRoutine(language: String): CachedResource<RoutineData>? {
        val userId = currentUserId()?.ifEmpty { null } ?: return null
        return CachedResource(
            store = store,
            key = ScreenCacheKey.user("user_routine", userId, language),
            fetchJson = { remote.userRoutine(language) ?: NO_ROUTINE },
            fromJson = ::parseStoredRoutine,
            failureMessage = "Failed to load routine",
        )
    }

    fun watchUserRoutine(language: String): Flow<Outcome<RoutineData>> =
        userRoutine(language)?.watch() ?: flowOf(Outcome.Error(NOT_SIGNED_IN))

    suspend fun refreshUserRoutine(language: String): Outcome<RoutineData> =
        userRoutine(language)?.refresh() ?: Outcome.Error(NOT_SIGNED_IN)

    /** The counts on Home's "My practices", stored per user. No routine yet is zero of each. */
    fun routineInfo(): CachedResource<RoutineInfo>? {
        val userId = currentUserId()?.ifEmpty { null } ?: return null
        return CachedResource(
            store = store,
            key = ScreenCacheKey.user("routine_info", userId, "all"),
            fetchJson = { remote.routineInfo() ?: NO_ROUTINE },
            fromJson = { RoutineInfo.fromJson(it.jsonObject) },
            failureMessage = "Failed to get routine info",
        )
    }

    fun watchRoutineInfo(): Flow<Outcome<RoutineInfo>> = routineInfo()?.watch() ?: flowOf(Outcome.Error(NOT_SIGNED_IN))

    suspend fun refreshRoutineInfo(): Outcome<RoutineInfo> = routineInfo()?.refresh() ?: Outcome.Error(NOT_SIGNED_IN)

    /** From the network, not stored. No routine yet is an empty one. */
    suspend fun getUserRoutine(language: String, skip: Int = 0, limit: Int = 20): Outcome<RoutineData> = routineOutcome {
        routineDataFromApiResponse(remote.userRoutine(language, skip, limit)?.let(::readRoutine))
    }

    /** Creates the routine with its first block. */
    suspend fun createRoutineWithTimeBlock(request: TimeBlockRequest): Outcome<CreatedRoutine> =
        routineOutcome(conflictCode = ROUTINE_ALREADY_EXISTS_CODE) {
            val routine = readRoutine(remote.createRoutine(request))
            val block = routine.timeBlocks.firstOrNull() ?: throw ServerException("The routine came back without its time block")
            CreatedRoutine(routine.id, block.id)
        }

    /** The new block's id. */
    suspend fun createTimeBlock(routineId: String, request: TimeBlockRequest): Outcome<String> =
        routineOutcome(conflictCode = ROUTINE_TIME_CONFLICT_CODE) {
            TimeBlockDto.fromJson(remote.createTimeBlock(routineId, request))?.id
                ?: throw ServerException("The time block came back without an id")
        }

    suspend fun updateTimeBlock(routineId: String, timeBlockId: String, request: TimeBlockRequest): Outcome<Unit> =
        routineOutcome(conflictCode = ROUTINE_TIME_CONFLICT_CODE) {
            remote.updateTimeBlock(routineId, timeBlockId, request)
            Unit
        }

    suspend fun deleteTimeBlock(routineId: String, timeBlockId: String): Outcome<Unit> =
        routineOutcome { remote.deleteTimeBlock(routineId, timeBlockId) }

    private suspend fun <T> routineOutcome(conflictCode: String? = null, block: suspend () -> T): Outcome<T> = try {
        Outcome.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Outcome.Error(routineFailureOf(e, conflictCode))
    }

    private companion object {
        val NOT_SIGNED_IN = AuthenticationFailure("Not authenticated")
        val NO_ROUTINE = JsonObject(emptyMap())

        fun readRoutine(json: JsonObject): RoutineResponse =
            RoutineResponse.fromJson(json) ?: throw ServerException("The routine response has no id")

        fun parseStoredRoutine(json: JsonElement): RoutineData {
            val obj = json.jsonObject
            return if (obj.isEmpty()) RoutineData() else routineDataFromApiResponse(readRoutine(obj))
        }
    }
}

/**
 * The [Failure] for what a routine request threw. A 409 gets [conflictCode]
 * (the two refusals the routine screen has its own message for); a 422 is a
 * validation failure, as Flutter's datasource makes it; the rest is mapped
 * as everywhere ([ExceptionMapper]). Flutter `routineFailureOf`.
 */
internal fun routineFailureOf(e: Throwable, conflictCode: String? = null): Failure = when {
    e is ValidationException && e.statusCode == 409 && conflictCode != null -> ValidationFailure(e.message, conflictCode)
    e is ServerException && e.statusCode == 422 -> ValidationFailure(e.message)
    else -> ExceptionMapper.map(e)
}
