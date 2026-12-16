package org.pecha.app.core.spaces

import kotlinx.serialization.json.JsonObject

/**
 * A [PostsRemote] the test scripts: each call answers from its `on…`
 * function (an empty object, or no echo, by default) and is recorded in
 * [calls] as `"name arg1 arg2"` before it answers. Throw from a function to
 * fail that call.
 */
class FakePostsRemote : PostsRemote {
    val calls = mutableListOf<String>()

    var onPermission: (groupId: String) -> JsonObject = { EMPTY }
    var onPosts: (groupId: String, skip: Int) -> JsonObject = { _, _ -> EMPTY }
    var onPost: (postId: String, translationLanguage: String?) -> JsonObject = { _, _ -> EMPTY }
    var onCreatePost: (groupId: String, body: JsonObject) -> JsonObject = { _, _ -> EMPTY }
    var onUpdatePost: (caption: String, status: String) -> JsonObject? = { _, _ -> null }
    var onUpdatePostMedia: (body: JsonObject) -> JsonObject? = { null }
    var onUpdatePostLinks: (body: JsonObject) -> JsonObject? = { null }
    var onDeletePost: (groupId: String, postId: String) -> Unit = { _, _ -> }
    var onLike: (postId: String, liked: Boolean) -> Unit = { _, _ -> }
    var onLikers: (postId: String, skip: Int) -> JsonObject = { _, _ -> EMPTY }
    var onComments: (postId: String, skip: Int) -> JsonObject = { _, _ -> EMPTY }
    var onCreateComment: (postId: String, text: String, parentCommentId: String?) -> JsonObject = { _, _, _ -> EMPTY }
    var onDeleteComment: (commentId: String) -> Unit = {}
    var onLikeComment: (commentId: String, liked: Boolean) -> Unit = { _, _ -> }

    private inline fun <T> call(vararg parts: Any?, answer: () -> T): T {
        calls += parts.joinToString(" ")
        return answer()
    }

    override suspend fun permission(groupId: String) = call("permission", groupId) { onPermission(groupId) }

    override suspend fun posts(groupId: String, skip: Int, limit: Int) = call("posts", groupId, skip, limit) { onPosts(groupId, skip) }

    override suspend fun post(postId: String, translationLanguage: String?) = call("post", postId, translationLanguage) { onPost(postId, translationLanguage) }

    override suspend fun createPost(groupId: String, body: JsonObject) = call("createPost", groupId) { onCreatePost(groupId, body) }

    override suspend fun updatePost(groupId: String, postId: String, caption: String, status: String) =
        call("updatePost", groupId, postId) { onUpdatePost(caption, status) }

    override suspend fun updatePostMedia(groupId: String, postId: String, body: JsonObject) =
        call("updatePostMedia", groupId, postId) { onUpdatePostMedia(body) }

    override suspend fun updatePostLinks(groupId: String, postId: String, body: JsonObject) =
        call("updatePostLinks", groupId, postId) { onUpdatePostLinks(body) }

    override suspend fun deletePost(groupId: String, postId: String) = call("deletePost", groupId, postId) { onDeletePost(groupId, postId) }

    override suspend fun like(postId: String, liked: Boolean) = call("like", postId, liked) { onLike(postId, liked) }

    override suspend fun likers(postId: String, skip: Int, limit: Int) = call("likers", postId, skip, limit) { onLikers(postId, skip) }

    override suspend fun comments(postId: String, skip: Int, limit: Int) = call("comments", postId, skip, limit) { onComments(postId, skip) }

    override suspend fun createComment(postId: String, text: String, parentCommentId: String?) =
        call("createComment", postId, parentCommentId) { onCreateComment(postId, text, parentCommentId) }

    override suspend fun deleteComment(commentId: String) = call("deleteComment", commentId) { onDeleteComment(commentId) }

    override suspend fun likeComment(commentId: String, liked: Boolean) = call("likeComment", commentId, liked) { onLikeComment(commentId, liked) }

    private companion object {
        val EMPTY = JsonObject(emptyMap())
    }
}
