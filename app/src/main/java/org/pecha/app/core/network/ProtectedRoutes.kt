package org.pecha.app.core.network

/**
 * Which requests carry the bearer token. Ported from Flutter
 * `lib/core/config/protected_routes.dart`, list for list.
 *
 * Paths are written as Flutter's Dio saw them: relative to `/api/v1`, with v2
 * paths under [V2] (`/../v2/spaces`, which Dio resolved to `/api/v2/spaces`).
 * [apiPath] turns a real request path into that form.
 *
 * - [paths]: always send the token (a missing one is logged, the request
 *   still goes).
 * - [optionalPaths]: send it when there is one, so signed-in users get a
 *   personalised answer and guests an anonymous one.
 *
 * A `{param}` segment matches any segment; a trailing `/` makes the pattern
 * a prefix.
 */
object ProtectedRoutes {
    const val V2 = "/../v2"

    val paths = listOf(
        "/users/info",
        "/users/upload",
        "/users/username",
        "/users/me",
        "/users/me/", // every /users/me/* path
        "/users/me/push-devices",
        "/auth/firebase-token", // Firebase custom token for live signals
        "/users/me/plans",
        "/users/me/plans/{planId}",
        "/users/me/plans/{planId}/",
        "/users/me/tasks",
        "/users/me/tasks/{taskId}/complete",
        "/users/me/sub-tasks",
        "/users/me/sub-tasks/{subTaskId}/complete",
        "/users/me/task/{taskId}",
        "/users/me/plan/{planId}/days/{dayNumber}",
        "/users/me/plan/{planId}/days/{dayNumber}/content",
        "/chat/",
        "$V2/chat/",
        "$V2/chant-collections",
        "$V2/chant-collections/",
        "/timers",
        "/timers/",
        "/routines",
        "/routines/{routineId}/time-blocks",
        "/routines/{routineId}/time-blocks/{timeBlockId}",
        "/users/me/routine",
        "/users/me/series",
        "/accumulators/",
        "/group-accumulators/",
        "$V2/mantras/",
        "$V2/mala-skins",
        "$V2/users/me/mantras/",
        "$V2/accumulations",
        "$V2/accumulations/",
        "$V2/mantras",
        "/author/groups/{groupId}/join",
        "/author/groups/{groupId}/follow",
        "$V2/events/{eventId}/participants",
        "$V2/events/{eventId}/participants/me",
        "/groups/author/posts/{postId}/likes",
        "/groups/author/posts/{postId}/likes/users",
        "/groups/author/comments/{commentId}",
        "/groups/author/comments/{commentId}/likes",
        "/verse-of-day/{verseId}/likes",
        "/verse-of-day/{verseId}/likes/users",
        "/verse-of-day/comments/{commentId}",
        "/verse-of-day/comments/{commentId}/likes",
        "/cms/",
        "/groups/{groupId}/reports",
        "/groups/{groupId}/reports/{reportId}/resolve",
        "/feedback",
        "$V2/feed",
        "$V2/media/uploads",
        "$V2/spaces/{spaceId}/status",
        "$V2/spaces/{spaceId}/mala-requests/",
        "$V2/users/me/notification-preferences/spaces/{spaceId}",
        "/text-requests",
        "$V2/posts/{postId}/likes",
        "$V2/posts/{postId}/saved",
        "$V2/posts/{postId}/reports",
        "$V2/posts/{postId}/not-interested",
        "$V2/comments/{commentId}",
        "$V2/comments/{commentId}/reports",
        "$V2/users/me/saved-reels",
        "$V2/spaces/{spaceId}/join",
        "/plans/{planId}",
        "/plans/{planId}/days/{dayNumber}",
    )

    val optionalPaths = listOf(
        "/share/track",
        "/plans/{planId}/days",
        "/poems",
        "/verse-of-day/today",
        "/verse-of-day/{verseId}/comments",
        "/verse-of-day/{verseId}/comments/{commentId}",
        "/series",
        "/series/{id}",
        "/series/featured",
        "/author/groups",
        "$V2/spaces",
        "$V2/spaces/{spaceId}",
        "$V2/spaces/{spaceId}/social-links",
        "$V2/spaces/practices",
        "/author/groups/",
        "$V2/events",
        "$V2/events/{eventId}",
        "/events/today",
        "/groups/author/posts",
        "/groups/author/{groupId}/posts",
        "/groups/author/posts/{postId}",
        "/groups/author/posts/{postId}/comments",
        "/author/groups/feeds",
        "$V2/spaces/feed",
        "$V2/feed/reels",
        "$V2/posts",
        "$V2/posts/{postId}",
        "$V2/posts/{postId}/comments",
    )

    fun isProtected(path: String): Boolean = paths.any { matches(path, it) }

    fun isOptional(path: String): Boolean = optionalPaths.any { matches(path, it) }

    /**
     * A request's URL path in the form the lists use: `/api/v1/users/me` →
     * `/users/me`, `/api/v2/spaces` → `/../v2/spaces`. Null for anything
     * outside the API (the library server, other hosts).
     */
    fun apiPath(urlPath: String): String? = when {
        urlPath.startsWith("/api/v1/") || urlPath == "/api/v1" -> urlPath.removePrefix("/api/v1")
        urlPath.startsWith("/api/v2/") || urlPath == "/api/v2" -> V2 + urlPath.removePrefix("/api/v2")
        else -> null
    }

    private fun matches(path: String, pattern: String): Boolean {
        val prefix = pattern.endsWith("/")
        val pathSegments = path.split('/').filter { it.isNotEmpty() }
        val patternSegments = pattern.removeSuffix("/").split('/').filter { it.isNotEmpty() }
        if (prefix) {
            if (pathSegments.size < patternSegments.size) return false
        } else if (pathSegments.size != patternSegments.size) {
            return false
        }
        return patternSegments.indices.all { i ->
            val p = patternSegments[i]
            (p.startsWith('{') && p.endsWith('}')) || p == pathSegments[i]
        }
    }
}
