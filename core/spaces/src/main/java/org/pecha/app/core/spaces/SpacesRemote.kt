package org.pecha.app.core.spaces

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.ResponseBody
import retrofit2.Response
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.string
import org.pecha.app.core.network.RequestFlags
import org.pecha.app.core.network.v1KeysFromV2

/*
 * What the repositories need from the backend, as Flutter's datasources
 * give it: reads return the JSON as served (so the screen cache stores
 * exactly that), v2 practices come back in v1 key names, and failures throw
 * the `AppException` the error interceptor made. Fakes implement these
 * interfaces in tests.
 */

interface SpacesRemote {
    suspend fun profile(groupId: String, language: String): JsonObject

    suspend fun follow(groupId: String, type: GroupType)

    suspend fun unfollow(groupId: String, type: GroupType)

    /** Whether the caller follows (page) or has joined (community) the space. */
    suspend fun isMember(groupId: String, type: GroupType): Boolean

    /** `GET /api/v2/spaces`: communities only, as Flutter's Discover lists them. */
    suspend fun discover(language: String, skip: Int, limit: Int, search: String? = null, sort: SpaceSort? = null, includeJoined: Boolean = false): JsonObject

    suspend fun mySpaces(language: String, skip: Int, limit: Int): JsonObject

    suspend fun members(groupId: String, skip: Int, limit: Int): JsonObject

    /** Throws an `AuthorizationException` that [GroupJoinBan.of] reads when the caller was removed from the space. */
    suspend fun requestToJoin(groupId: String, message: String)

    /** In v1 key names. [types] null sends every type. */
    suspend fun practices(language: String, skip: Int, limit: Int, groupId: String? = null, includeUnfollowed: Boolean = false, types: List<GroupPracticeType>? = null): JsonObject

    suspend fun connectEvents(language: String, skip: Int, limit: Int, includeUnfollowed: Boolean, eventFormat: String? = null): JsonObject

    /** Today's public events, for the live rail. */
    suspend fun liveEvents(language: String, skip: Int = 0, limit: Int = 100): JsonObject

    suspend fun spaceEvents(groupId: String, language: String): JsonObject

    suspend fun event(eventId: String, language: String): JsonObject

    suspend fun participants(eventId: String, skip: Int, limit: Int): JsonObject

    /** Also switches an existing participation when [type] is set. */
    suspend fun attend(eventId: String, type: GroupEventParticipationType? = null)

    /** Already not attending counts as done. */
    suspend fun leave(eventId: String)

    suspend fun feed(language: String, skip: Int, limit: Int, includeUnfollowed: Boolean): JsonObject
}

interface PostsRemote {
    suspend fun permission(groupId: String): JsonObject

    suspend fun posts(groupId: String, skip: Int, limit: Int): JsonObject

    /** [translationLanguage] asks for the caption translated; null leaves the query out. */
    suspend fun post(postId: String, translationLanguage: String? = null): JsonObject

    suspend fun createPost(groupId: String, body: JsonObject): JsonObject

    /** The post when the server echoes it, else null; both mean success. */
    suspend fun updatePost(groupId: String, postId: String, caption: String, status: String): JsonObject?

    suspend fun updatePostMedia(groupId: String, postId: String, body: JsonObject): JsonObject?

    suspend fun updatePostLinks(groupId: String, postId: String, body: JsonObject): JsonObject?

    suspend fun deletePost(groupId: String, postId: String)

    suspend fun like(postId: String, liked: Boolean)

    suspend fun likers(postId: String, skip: Int, limit: Int): JsonObject

    suspend fun comments(postId: String, skip: Int, limit: Int): JsonObject

    /** The new comment. A blank [parentCommentId] is a top-level comment. */
    suspend fun createComment(postId: String, text: String, parentCommentId: String? = null): JsonObject

    suspend fun deleteComment(commentId: String)

    suspend fun likeComment(commentId: String, liked: Boolean)
}

