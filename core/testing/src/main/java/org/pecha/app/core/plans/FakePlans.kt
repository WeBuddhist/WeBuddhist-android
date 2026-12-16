package org.pecha.app.core.plans

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/*
 * Remotes the test scripts: each call answers from its `on…` function and is
 * recorded in `calls` as `"name arg1 arg2"` before it answers. Throw from a
 * function to fail the call.
 */

private val EMPTY = JsonObject(emptyMap())

class FakePlansRemote : PlansRemote {
    val calls = mutableListOf<String>()

    var onPlans: (PlansQuery) -> JsonObject = { EMPTY }
    var onPlan: (planId: String) -> JsonObject = { EMPTY }
    var onPlanDays: (planId: String) -> JsonObject = { EMPTY }
    var onPlanDay: (planId: String, dayNumber: Int) -> JsonObject = { _, _ -> EMPTY }

    override suspend fun plans(query: PlansQuery): JsonObject {
        calls += "plans ${query.language} ${query.skip} ${query.limit} ${query.tag} ${query.search}"
        return onPlans(query)
    }

    override suspend fun plan(planId: String): JsonObject {
        calls += "plan $planId"
        return onPlan(planId)
    }

    override suspend fun planDays(planId: String): JsonObject {
        calls += "planDays $planId"
        return onPlanDays(planId)
    }

    override suspend fun planDay(planId: String, dayNumber: Int): JsonObject {
        calls += "planDay $planId $dayNumber"
        return onPlanDay(planId, dayNumber)
    }
}

class FakeUserPlansRemote : UserPlansRemote {
    val calls = mutableListOf<String>()

    var onUserPlans: (language: String, skip: Int?, limit: Int?, seriesId: String?) -> JsonObject = { _, _, _, _ -> EMPTY }
    var onProgress: (planId: String) -> JsonElement = { EMPTY }
    var onDay: (planId: String, dayNumber: Int) -> JsonObject = { _, _ -> EMPTY }
    var onCompletionStatus: (planId: String) -> JsonObject = { EMPTY }

    /** Every action (enroll, unenroll, completeTask, completeSubTask, deleteTask) answers from here. */
    var onAction: (name: String, id: String) -> Unit = { _, _ -> }

    private fun action(name: String, id: String) {
        calls += "$name $id"
        onAction(name, id)
    }

    override suspend fun userPlans(language: String, skip: Int?, limit: Int?, seriesId: String?): JsonObject {
        calls += "userPlans $language $skip $limit $seriesId"
        return onUserPlans(language, skip, limit, seriesId)
    }

    override suspend fun enroll(planId: String) = action("enroll", planId)

    override suspend fun unenroll(planId: String) = action("unenroll", planId)

    override suspend fun progress(planId: String): JsonElement {
        calls += "progress $planId"
        return onProgress(planId)
    }

    override suspend fun day(planId: String, dayNumber: Int): JsonObject {
        calls += "day $planId $dayNumber"
        return onDay(planId, dayNumber)
    }

    override suspend fun completionStatus(planId: String): JsonObject {
        calls += "completionStatus $planId"
        return onCompletionStatus(planId)
    }

    override suspend fun completeSubTask(subTaskId: String) = action("completeSubTask", subTaskId)

    override suspend fun completeTask(taskId: String) = action("completeTask", taskId)

    override suspend fun deleteTask(taskId: String) = action("deleteTask", taskId)
}

/** The queue in memory, in insertion order, as the Room query returns it. */
class FakePendingPlanActionDao : PendingPlanActionDao {
    val rows = mutableListOf<PendingPlanActionRow>()
    private var nextId = 1L

    override suspend fun pending(userId: String) = rows.filter { it.userId == userId }.sortedBy { it.id }

    override suspend fun insert(row: PendingPlanActionRow): Long {
        val id = nextId++
        rows += row.copy(id = id)
        return id
    }

    override suspend fun delete(id: Long) {
        rows.removeAll { it.id == id }
    }
}
