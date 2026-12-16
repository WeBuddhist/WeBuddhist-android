package org.pecha.app.core.practice

import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.network.RequestFlags
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/*
 * Routine and bookmark endpoints, as Flutter's `RoutineRemoteDatasource`
 * and `BookmarkRemoteDatasource` call them (WeBuddhist-app d3a07e671), on
 * `@ApiV1`. Reads pass `RequestFlags(noCache = true)`: the stored copy is
 * the screen cache, not the HTTP cache. A null `@Query` is left out.
 */
interface PracticeV1Api {
    // Routine

    @GET("users/me/routine")
    suspend fun userRoutine(
        @Query("language") language: String,
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("users/me/routine/info")
    suspend fun routineInfo(@Tag flags: RequestFlags): JsonObject

    /** Creates the routine with its first time block. */
    @POST("routines")
    suspend fun createRoutine(@Body body: JsonObject): JsonObject

    @POST("routines/{routineId}/time-blocks")
    suspend fun createTimeBlock(@Path("routineId") routineId: String, @Body body: JsonObject): JsonObject

    @PUT("routines/{routineId}/time-blocks/{timeBlockId}")
    suspend fun updateTimeBlock(
        @Path("routineId") routineId: String,
        @Path("timeBlockId") timeBlockId: String,
        @Body body: JsonObject,
    ): JsonObject

    @DELETE("routines/{routineId}/time-blocks/{timeBlockId}")
    suspend fun deleteTimeBlock(@Path("routineId") routineId: String, @Path("timeBlockId") timeBlockId: String)

    // Bookmarks

    /** `{type, source_id, name?}`. */
    @POST("users/me/bookmarks")
    suspend fun createBookmark(@Body body: JsonObject)

    @GET("users/me/bookmarks")
    suspend fun bookmarks(
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Query("language") language: String?,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("users/me/bookmarks/exists")
    suspend fun bookmarkExists(@Query("source_id") sourceId: String, @Query("type") type: String?, @Tag flags: RequestFlags): JsonObject

    @DELETE("users/me/bookmarks/{bookmarkId}")
    suspend fun deleteBookmark(@Path("bookmarkId") bookmarkId: String)
}
