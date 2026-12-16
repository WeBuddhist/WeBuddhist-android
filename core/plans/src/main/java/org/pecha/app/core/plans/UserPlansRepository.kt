package org.pecha.app.core.plans

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ValidationException
import org.pecha.app.core.error.outcome

/**
 * The signed-in user's plans, stored first per account, and what they do in
 * them. Every action is queued in Room before it is sent and taken off once
 * the server has it, so an action that fails (offline, the app killed) is
 * sent again before the user's plans are next fetched. Ported from Flutter
 * `UserPlansRepository` (WeBuddhist-app d3a07e671).
 */
class UserPlansRepository(
    private val remote: UserPlansRemote,
    private val store: ScreenCacheStore,
    private val pending: PendingPlanActionDao,
    private val plans: PlansRepository,
    private val currentUserId: () -> String?,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val flushing = Mutex()

    private fun userId(): String? = currentUserId()?.ifEmpty { null }

    // The user's plans

    private fun userPlansKey(userId: String, language: String, skip: Int?, limit: Int?, seriesId: String?) =
        ScreenCacheKey.user("user_plans", userId, language, params = listOf(skip?.toString().orEmpty(), limit?.toString().orEmpty(), seriesId.orEmpty()))

    /**
     * A page of the user's plans; null when signed out. Fetching first sends
     * the queued actions. A first page without a series is also stored as
     * the unpaged list, which is read when no page is asked for.
     */
    fun userPlans(language: String, skip: Int? = null, limit: Int? = null, seriesId: String? = null): CachedResource<UserPlansPage>? {
        val userId = userId() ?: return null
        return CachedResource(
            store = store,
            key = userPlansKey(userId, language, skip, limit, seriesId),
            fetchJson = {
                flushPendingPlanActions()
                remote.userPlans(language, skip, limit, seriesId).also { page ->
                    if (skip == 0 && seriesId == null) store.save(userPlansKey(userId, language, null, null, null), page.toString())
                }
            },
            fromJson = { UserPlansPage.fromJson(it.jsonObject) },
            failureMessage = "Failed to fetch user plans",
        )
    }

    fun watchUserPlans(language: String, skip: Int? = null, limit: Int? = null, seriesId: String? = null): Flow<Outcome<UserPlansPage>> =
        userPlans(language, skip, limit, seriesId)?.watch() ?: signedOutFlow()

    suspend fun refreshUserPlans(language: String, skip: Int? = null, limit: Int? = null, seriesId: String? = null): Outcome<UserPlansPage> =
        userPlans(language, skip, limit, seriesId)?.refresh() ?: SIGNED_OUT

    /** The user's progress on [planId]: the spec sends one, Flutter reads a list, so both are read. */
    fun progress(planId: String): CachedResource<List<PlanProgress>>? {
        val userId = userId() ?: return null
        return CachedResource(
            store = store,
            key = ScreenCacheKey.user("user_plan_progress", userId, "all", params = listOf(planId)),
            fetchJson = { remote.progress(planId) },
            fromJson = ::progressOf,
            failureMessage = "Failed to get plan progress details",
        )
    }

    fun watchProgress(planId: String): Flow<Outcome<List<PlanProgress>>> = progress(planId)?.watch() ?: signedOutFlow()

    suspend fun refreshProgress(planId: String): Outcome<List<PlanProgress>> = progress(planId)?.refresh() ?: SIGNED_OUT

    /** A day of the user's plan. A fetched day's lock is written into the catalogue's stored days list. */
    fun day(planId: String, dayNumber: Int): CachedResource<UserPlanDay>? {
        val userId = userId() ?: return null
        return CachedResource(
            store = store,
            key = ScreenCacheKey.user("user_plan_day", userId, "all", params = listOf(planId, "$dayNumber")),
            fetchJson = { remote.day(planId, dayNumber).also { plans.saveDayLock(planId, dayNumber, DayLock.fromJson(it)) } },
            fromJson = { requireNotNull(UserPlanDay.fromJson(it.jsonObject)) },
            failureMessage = "Failed to get plan day content",
        )
    }

    /** A locked day ends the stream with its lock (`Failure.dayLock`), even over a stored copy, which is dropped. */
    fun watchDay(planId: String, dayNumber: Int): Flow<Outcome<UserPlanDay>> = day(planId, dayNumber)?.watchLockable() ?: signedOutFlow()

    suspend fun refreshDay(planId: String, dayNumber: Int): Outcome<UserPlanDay> = day(planId, dayNumber)?.refreshLockable() ?: SIGNED_OUT

    /** Day number to completed. */
    fun completionStatus(planId: String): CachedResource<Map<Int, Boolean>>? {
        val userId = userId() ?: return null
        return CachedResource(
            store = store,
            key = ScreenCacheKey.user("plan_completion_status", userId, "all", params = listOf(planId)),
            fetchJson = { remote.completionStatus(planId) },
            fromJson = { dayCompletionStatusOf(it.jsonObject) },
            failureMessage = "Failed to get plan days completion status",
        )
    }

    fun watchCompletionStatus(planId: String): Flow<Outcome<Map<Int, Boolean>>> = completionStatus(planId)?.watch() ?: signedOutFlow()

    suspend fun refreshCompletionStatus(planId: String): Outcome<Map<Int, Boolean>> = completionStatus(planId)?.refresh() ?: SIGNED_OUT

    // Actions

    suspend fun subscribeToPlan(planId: String) = act(PendingPlanActionType.SUBSCRIBE, planId, "Failed to subscribe to plan")

    suspend fun unenrollFromPlan(planId: String) = act(PendingPlanActionType.UNSUBSCRIBE, planId, "Failed to unenroll from plan")

    suspend fun completeTask(taskId: String) = act(PendingPlanActionType.COMPLETE_TASK, taskId, "Failed to complete task")

    suspend fun completeSubTask(subTaskId: String) = act(PendingPlanActionType.COMPLETE_SUB_TASK, subTaskId, "Failed to complete sub task")

    suspend fun deleteTask(taskId: String) = act(PendingPlanActionType.DELETE_TASK, taskId, "Failed to delete task")

    /**
     * Queues the action, then sends the queue, oldest first, so the action
     * goes after any still waiting (a leave queued offline goes before a
     * join), and under the same lock as [flushPendingPlanActions], so a send
     * already running cannot send it too. The action is saved before the
     * wait, so it survives the app being killed; if a send running
     * meanwhile took it off the queue, it has gone. A refusal that will
     * never change is reported and not kept; if it, or an older action,
     * could not go yet (offline, the session, the server), it stays queued
     * and that failure is reported.
     */
    private suspend fun act(type: PendingPlanActionType, targetId: String, failureMessage: String): Outcome<Unit> {
        val userId = userId() ?: return SIGNED_OUT
        val id = pending.insert(PendingPlanActionRow(userId = userId, type = type.wire, targetId = targetId, createdAtMs = nowMs()))
        return outcome(failureMessage) {
            val result = flushing.withLock { sendQueue(userId) }
            result.refused[id]?.let { throw it }
            if (id in result.kept) throw checkNotNull(result.stoppedBy)
        }
    }

    /**
     * Sends the signed-in user's queued actions, oldest first. An action the
     * server already has, or refuses for good, leaves the queue and the next
     * one goes; any other failure (offline, the session, the server) stops
     * here so their order holds. Never throws.
     */
    suspend fun flushPendingPlanActions() {
        val userId = userId() ?: return
        flushing.withLock { sendQueue(userId) }
    }

    /** What one pass over the queue did: who was refused for good, who stays, and the failure that stopped it. */
    private class QueueResult(val refused: Map<Long, Exception>, val kept: Set<Long>, val stoppedBy: Exception?)

    /** Under [flushing]. */
    private suspend fun sendQueue(userId: String): QueueResult {
        val queued = pending.pending(userId)
        val refused = mutableMapOf<Long, Exception>()
        for ((index, action) in queued.withIndex()) {
            try {
                send(action.actionType, action.targetId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when {
                    isAlreadyDone(action.actionType, e) -> Unit
                    isRefusedForGood(e) -> refused[action.id] = e
                    else -> return QueueResult(refused, queued.drop(index).mapTo(HashSet()) { it.id }, e)
                }
            }
            pending.delete(action.id)
        }
        return QueueResult(refused, emptySet(), null)
    }

    private suspend fun send(type: PendingPlanActionType, targetId: String) = when (type) {
        PendingPlanActionType.SUBSCRIBE -> remote.enroll(targetId)
        PendingPlanActionType.UNSUBSCRIBE -> remote.unenroll(targetId)
        PendingPlanActionType.COMPLETE_TASK -> remote.completeTask(targetId)
        PendingPlanActionType.COMPLETE_SUB_TASK -> remote.completeSubTask(targetId)
        PendingPlanActionType.DELETE_TASK -> remote.deleteTask(targetId)
    }

    private fun <T> signedOutFlow(): Flow<Outcome<T>> = flowOf(SIGNED_OUT)

    private companion object {
        val SIGNED_OUT = Outcome.Error(AuthenticationFailure("Not authenticated"))

        /**
         * The server already holds what the action asked for: joined or
         * completed (409), or the plan left or task deleted (404). Flutter
         * kept these queued, and the first one blocked every later action.
         */
        fun isAlreadyDone(type: PendingPlanActionType, e: Exception) = when (type) {
            PendingPlanActionType.SUBSCRIBE, PendingPlanActionType.COMPLETE_TASK, PendingPlanActionType.COMPLETE_SUB_TASK ->
                e is ValidationException && e.statusCode == 409
            PendingPlanActionType.UNSUBSCRIBE, PendingPlanActionType.DELETE_TASK -> e is NotFoundException
        }

        /**
         * Sending again cannot succeed: the target is gone (404), the request
         * is invalid (400, 409, 422), or the user may not (403 with a token;
         * without one it is a session problem, kept for later).
         */
        fun isRefusedForGood(e: Exception) =
            e is NotFoundException || e is ValidationException || (e is AuthorizationException && e.sentWithBearer)
    }
}

/** One progress object or a list; rows without an id or `started_at` are dropped. */
internal fun progressOf(json: JsonElement): List<PlanProgress> = when (json) {
    is JsonArray -> json.filterIsInstance<JsonObject>().mapNotNull(PlanProgress::fromJson)
    is JsonObject -> listOfNotNull(PlanProgress.fromJson(json))
    else -> emptyList()
}
