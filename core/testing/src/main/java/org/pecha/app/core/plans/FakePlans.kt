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
    var onAction: suspend (name: String, id: String) -> Unit = { _, _ -> }

    private suspend fun action(name: String, id: String) {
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

class FakeSeriesRemote : SeriesRemote {
    val calls = mutableListOf<String>()

    var onFeatured: (language: String, limit: Int) -> JsonObject = { _, _ -> EMPTY }
    var onSeriesList: (language: String) -> JsonObject = { EMPTY }
    var onSeriesPage: (SeriesQuery) -> JsonObject = { EMPTY }
    var onSeriesById: (seriesId: String, language: String) -> JsonObject = { _, _ -> EMPTY }
    var onEnrolledSeriesIds: () -> Set<String> = { emptySet() }

    /** The error to answer an enrol call for that series with, if any. */
    val enrollErrors = mutableMapOf<String, Exception>()

    /** Runs at the start of every enrol call, while the request is in flight. */
    var onEnroll: ((seriesId: String, groupId: String?) -> Unit)? = null

    override suspend fun featured(language: String, limit: Int): JsonObject {
        calls += "featured $language $limit"
        return onFeatured(language, limit)
    }

    override suspend fun seriesList(language: String): JsonObject {
        calls += "seriesList $language"
        return onSeriesList(language)
    }

    override suspend fun seriesPage(query: SeriesQuery): JsonObject {
        calls += "seriesPage ${query.language} ${query.skip} ${query.limit}"
        return onSeriesPage(query)
    }

    override suspend fun seriesById(seriesId: String, language: String): JsonObject {
        calls += "seriesById $seriesId $language"
        return onSeriesById(seriesId, language)
    }

    override suspend fun enroll(seriesId: String, groupId: String?) {
        calls += "enroll $seriesId $groupId"
        onEnroll?.invoke(seriesId, groupId)
        enrollErrors[seriesId]?.let { throw it }
    }

    override suspend fun enrolledSeriesIds(): Set<String> {
        calls += "enrolledSeriesIds"
        return onEnrolledSeriesIds()
    }
}

/** The queue in memory, in insertion order, a series at most once per user, as the Room table keeps it. */
class FakePendingSeriesEnrollmentDao : PendingSeriesEnrollmentDao {
    val rows = mutableListOf<PendingSeriesEnrollmentRow>()

    /** The queued series of [userId], for assertions and setup. */
    fun of(userId: String): Set<String> = rows.filter { it.userId == userId }.mapTo(LinkedHashSet()) { it.seriesId }

    override suspend fun pending(userId: String): List<String> = of(userId).toList()

    override suspend fun insert(row: PendingSeriesEnrollmentRow) {
        if (rows.none { it.userId == row.userId && it.seriesId == row.seriesId }) rows += row
    }

    override suspend fun delete(userId: String, seriesId: String) {
        rows.removeAll { it.userId == userId && it.seriesId == seriesId }
    }
}