interface AccumulatorsRemote {
    suspend fun list(groupId: String, skip: Int, limit: Int, language: String): JsonObject

    suspend fun detail(accumulatorId: String, language: String): JsonObject

    suspend fun delete(accumulatorId: String)

    suspend fun join(accumulatorId: String)

    suspend fun members(accumulatorId: String, skip: Int, limit: Int, sortBy: GroupAccumulatorMemberSort): JsonObject
}

private val FRESH = RequestFlags(noCache = true)

/** `true` as a query only when set; Flutter leaves these flags out rather than sending `false`. */
private fun Boolean.orNull(): Boolean? = if (this) true else null

class ApiSpacesRemote(private val v1: SpacesV1Api, private val v2: SpacesV2Api) : SpacesRemote {
    override suspend fun profile(groupId: String, language: String) = v1.profile(groupId, language, FRESH)

    override suspend fun follow(groupId: String, type: GroupType) = v1.follow(groupId, action(type))

    override suspend fun unfollow(groupId: String, type: GroupType) = v1.unfollow(groupId, action(type))

    override suspend fun isMember(groupId: String, type: GroupType): Boolean = try {
        v1.membership(if (type.isPage) "following" else "joined", groupId, skip = 0, limit = 20, FRESH)
        true
    } catch (_: NotFoundException) {
        false
    }

    override suspend fun discover(language: String, skip: Int, limit: Int, search: String?, sort: SpaceSort?, includeJoined: Boolean) = v2.spaces(
        language = language,
        spaceType = "COMMUNITY",
        skip = skip,
        limit = limit,
        search = search?.trim()?.ifEmpty { null },
        sortBy = sort?.apiValue,
        sortOrder = sort?.let { "desc" },
        includeJoined = includeJoined.orNull(),
        flags = FRESH,
    )

    override suspend fun mySpaces(language: String, skip: Int, limit: Int) = v1.mySpaces(language, skip, limit, FRESH)

    override suspend fun members(groupId: String, skip: Int, limit: Int) = v1.members(groupId, skip, limit, FRESH)

    override suspend fun requestToJoin(groupId: String, message: String) = v1.requestToJoin(groupId, buildJsonObject { put("message", message) })

    override suspend fun practices(language: String, skip: Int, limit: Int, groupId: String?, includeUnfollowed: Boolean, types: List<GroupPracticeType>?) =
        v1KeysFromV2(
            v2.practices(language, skip, limit, groupId, includeUnfollowed.orNull(), types?.map { it.name.lowercase() }, FRESH),
        ) as JsonObject

    override suspend fun connectEvents(language: String, skip: Int, limit: Int, includeUnfollowed: Boolean, eventFormat: String?) = v2.events(
        language = language,
        skip = skip,
        limit = limit,
        spaceId = null,
        includeUnfollowed = includeUnfollowed.orNull(),
        eventFormat = eventFormat,
        date = null,
        view = null,
        includeUnjoined = null,
        flags = FRESH,
    )

    override suspend fun liveEvents(language: String, skip: Int, limit: Int) = v2.events(
        language = language,
        skip = skip,
        limit = limit,
        spaceId = null,
        includeUnfollowed = true,
        eventFormat = null,
        date = "today",
        view = "public",
        includeUnjoined = true,
        flags = FRESH,
    )

    override suspend fun spaceEvents(groupId: String, language: String) = v2.events(
        language = language,
        skip = null,
        limit = null,
        spaceId = groupId,
        includeUnfollowed = null,
        eventFormat = null,
        date = null,
        view = null,
        includeUnjoined = null,
        flags = FRESH,
    )

    override suspend fun event(eventId: String, language: String) = v2.event(eventId, language.ifEmpty { null }, FRESH)

    override suspend fun participants(eventId: String, skip: Int, limit: Int) = v2.participants(eventId, skip, limit, FRESH)

    override suspend fun attend(eventId: String, type: GroupEventParticipationType?) {
        if (type == null) v2.attend(eventId) else v2.attendAs(eventId, buildJsonObject { put("participation_type", type.apiValue) })
    }

