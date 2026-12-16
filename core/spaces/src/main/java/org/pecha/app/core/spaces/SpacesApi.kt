package org.pecha.app.core.spaces

import kotlinx.serialization.json.JsonObject
import okhttp3.ResponseBody
import org.pecha.app.core.network.RequestFlags
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/*
 * The endpoints the space, post and accumulator repositories call, as
 * Flutter's `GroupProfileRemoteDatasource`, `GroupPostRemoteDatasource`,
 * `GroupAccumulatorRemoteDatasource` and `ConnectRemoteDatasource` call them
 * (WeBuddhist-app d3a07e671). Reads pass `RequestFlags(noCache = true)`, as
 * Flutter's do: counts and join state change on every tap. A null `@Query`
 * is left out of the URL.
 */

/** v1, on `@ApiV1` (`…/api/v1/`). */
interface SpacesV1Api {
    // Spaces

    @GET("author/groups/{groupId}")
    suspend fun profile(@Path("groupId") groupId: String, @Query("language") language: String, @Tag flags: RequestFlags): JsonObject

    /** [action] is `follow` for a page, `join` for a community. */
    @POST("author/groups/{groupId}/{action}")
    suspend fun follow(@Path("groupId") groupId: String, @Path("action") action: String)

    @DELETE("author/groups/{groupId}/{action}")
    suspend fun unfollow(@Path("groupId") groupId: String, @Path("action") action: String)

