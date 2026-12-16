package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * A space's post, as the feed, the space page and the post detail show it.
 * Ported from Flutter `connect/data/models/connect_post_model.dart` and
 * `domain/entities/connect_post.dart` (WeBuddhist-app d3a07e671); checked
 * against v1 `GroupPostDTO`.
 */

data class ConnectPostMedia(
    val id: String,
    val mediaType: String,
    val url: String,
    val thumbnailUrl: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Int? = null,
    val displayOrder: Int = 0,
    /** Storage key, sent back when a post's media list is edited. */
    val mediaKey: String? = null,
) {
    val isImage get() = mediaType.uppercase() == "IMAGE"
}

data class ConnectPostLink(
    val id: String,
    val type: String,
    val url: String,
    val label: String? = null,
    val displayOrder: Int = 0,
)

data class ConnectPost(
    val id: String,
    val groupId: String,
    val groupName: String = "",
    val groupAvatarUrl: String? = null,
    val caption: String,
    val status: String,
    val publishedAt: Instant? = null,
    /** Sorted by display order. */
    val media: List<ConnectPostMedia> = emptyList(),
    /** Sorted by display order. */
    val links: List<ConnectPostLink> = emptyList(),
    val creatorName: String,
    val creatorImageUrl: String? = null,
    val likeCount: Int = 0,
    val commentCount: Int = 0,
    val shareCount: Int = 0,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
    val likedByMe: Boolean = false,
)

data class ConnectPostsPage(val posts: List<ConnectPost>, val skip: Int, val limit: Int, val total: Int) {
    val hasMore get() = skip + posts.size < total
}

fun parseConnectPost(json: JsonObject) = ConnectPost(
    id = json.string("id").orEmpty(),
    groupId = json.string("group_id").orEmpty(),
    groupName = json.string("group_name").orEmpty(),
    groupAvatarUrl = json.string("group_avatar_url"),
    caption = json.string("caption").orEmpty(),
    status = json.string("status").orEmpty(),
    publishedAt = json.instant("published_at"),
    media = json.objects("media").map {
        ConnectPostMedia(
            id = it.string("id").orEmpty(),
            mediaType = it.string("media_type").orEmpty(),
            url = it.string("url").orEmpty(),
            thumbnailUrl = it.string("thumbnail_url"),
            width = it.int("width"),
            height = it.int("height"),
            durationMs = it.int("duration_ms"),
            displayOrder = it.int("display_order") ?: 0,
            mediaKey = it.string("media_key"),
        )
    }.sortedBy { it.displayOrder },
    links = json.objects("links").map {
        ConnectPostLink(
            id = it.string("id").orEmpty(),
            type = it.string("type").orEmpty(),
            url = it.string("url").orEmpty(),
            label = it.string("label"),
            displayOrder = it.int("display_order") ?: 0,
        )
    }.sortedBy { it.displayOrder },
    creatorName = json.string("creator_name").orEmpty(),
    creatorImageUrl = json.string("creator_image_url"),
    likeCount = json.int("like_count") ?: 0,
    commentCount = json.int("comment_count") ?: 0,
    shareCount = json.int("share_count") ?: 0,
    createdAt = json.instant("created_at"),
    updatedAt = json.instant("updated_at"),
    likedByMe = json.bool("liked_by_me") ?: false,
)

/** `{posts, skip, limit, total}`; a missing limit or total is the page's size. */
fun parseConnectPostsPage(json: JsonObject): ConnectPostsPage {
    val posts = json.objects("posts").map(::parseConnectPost)
    return ConnectPostsPage(posts, json.int("skip") ?: 0, json.int("limit") ?: posts.size, json.int("total") ?: posts.size)
}

/**
 * `GET /users/me/permission/{groupId}`: what the caller may do in a space.
 * Ported from Flutter `GroupPostPermission`.
 */
data class GroupPostPermission(
    val groupId: String,
    val hasPermission: Boolean = false,
    /** Gates the composer: [hasPermission] alone is not enough to post. */
    val canCreateContent: Boolean = false,
    val role: String? = null,
    val isSuperAdmin: Boolean = false,
    val authorId: String? = null,
) {
    /** `OWNER` or `ADMIN` in this space. A platform super-admin is not one here. */
    val isGroupAdmin get() = GroupMemberRole.isAdminTier(role)
}

fun parseGroupPostPermission(json: JsonObject) = GroupPostPermission(
    groupId = json.string("group_id").orEmpty(),
    hasPermission = json.bool("has_permission") ?: false,
    canCreateContent = json.bool("can_create_content") ?: false,
    role = json.string("role"),
    isSuperAdmin = json.bool("is_super_admin") ?: false,
    authorId = json.string("author_id"),
)
