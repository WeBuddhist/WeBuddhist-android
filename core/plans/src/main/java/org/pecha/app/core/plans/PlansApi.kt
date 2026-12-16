package org.pecha.app.core.plans

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.error.ValidationException
import org.pecha.app.core.network.RequestFlags
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/*
 * Plan endpoints on `@ApiV1`, as Flutter's `PlansRemoteDatasource`,
 * `PlanDaysRemoteDatasource` and `UserPlansRemoteDatasource` call them
 * (WeBuddhist-app d3a07e671). Reads pass `noCache`: the stored copy is the
 * screen cache. A refused locked day is the 403 `AuthorizationException`
 * with code `DAY_LOCKED` the error interceptor makes; [dayLockOf] reads it.
 */
interface PlansV1Api {
    @GET("plans")
    suspend fun plans(
        @Query("language") language: String?,
        @Query("search") search: String?,
        @Query("tag") tag: String?,
        @Query("skip") skip: Int?,
        @Query("limit") limit: Int?,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("plans/{planId}")
    suspend fun plan(@Path("planId") planId: String, @Tag flags: RequestFlags): JsonObject

    @GET("plans/{planId}/days")
    suspend fun planDays(@Path("planId") planId: String, @Tag flags: RequestFlags): JsonObject

    @GET("plans/{planId}/days/{dayNumber}")
    suspend fun planDay(@Path("planId") planId: String, @Path("dayNumber") dayNumber: Int, @Tag flags: RequestFlags): JsonObject

    @GET("users/me/plans")
    suspend fun userPlans(
        @Query("language") language: String,
        @Query("skip") skip: Int?,
        @Query("limit") limit: Int?,
        @Query("series_id") seriesId: String?,
        @Tag flags: RequestFlags,
    ): JsonObject

    @POST("users/me/plans")
    suspend fun enroll(@Body body: JsonObject)

    @DELETE("users/me/plans/{planId}")
    suspend fun unenroll(@Path("planId") planId: String)

    /** One `UserPlanProgressResponse` in the spec; Flutter reads a list. */
    @GET("users/me/plans/{planId}")
    suspend fun progress(@Path("planId") planId: String, @Tag flags: RequestFlags): JsonElement

    /** `plan`, singular, as the backend names it. */
    @GET("users/me/plan/{planId}/days/{dayNumber}")
    suspend fun userPlanDay(@Path("planId") planId: String, @Path("dayNumber") dayNumber: Int, @Tag flags: RequestFlags): JsonObject

    @GET("users/me/plans/{planId}/days/completion_status")
    suspend fun completionStatus(@Path("planId") planId: String, @Tag flags: RequestFlags): JsonObject

    @POST("users/me/sub-tasks/{subTaskId}/complete")
    suspend fun completeSubTask(@Path("subTaskId") subTaskId: String)

    @POST("users/me/tasks/{taskId}/complete")
    suspend fun completeTask(@Path("taskId") taskId: String)

    /** `task`, singular, as the backend names it. */
    @DELETE("users/me/task/{taskId}")
    suspend fun deleteTask(@Path("taskId") taskId: String)
}

/** A catalogue query. A blank search or tag is left out. */
data class PlansQuery(
    val language: String,
    val search: String? = null,
    val tag: String? = null,
    val skip: Int = 0,
    val limit: Int = 20,
)

/** The catalogue, as served: the repository stores exactly what came. */
interface PlansRemote {
    suspend fun plans(query: PlansQuery): JsonObject

    suspend fun plan(planId: String): JsonObject

    suspend fun planDays(planId: String): JsonObject

    /** A locked day throws the 403 `DAY_LOCKED` (see [dayLockOf]). */
    suspend fun planDay(planId: String, dayNumber: Int): JsonObject
}

/** The user's plans, as served, and what the user does in them. */
interface UserPlansRemote {
    suspend fun userPlans(language: String, skip: Int? = null, limit: Int? = null, seriesId: String? = null): JsonObject

    suspend fun enroll(planId: String)

    suspend fun unenroll(planId: String)

    /** One progress object or a list of them. */
    suspend fun progress(planId: String): JsonElement

    /** A locked day throws the 403 `DAY_LOCKED` (see [dayLockOf]). */
    suspend fun day(planId: String, dayNumber: Int): JsonObject

    suspend fun completionStatus(planId: String): JsonObject

    /** Already completed (409) counts as done. */
    suspend fun completeSubTask(subTaskId: String)

    suspend fun completeTask(taskId: String)

    suspend fun deleteTask(taskId: String)
}

private val FRESH = RequestFlags(noCache = true)

class ApiPlansRemote(private val v1: PlansV1Api) : PlansRemote {
    override suspend fun plans(query: PlansQuery) = v1.plans(
        language = query.language,
        search = query.search?.ifEmpty { null },
        tag = query.tag?.ifEmpty { null },
        skip = query.skip,
        limit = query.limit,
        flags = FRESH,
    )

    override suspend fun plan(planId: String) = v1.plan(planId, FRESH)

    override suspend fun planDays(planId: String) = v1.planDays(planId, FRESH)

    override suspend fun planDay(planId: String, dayNumber: Int) = v1.planDay(planId, dayNumber, FRESH)
}

class ApiUserPlansRemote(private val v1: PlansV1Api) : UserPlansRemote {
    override suspend fun userPlans(language: String, skip: Int?, limit: Int?, seriesId: String?) =
        v1.userPlans(language, skip, limit, seriesId, FRESH)

    override suspend fun enroll(planId: String) = v1.enroll(buildJsonObject { put("plan_id", planId) })

    override suspend fun unenroll(planId: String) = v1.unenroll(planId)

    override suspend fun progress(planId: String) = v1.progress(planId, FRESH)

    override suspend fun day(planId: String, dayNumber: Int) = v1.userPlanDay(planId, dayNumber, FRESH)

    override suspend fun completionStatus(planId: String) = v1.completionStatus(planId, FRESH)

    override suspend fun completeSubTask(subTaskId: String) {
        try {
            v1.completeSubTask(subTaskId)
        } catch (e: ValidationException) {
            // Completing is idempotent: the state the user wanted holds.
            if (e.statusCode != 409) throw e
        }
    }

    override suspend fun completeTask(taskId: String) = v1.completeTask(taskId)

    override suspend fun deleteTask(taskId: String) = v1.deleteTask(taskId)
}