    /** [list] is `following` for pages, `joined` for communities. A 404 means "not in it". */
    @GET("users/me/{list}/author/groups")
    suspend fun membership(
        @Path("list") list: String,
        @Query("group_id") groupId: String,
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("users/me/joined/author/groups")
    suspend fun mySpaces(@Query("language") language: String, @Query("skip") skip: Int, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonObject

    @GET("author/groups/{groupId}/members")
    suspend fun members(@Path("groupId") groupId: String, @Query("skip") skip: Int, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonObject

    /** `{message}`. */
    @POST("author/groups/{groupId}/join-requests")
    suspend fun requestToJoin(@Path("groupId") groupId: String, @Body body: JsonObject)

    @GET("author/groups/feeds")
    suspend fun feed(
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Query("language") language: String,
        @Query("include_unfollowed") includeUnfollowed: Boolean?,
        @Tag flags: RequestFlags,
    ): JsonObject

    // Posts

    @GET("users/me/permission/{groupId}")
    suspend fun postPermission(@Path("groupId") groupId: String, @Tag flags: RequestFlags): JsonObject

    @GET("groups/author/{groupId}/posts")
    suspend fun posts(@Path("groupId") groupId: String, @Query("skip") skip: Int, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonObject

    @GET("groups/author/posts/{postId}")
    suspend fun post(@Path("postId") postId: String, @Query("translation_language") translationLanguage: String?, @Tag flags: RequestFlags): JsonObject

    @POST("cms/author/groups/{groupId}/posts")
    suspend fun createPost(@Path("groupId") groupId: String, @Body body: JsonObject): JsonObject

    /** `{caption, status}`. The three updates may echo the post or answer with an empty body, so they are read as text. */
    @PATCH("cms/author/groups/{groupId}/posts/{postId}")
    suspend fun updatePost(@Path("groupId") groupId: String, @Path("postId") postId: String, @Body body: JsonObject): Response<ResponseBody>

    /** `{media}`, the post's full media list. */
    @PUT("cms/author/groups/{groupId}/posts/{postId}/media")
    suspend fun updatePostMedia(@Path("groupId") groupId: String, @Path("postId") postId: String, @Body body: JsonObject): Response<ResponseBody>

    /** `{links}`, the post's full link list. */
    @PUT("cms/author/groups/{groupId}/posts/{postId}/links")
    suspend fun updatePostLinks(@Path("groupId") groupId: String, @Path("postId") postId: String, @Body body: JsonObject): Response<ResponseBody>

    @DELETE("cms/author/groups/{groupId}/posts/{postId}")
    suspend fun deletePost(@Path("groupId") groupId: String, @Path("postId") postId: String)

    @POST("groups/author/posts/{postId}/likes")
    suspend fun likePost(@Path("postId") postId: String)

    @DELETE("groups/author/posts/{postId}/likes")
    suspend fun unlikePost(@Path("postId") postId: String)

    @GET("groups/author/posts/{postId}/likes/users")
    suspend fun likers(@Path("postId") postId: String, @Query("skip") skip: Int, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonObject

    @GET("groups/author/posts/{postId}/comments")
    suspend fun comments(@Path("postId") postId: String, @Query("skip") skip: Int, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonObject

    /** `{text, parent_comment_id?}`; answers the comment, bare or as `{comment}`. */
    @POST("groups/author/posts/{postId}/comments")
    suspend fun createComment(@Path("postId") postId: String, @Body body: JsonObject): JsonObject

    @DELETE("groups/author/comments/{commentId}")
    suspend fun deleteComment(@Path("commentId") commentId: String)

    @POST("groups/author/comments/{commentId}/likes")
    suspend fun likeComment(@Path("commentId") commentId: String)

    @DELETE("groups/author/comments/{commentId}/likes")
    suspend fun unlikeComment(@Path("commentId") commentId: String)

    // Accumulators

    @GET("group-accumulators/{groupId}/accumulators")
    suspend fun accumulators(
        @Path("groupId") groupId: String,
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Query("language") language: String,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("group-accumulators/{accumulatorId}")
    suspend fun accumulator(@Path("accumulatorId") accumulatorId: String, @Query("language") language: String, @Tag flags: RequestFlags): JsonObject

    @DELETE("group-accumulators/{accumulatorId}")
    suspend fun deleteAccumulator(@Path("accumulatorId") accumulatorId: String)

    @POST("group-accumulators/{accumulatorId}/join")
    suspend fun joinAccumulator(@Path("accumulatorId") accumulatorId: String)

    /** [sortBy] is `today` or `total`. */
    @GET("group-accumulators/{accumulatorId}/members")
    suspend fun accumulatorMembers(
        @Path("accumulatorId") accumulatorId: String,
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Query("sort_by") sortBy: String,
        @Tag flags: RequestFlags,
    ): JsonObject
}

/** v2, on `@ApiV2` (`…/api/v2/`). Responses say `space` where v1 says `group`. */
interface SpacesV2Api {
    @GET("spaces")
    suspend fun spaces(
        @Query("language") language: String,
        @Query("space_type") spaceType: String,
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Query("search") search: String?,
        @Query("sort_by") sortBy: String?,
        @Query("sort_order") sortOrder: String?,
        @Query("include_joined") includeJoined: Boolean?,
        @Tag flags: RequestFlags,
    ): JsonObject

    /** [types] goes out repeated (`types=a&types=b`): the API refuses a comma list. */
    @GET("spaces/practices")
    suspend fun practices(
        @Query("language") language: String,
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Query("space_id") spaceId: String?,
        @Query("include_unfollowed") includeUnfollowed: Boolean?,
        @Query("types") types: List<String>?,
        @Tag flags: RequestFlags,
    ): JsonObject

    /** Every events list: the Connect tab's, today's live ones and one space's. */
    @GET("events")
    suspend fun events(
        @Query("language") language: String,
        @Query("skip") skip: Int?,
        @Query("limit") limit: Int?,
        @Query("space_id") spaceId: String?,
        @Query("include_unfollowed") includeUnfollowed: Boolean?,
        @Query("event_format") eventFormat: String?,
        @Query("date") date: String?,
        @Query("view") view: String?,
        @Query("include_unjoined") includeUnjoined: Boolean?,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("events/{eventId}")
    suspend fun event(@Path("eventId") eventId: String, @Query("language") language: String?, @Tag flags: RequestFlags): JsonObject

    @GET("events/{eventId}/participants")
    suspend fun participants(@Path("eventId") eventId: String, @Query("skip") skip: Int, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonObject

    /** Attend, without choosing how. */
    @POST("events/{eventId}/participants")
    suspend fun attend(@Path("eventId") eventId: String)

    /** `{participation_type}`: attend online or in person, or switch. */
    @POST("events/{eventId}/participants")
    suspend fun attendAs(@Path("eventId") eventId: String, @Body body: JsonObject)

    @DELETE("events/{eventId}/participants/me")
    suspend fun leave(@Path("eventId") eventId: String)
}
