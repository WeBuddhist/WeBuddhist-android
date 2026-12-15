package org.pecha.app.core.navigation

/**
 * Every route of the app, by the path Flutter's go_router uses
 * (`lib/core/config/router/app_routes.dart` and `app_router.dart`), so a
 * link, a pending route or a push payload means the same in both apps.
 *
 * A route is a pattern (`/home/series/:id`); a *location* is a concrete
 * path (`/home/series/42`). The guard works on patterns, as go_router's
 * `state.fullPath` does.
 */
object AppRoutes {
    // Core
    const val SPLASH = "/splash"
    const val ONBOARDING = "/onboarding"
    const val LOGIN = "/login"
    const val GET_APP = "/get-app"
    const val OPEN = "/open"

    // Main
    const val HOME = "/home"
    const val PRACTICE = "/practice"
    const val MORE = "/more"
    const val SETTINGS = "/settings"
    const val PROFILE = "/profile"
    const val ABOUT = "/about"
    const val LEGAL = "/legal"
    const val TERMS_OF_SERVICE = "/terms-of-service"
    const val PRIVACY_POLICY = "/privacy-policy"
    const val NOTIFICATIONS = "/notifications"
    const val DELETE_ACCOUNT = "/delete-account"
    const val MALA = "/mala"
    const val GROUP_CHAT = "/groups/:groupId/chat"
    const val GROUP_EVENT = "/home/events/:eventId"
    const val READER = "/reader"
    const val PLAN_TEXT = "/plan-text"
    const val TIMERS = "/home/timers"
    const val CALENDAR = "/home/calendar"

    fun groupChatPath(groupId: String) = "/groups/$groupId/chat"

    const val PRACTICE_MY_PRACTICES = "$PRACTICE/my-practices"
    const val POEMS = "$HOME/poems"

    /**
     * Query naming where a space or event page was opened from, for its
     * `group_viewed` / `group_event_viewed` event. Not used for navigation.
     */
    const val SOURCE_QUERY = "from"

    /** `/home/events/{eventId}`, with where it was opened from. [eventId] goes in as given: encode it first. */
    fun groupEventPath(eventId: String, source: String? = null) = withQuery("$HOME/events/$eventId", SOURCE_QUERY to source)

    /** `/home/group/{groupId}`, with where it was opened from. [groupId] goes in as given: encode it first. */
    fun groupProfilePath(groupId: String, source: String? = null) = withQuery("$HOME/group/$groupId", SOURCE_QUERY to source)

    /** [path] with the non-null [params], query-encoded. */
    fun withQuery(path: String, vararg params: Pair<String, String?>): String {
        val query = params.filter { it.second != null }.joinToString("&") { (k, v) -> "$k=${java.net.URLEncoder.encode(v, "UTF-8")}" }
        return if (query.isEmpty()) path else "$path?$query"
    }

    /** Routes that need no session at all. Exact match. */
    val publicRoutes = setOf(SPLASH, LOGIN, GET_APP, OPEN)

    /** Routes a guest may open. Prefix match: every sub-path inherits access. */
    val guestAccessibleRoutes = setOf(
        OPEN, GET_APP, HOME, MORE, SETTINGS, ABOUT, LEGAL, TERMS_OF_SERVICE, PRIVACY_POLICY,
        PRACTICE, "$PRACTICE/my-practices", "$PRACTICE/plans/preview", READER, NOTIFICATIONS, PLAN_TEXT,
    )

    /**
     * Login-gated routes under a guest-accessible prefix, checked first.
     * Timers load only for a signed-in user.
     */
    val guestBlockedRoutes = setOf(TIMERS)

    fun isPublic(path: String) = path in publicRoutes

    fun isGuestAccessible(path: String): Boolean {
        if (isPublic(path)) return true
        if (guestBlockedRoutes.any { matches(path, it) }) return false
        return guestAccessibleRoutes.any { matches(path, it) }
    }

    private fun matches(path: String, route: String) = path == route || path.startsWith("$route/")

    /**
     * Where a route draws. [Shell] pages share the bottom bar; [Root] pages
     * cover it (Flutter: top-level routes, and shell routes with
     * `parentNavigatorKey: rootNavigatorKey`).
     */
    enum class Layer { Shell, Root }

