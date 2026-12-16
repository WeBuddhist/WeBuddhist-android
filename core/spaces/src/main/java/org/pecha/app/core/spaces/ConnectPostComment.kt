package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * Comments on a post and the people who liked it. Ported from Flutter
 * `connect/data/models/connect_post_comment_model.dart`,
 * `connect_post_liker_model.dart` and their entities (WeBuddhist-app
 * d3a07e671); checked against v1 `GroupPostCommentDTO` and `PostLikerDTO`.
 */

data class ConnectPostCommentUser(
    val firstName: String? = null,
    val lastName: String? = null,
    /** The name the user picked in Edit profile (`display_name`); null when they have not picked one. */
    val userDisplayName: String? = null,
    val email: String,
    val avatarUrl: String? = null,
) {
    /** The display name as typed, then first and last name, then the email's local part, then "User". */
    val displayName: String
        get() {
            userDisplayName?.trim()?.ifEmpty { null }?.let { return it }
            val names = listOfNotNull(firstName, lastName).map { it.trim() }.filter { it.isNotEmpty() }.map(::titleCase)
            if (names.isNotEmpty()) return names.joinToString(" ")
            val local = email.substringBefore('@').trim()
            return if (local.isNotEmpty()) titleCase(local) else "User"
        }

    val mentionHandle: String get() = email.substringBefore('@').trim().lowercase().ifEmpty { "user" }

    private companion object {
        /** First letter upper case, the rest lower, as Flutter's `_titleCase`. */
        fun titleCase(value: String) = value.take(1).uppercase() + value.drop(1).lowercase()
    }
}

data class ConnectPostComment(
    val id: String,
    val postId: String,
    val parentCommentId: String? = null,
    val user: ConnectPostCommentUser,
    val text: String,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
    val likeCount: Int = 0,
    val likedByMe: Boolean = false,
) {
    val isReply get() = !parentCommentId.isNullOrBlank()
}

data class ConnectPostCommentsPage(val comments: List<ConnectPostComment>, val skip: Int, val limit: Int, val total: Int) {
    val hasMore get() = skip + comments.size < total
}

fun parseConnectPostComment(json: JsonObject): ConnectPostComment {
    val user = json.obj("user")?.let {
        ConnectPostCommentUser(
            firstName = it.string("first_name"),
            lastName = it.string("last_name"),
            userDisplayName = it.string("display_name"),
            email = it.string("email").orEmpty(),
            avatarUrl = it.string("avatar_url"),
        )
    } ?: ConnectPostCommentUser(email = json.string("user_email").orEmpty())
    return ConnectPostComment(
        id = json.string("id").orEmpty(),
        postId = json.string("post_id").orEmpty(),
        parentCommentId = json.string("parent_comment_id"),
        user = user,
        text = json.string("text").orEmpty(),
        createdAt = json.instant("created_at"),
        updatedAt = json.instant("updated_at"),
        likeCount = json.int("like_count") ?: 0,
        likedByMe = json.bool("liked_by_me") ?: false,
    )
}

/** `{comments, skip, limit, total}`; a missing limit or total is the page's size. */
fun parseConnectPostCommentsPage(json: JsonObject): ConnectPostCommentsPage {
    val comments = json.objects("comments").map(::parseConnectPostComment)
    return ConnectPostCommentsPage(comments, json.int("skip") ?: 0, json.int("limit") ?: comments.size, json.int("total") ?: comments.size)
}

data class ConnectPostLiker(val userId: String, val user: ConnectPostCommentUser, val createdAt: Instant? = null)

data class ConnectPostLikersPage(val likers: List<ConnectPostLiker>, val skip: Int, val limit: Int, val total: Int) {
    val hasMore get() = skip + likers.size < total
}

/** The reply's `user_email` is left out on purpose: a likes list must not show any part of someone's email. */
fun parseConnectPostLiker(json: JsonObject) = ConnectPostLiker(
    userId = json.string("user_id").orEmpty(),
    user = ConnectPostCommentUser(
        firstName = json.string("first_name"),
        lastName = json.string("last_name"),
        userDisplayName = json.string("display_name"),
        email = "",
        avatarUrl = json.string("avatar_url"),
    ),
    createdAt = json.instant("created_at"),
)

/** `{likes, skip, limit, total}`; a missing limit or total is the page's size. */
fun parseConnectPostLikersPage(json: JsonObject): ConnectPostLikersPage {
    val likers = json.objects("likes").map(::parseConnectPostLiker)
    return ConnectPostLikersPage(likers, json.int("skip") ?: 0, json.int("limit") ?: likers.size, json.int("total") ?: likers.size)
}
