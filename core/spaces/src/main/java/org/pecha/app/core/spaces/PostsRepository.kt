package org.pecha.app.core.spaces

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.PartialPostUpdateFailure
import org.pecha.app.core.error.outcome
import org.pecha.app.core.realtime.LiveSignals
import org.pecha.app.core.realtime.SignalChange
import org.pecha.app.core.realtime.SignalFields
import org.pecha.app.core.realtime.SignalPaths

/**
 * A space's posts, one post, its likes and comments, and what the caller
 * may do in the space. Ported from Flutter `GroupPostRepositoryImpl` and the
 * post parts of `ConnectRepositoryImpl` (WeBuddhist-app d3a07e671).
 *
 * First pages are [CachedResource]s kept per user; later pages, a single
 * post and every write go to the network.
 */
class PostsRepository(
    private val remote: PostsRemote,
    private val store: ScreenCacheStore,
    private val live: LiveSignals,
    private val currentUserId: () -> String?,
) {
    // Permission

    fun permission(groupId: String) = userResource(
        "group_post_permission",
        "",
        groupId,
        "Failed to load post permission",
        fetch = { remote.permission(groupId) },
        parse = ::parseGroupPostPermission,
    )

    fun watchPermission(groupId: String) = permission(groupId).watch()

    suspend fun refreshPermission(groupId: String) = permission(groupId).refresh()

    // A space's posts

    private fun posts(groupId: String) = userResource(
        "group_posts",
        "",
        groupId,
        "Failed to load group posts",
        fetch = { remote.posts(groupId, skip = 0, limit = FIRST_PAGE_LIMIT) },
        parse = ::parseConnectPostsPage,
    )

    suspend fun readStoredPosts(groupId: String): ConnectPostsPage? = posts(groupId).read()

    /** The first page of [FIRST_PAGE_LIMIT] refreshes the stored one; other pages come from the network. */
    suspend fun posts(groupId: String, skip: Int, limit: Int): Outcome<ConnectPostsPage> =
        if (skip == 0 && limit == FIRST_PAGE_LIMIT) {
            posts(groupId).refresh()
        } else {
            outcome("Failed to load group posts") { parseConnectPostsPage(remote.posts(groupId, skip, limit)) }
        }

    /** One post, its caption translated into [translationLanguage] when asked. */
    suspend fun post(postId: String, translationLanguage: String? = null) =
        outcome("Failed to load post") { parseConnectPost(remote.post(postId, translationLanguage)) }

    // Writing posts

    suspend fun createPost(groupId: String, request: CreateGroupPostRequest) =
        outcome("Failed to create post") { parseConnectPost(remote.createPost(groupId, request.toJson())) }

    suspend fun deletePost(groupId: String, postId: String) = outcome("Failed to delete post") { remote.deletePost(groupId, postId) }

    /**
     * Saves the parts given, in order: caption (with [status]), then media,
     * then links, each its own request, stopping at the first that fails.
     * Succeeds with the last post the server echoed, or null when none did.
     * When a later part fails after an earlier one was saved, the failure is
     * a [PartialPostUpdateFailure] saying which parts were.
     */
    suspend fun updatePost(
        groupId: String,
        postId: String,
        caption: String? = null,
        status: String = "PUBLISHED",
        media: List<GroupPostMediaRequest>? = null,
        links: List<GroupPostLinkRequest>? = null,
    ): Outcome<ConnectPost?> {
        var captionSaved = false
        var mediaSaved = false
        var linksSaved = false
        val result = outcome("Failed to update post") {
            var latest: JsonObject? = null
            if (caption != null) {
                latest = remote.updatePost(groupId, postId, caption, status) ?: latest
                captionSaved = true
            }
            if (media != null) {
                latest = remote.updatePostMedia(groupId, postId, buildJsonObject { put("media", mediaJson(media)) }) ?: latest
                mediaSaved = true
            }
            if (links != null) {
                latest = remote.updatePostLinks(groupId, postId, buildJsonObject { put("links", linksJson(links)) }) ?: latest
                linksSaved = true
            }
            latest?.let(::parseConnectPost)
        }
        if (result !is Outcome.Error || !(captionSaved || mediaSaved || linksSaved)) return result
        // A later request failed after earlier ones persisted: tell the caller what was kept.
        return Outcome.Error(PartialPostUpdateFailure(result.failure.message, captionSaved, mediaSaved, linksSaved))
    }

    // Likes

    suspend fun like(postId: String) = outcome("Failed to like post") { remote.like(postId, liked = true) }

    suspend fun unlike(postId: String) = outcome("Failed to unlike post") { remote.like(postId, liked = false) }

    suspend fun likers(postId: String, skip: Int, limit: Int) =
        outcome("Failed to load likes") { parseConnectPostLikersPage(remote.likers(postId, skip, limit)) }

    // Comments

    fun commentsFirstPage(postId: String) = userResource(
        "post_comments",
        "all",
        postId,
        "Failed to load comments",
        fetch = { remote.comments(postId, skip = 0, limit = FIRST_PAGE_LIMIT) },
        parse = ::parseConnectPostCommentsPage,
    )

    /**
     * Someone commented on the post (`groups/{group}/posts/{post}`
     * `comments_changed_at`). The paged comments list merges new ones in on
     * it; nothing comes while Firebase is signed out.
     */
    fun commentChanges(groupId: String, postId: String): Flow<SignalChange> =
        live.changes(SignalPaths.groupPost(groupId, postId), setOf(SignalFields.COMMENTS_CHANGED_AT))

    /** The first page of comments, fetched again whenever someone comments. */
    fun watchComments(groupId: String, postId: String): Flow<Outcome<ConnectPostCommentsPage>> {
        val comments = commentsFirstPage(postId)
        return channelFlow {
            launch { commentChanges(groupId, postId).collect { comments.refresh() } }
            comments.watch().collect { send(it) }
        }
    }

    suspend fun comments(postId: String, skip: Int, limit: Int): Outcome<ConnectPostCommentsPage> =
        if (skip == 0 && limit == FIRST_PAGE_LIMIT) {
            commentsFirstPage(postId).refresh()
        } else {
            outcome("Failed to load comments") { parseConnectPostCommentsPage(remote.comments(postId, skip, limit)) }
        }

    /** A reply when [parentCommentId] is set. */
    suspend fun comment(postId: String, text: String, parentCommentId: String? = null) =
        outcome("Failed to post comment") { parseConnectPostComment(remote.createComment(postId, text, parentCommentId)) }

    suspend fun deleteComment(commentId: String) = outcome("Failed to delete comment") { remote.deleteComment(commentId) }

    suspend fun likeComment(commentId: String) = outcome("Failed to like comment") { remote.likeComment(commentId, liked = true) }

    suspend fun unlikeComment(commentId: String) = outcome("Failed to unlike comment") { remote.likeComment(commentId, liked = false) }

    private fun <T : Any> userResource(
        screen: String,
        language: String,
        param: String,
        failureMessage: String,
        fetch: suspend () -> JsonElement,
        parse: (JsonObject) -> T,
    ) = CachedResource(
        store = store,
        key = ScreenCacheKey.user(screen, currentUserId(), language, params = listOf(param)),
        fetchJson = fetch,
        fromJson = { parse(it.jsonObject) },
        failureMessage = failureMessage,
    )

    companion object {
        /** The size of every stored first page; ask for later pages from `skip = page size`. */
        const val FIRST_PAGE_LIMIT = 20
    }
}