    override suspend fun leave(eventId: String) {
        try {
            v2.leave(eventId)
        } catch (e: NotFoundException) {
            // Leaving twice, or from a second device: the server says so with a 404.
            if (NOT_ATTENDING !in e.message) throw e
        }
    }

    override suspend fun feed(language: String, skip: Int, limit: Int, includeUnfollowed: Boolean) =
        v1.feed(skip, limit, language, includeUnfollowed.orNull(), FRESH)

    private fun action(type: GroupType) = if (type.isPage) "follow" else "join"

    private companion object {
        const val NOT_ATTENDING = "You have not joined event"
    }
}

class ApiPostsRemote(private val v1: SpacesV1Api) : PostsRemote {
    override suspend fun permission(groupId: String) = v1.postPermission(groupId, FRESH)

    override suspend fun posts(groupId: String, skip: Int, limit: Int) = v1.posts(groupId, skip, limit, FRESH)

    override suspend fun post(postId: String, translationLanguage: String?) = v1.post(postId, translationLanguage, FRESH)

    override suspend fun createPost(groupId: String, body: JsonObject) = v1.createPost(groupId, body)

    override suspend fun updatePost(groupId: String, postId: String, caption: String, status: String) =
        v1.updatePost(
            groupId,
            postId,
            buildJsonObject {
                put("caption", caption)
                put("status", status)
            },
        ).echoedPost()

    override suspend fun updatePostMedia(groupId: String, postId: String, body: JsonObject) = v1.updatePostMedia(groupId, postId, body).echoedPost()

    override suspend fun updatePostLinks(groupId: String, postId: String, body: JsonObject) = v1.updatePostLinks(groupId, postId, body).echoedPost()

    override suspend fun deletePost(groupId: String, postId: String) = v1.deletePost(groupId, postId)

    override suspend fun like(postId: String, liked: Boolean) = if (liked) v1.likePost(postId) else v1.unlikePost(postId)

    override suspend fun likers(postId: String, skip: Int, limit: Int) = v1.likers(postId, skip, limit, FRESH)

    override suspend fun comments(postId: String, skip: Int, limit: Int) = v1.comments(postId, skip, limit, FRESH)

    override suspend fun createComment(postId: String, text: String, parentCommentId: String?): JsonObject {
        val body = buildJsonObject {
            put("text", text)
            if (!parentCommentId.isNullOrBlank()) put("parent_comment_id", JsonPrimitive(parentCommentId))
        }
        val answer = v1.createComment(postId, body)
        return answer.obj("comment") ?: answer
    }

    override suspend fun deleteComment(commentId: String) = v1.deleteComment(commentId)

    override suspend fun likeComment(commentId: String, liked: Boolean) = if (liked) v1.likeComment(commentId) else v1.unlikeComment(commentId)

    /** Update calls may echo the post or answer with an empty body; anything but a post is "no echo". */
    private fun Response<ResponseBody>.echoedPost(): JsonObject? {
        val text = body()?.use { it.string() }?.takeIf { it.isNotBlank() } ?: return null
        val post = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        return post?.takeIf { it.string("id") != null }
    }
}

class ApiAccumulatorsRemote(private val v1: SpacesV1Api) : AccumulatorsRemote {
    override suspend fun list(groupId: String, skip: Int, limit: Int, language: String) = v1.accumulators(groupId, skip, limit, language, FRESH)

    override suspend fun detail(accumulatorId: String, language: String) = v1.accumulator(accumulatorId, language, FRESH)

    override suspend fun delete(accumulatorId: String) = v1.deleteAccumulator(accumulatorId)

    override suspend fun join(accumulatorId: String) = v1.joinAccumulator(accumulatorId)

    override suspend fun members(accumulatorId: String, skip: Int, limit: Int, sortBy: GroupAccumulatorMemberSort) =
        v1.accumulatorMembers(accumulatorId, skip, limit, sortBy.name.lowercase(), FRESH)
}
