package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.AuthorizationFailure
import org.pecha.app.core.error.Failure
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.objects

/*
 * Lists of spaces, and a refused join request. Ported from Flutter
 * `connect/domain/entities/discover_groups_page.dart`, `space_sort.dart`,
 * `ConnectRemoteDatasource.parseGroupsPage` and `groupJoinBan` in
 * `group_profile_remote_datasource.dart` (WeBuddhist-app d3a07e671).
 */

/** Order of the spaces list, as offered under "Looking for". */
enum class SpaceSort(
    /** `sort_by` on `GET /api/v2/spaces`; always sent with `sort_order=desc`. */
    val apiValue: String,
) {
    POPULAR("member_count"),
    NEWLY_ADDED("created_at"),
    MOST_ACTIVE("updated_at"),
}

data class GroupsPage(val groups: List<GroupProfile>, val skip: Int, val limit: Int, val total: Int) {
    val hasMore get() = skip + groups.size < total
}

/**
 * A page of spaces: v2 `/spaces` lists `spaces`, the v1 joined list says
 * `groups`. Missing counts fall back to what was asked and what came.
 */
fun parseGroupsPage(json: JsonObject, skip: Int, limit: Int, language: String? = null): GroupsPage {
    val groups = json.objects("spaces").ifEmpty { json.objects("groups") }.map { parseGroupProfile(it, language) }
    return GroupsPage(groups, json.int("skip") ?: skip, json.int("limit") ?: limit, json.int("total") ?: groups.size)
}

/**
 * A join request refused because the person was removed from the space
 * (`403 {detail: {error: "GROUP_BANNED", expires_at}}`). [expiresAt] is null
 * when the server gave no end date.
 */
data class GroupJoinBan(val expiresAt: Instant?) {
    companion object {
        const val CODE = "GROUP_BANNED"

        /** The ban in [error], or null for every other refusal so the caller keeps the generic error. */
        fun of(error: Throwable): GroupJoinBan? {
            val refused = error as? AuthorizationException ?: return null
            return of(refused.code, refused.detail)
        }

        /** The ban in a repository's [failure], as [of] reads an exception. */
        fun of(failure: Failure): GroupJoinBan? {
            val refused = failure as? AuthorizationFailure ?: return null
            return of(refused.code, refused.detail)
        }

        private fun of(code: String?, detail: JsonObject?): GroupJoinBan? =
            if (code?.trim()?.uppercase() == CODE) GroupJoinBan(detail?.instant("expires_at")) else null
    }
}