    /** A route: its pattern, Flutter's route name, and where it draws. */
    data class Route(val pattern: String, val name: String, val layer: Layer)

    private fun root(pattern: String, name: String) = Route(pattern, name, Layer.Root)
    private fun shell(pattern: String, name: String) = Route(pattern, name, Layer.Shell)

    /** Flutter's route table (`app_router.dart`), minus the redirect-only links (`/open/...`, `/get-app`), which come with deep links. */
    val all: List<Route> = listOf(
        root(SPLASH, "splash"),
        root(LOGIN, "login"),
        root(ONBOARDING, "onboarding"),
        root("/chats", "chats"),
        root("/direct-chat/:roomId", "direct-chat"),
        root("/help-contact", "help-contact"),
        root(GROUP_CHAT, "group-chat"),
        root(MALA, "mala"),
        root(PRACTICE, "practice"),
        root("$PRACTICE/my-practices", "my-practices"),
        root("$PRACTICE/edit-routine", "edit-routine"),
        root("$PRACTICE/edit-routine/select-plan", "select-plan"),
        root("$PRACTICE/edit-routine/select-recitation", "select-recitation"),
        root("$PRACTICE/bookmarks", "bookmarks"),
        root("$PRACTICE/details", "practice-plan-details"),
        root("$PRACTICE/plans/preview", "practice-plan-preview"),
        root("$PRACTICE/plans/info", "practice-plan-info"),
        root("$PRACTICE/plans/info/details", "practice-plan-info-details"),
        root("$PLAN_TEXT/:subtaskId", "plan-text"),
        root("$READER/:textId", "reader"),

        shell(HOME, "home"),
        shell("$HOME/plans/:tag", "home-plans"),
        shell("$HOME/plans/:tag/preview", "home-plan-preview"),
        root("$HOME/series/:id", "home-series-detail"),
        root("$HOME/series/:id/info", "home-series-info"),
        root("$HOME/group/:groupId/recitation-collections/:collectionId", "home-group-recitation-collection"),
        root("$HOME/recitation-collection/:collectionId", "recitation-collection"),
        root("$HOME/my-recitation-collection/:collectionId", "my-recitation-collection"),
        root("$HOME/group/:groupId", "home-group-profile"),
        root("$HOME/group-accumulator/:accumulatorId", "home-group-accumulator"),
        root("$HOME/group-events", "home-group-events"),
        root(GROUP_EVENT, "home-group-event"),
        root("$GROUP_EVENT/collection", "home-group-event-collection"),
        root("$HOME/poems", "home-poems"),
        root("$HOME/posts/:postId", "home-connect-post"),
        shell(TIMERS, "home-timers"),
        root("$TIMERS/active", "home-timer-active"),
        shell("$TIMERS/new", "home-timer-new"),
        shell("$TIMERS/edit", "home-timer-edit"),
        shell("$HOME/settings", "home-settings"),
        shell(CALENDAR, "home-calendar"),
        shell(NOTIFICATIONS, "notifications"),
        shell(PROFILE, "profile"),
        shell(ABOUT, "about"),
        shell(LEGAL, "legal"),
        shell(TERMS_OF_SERVICE, "terms-of-service"),
        shell(PRIVACY_POLICY, "privacy-policy"),
        shell(DELETE_ACCOUNT, "delete-account"),
    )

    private val byPattern = all.associateBy { it.pattern }

    fun route(pattern: String): Route? = byPattern[pattern]

    /** The route a location belongs to: a literal segment beats a `:param`. Query and fragment are ignored. */
    fun routeOf(location: String): Route? {
        val segments = pathOf(location).split('/').filter { it.isNotEmpty() }
        return all
            .filter { r ->
                val p = r.pattern.split('/').filter { it.isNotEmpty() }
                p.size == segments.size && p.zip(segments).all { (a, b) -> a.startsWith(':') || a == b }
            }
            .maxByOrNull { r -> r.pattern.split('/').count { it.isNotEmpty() && !it.startsWith(':') } }
    }

    /** [location] without its query or fragment. */
    fun pathOf(location: String) = location.substringBefore('#').substringBefore('?')

    /** The bottom bar shows on shell pages, except the timer screens (Flutter `HomeShellScaffold`). */
    fun showsBottomBar(route: Route?) =
        route != null && route.layer == Layer.Shell && !route.pattern.startsWith(TIMERS)
}
