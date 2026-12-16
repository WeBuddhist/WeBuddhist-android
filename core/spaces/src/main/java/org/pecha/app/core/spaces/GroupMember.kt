package org.pecha.app.core.spaces

import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.int
import org.pecha.app.core.json.nonBlank
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.visibleUserName

/**
 * Space membership roles as the backend sends them (`AuthorGroupMemberRole`):
 * `OWNER`, `ADMIN`, `AUTHOR`, `VIEWER`. The members list and
 * `GET /users/me/permission/{groupId}` both use them. Ported from Flutter
 * `GroupMemberRole`.
 */
object GroupMemberRole {
    const val OWNER = "OWNER"
    const val ADMIN = "ADMIN"
    const val AUTHOR = "AUTHOR"

    /** Upper-cased and trimmed, or null when missing or blank. */
    fun normalize(role: String?): String? = role?.trim()?.uppercase()?.ifEmpty { null }

    fun isOwner(role: String?) = normalize(role) == OWNER

    /** Owners and admins manage the space: they see admin controls and cannot be removed by another admin. */
    fun isAdminTier(role: String?) = normalize(role).let { it == OWNER || it == ADMIN }

    /** Owners, admins and authors may create and edit the space's content (the backend's `require_can_create_content`). */
    fun canCreateContent(role: String?) = isAdminTier(role) || normalize(role) == AUTHOR
}

data class GroupMember(
    val userId: String = "",
    val username: String,
    val fullname: String,
    /** The name the user picked in Edit profile (`display_name`). */
    val userDisplayName: String? = null,
    val avatarUrl: String? = null,
    /** See [GroupMemberRole]. */
    val role: String? = null,
) {
    /** The display name, then the full name, then the username. */
    val displayName get() = visibleUserName(userDisplayName, fullname, username)

    val isAdmin get() = GroupMemberRole.isAdminTier(role)

    val isOwner get() = GroupMemberRole.isOwner(role)

    /** An admin can remove a regular member once the list carries their id. */
    val canBeRemovedByAdmin get() = userId.isNotBlank() && !isAdmin
}

data class GroupMembersPage(val members: List<GroupMember>, val skip: Int, val limit: Int, val totalMembers: Int) {
    val hasMore get() = skip + members.size < totalMembers
}

/** One row of `GET /author/groups/{id}/members` (`AuthorGroupMemberProfileDTO`). */
fun parseGroupMember(json: JsonObject) = GroupMember(
    userId = json.string("user_id").orEmpty(),
    username = json.string("username").orEmpty(),
    fullname = json.string("fullname").orEmpty(),
    userDisplayName = json.nonBlank("display_name"),
    // Blank avatars are none; the URL itself is kept as sent.
    avatarUrl = json.string("avatar_url")?.takeIf { it.isNotBlank() },
    role = json.nonBlank("role"),
)

/** `{list, skip, limit, total_members}`. */
fun parseGroupMembersPage(json: JsonObject) = GroupMembersPage(
    members = json.objects("list").map(::parseGroupMember),
    skip = json.int("skip") ?: 0,
    limit = json.int("limit") ?: 0,
    totalMembers = json.int("total_members") ?: 0,
)
