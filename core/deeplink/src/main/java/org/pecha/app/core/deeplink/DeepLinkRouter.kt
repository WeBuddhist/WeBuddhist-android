package org.pecha.app.core.deeplink

import org.pecha.app.core.navigation.AppRoutes

/** Where a link leads. Flutter `_DeepLinkDestination`. */
data class DeepLinkDestination(
    val location: String,
    /** Pushed on top of the current screen; otherwise it replaces the stack. */
    val opensOnTop: Boolean = false,
    /** Pushed beneath [location], so Back goes through it (a space beneath its accumulation). */
    val parentLocation: String? = null,
    /** The bottom-bar tab to show afterwards (Flutter `MainTab` index), for tabs that share `/home`. */
    val tabIndex: Int? = null,
    /** A plan the plan opener resolves from its id; [location] is only the fallback without one. */
    val planId: String? = null,
    val dayNumber: Int? = null,
    /** The plan's content language, so the enrollment is found across app languages. */
    val planLanguage: String? = null,
    /** A reel the reel opener shows in the Learn feed once Home is up. */
    val reelId: String? = null,
    /** `route_kind` and `target_id` of `deep_link_opened`. */
    val routeKind: String = "home",
    val targetId: String? = null,
)

/** What `deep_link_opened` carries. */
data class DeepLinkOpened(
    val source: String,
    val routeKind: String,
    val targetId: String?,
    val utmSource: String?,
    val utmMedium: String?,
    val utmCampaign: String?,
)

/** Records `deep_link_opened`. No analytics layer yet: the app wires one in later. */
fun interface DeepLinkAnalytics {
    fun deepLinkOpened(event: DeepLinkOpened)
}

/** What a link can do to the app's navigation: Flutter `GoRouter.go` / `push` and the tab setter. */
interface DeepLinkNavigation {
    /** Replaces the stack with [location]. */
    fun go(location: String)

    /** Pushes [location] on top. */
    fun push(location: String)

    /** Shows the bottom-bar tab at [index] (Flutter `MainTab` index). */
    fun selectTab(index: Int)
}

/** Opens a plan from its id (Flutter `planNavigator`), wired in by the plans feature. */
fun interface PlanOpener {
    fun open(planId: String, dayNumber: Int?, planLanguage: String?)
}

/**
 * Turns links into routes. Ported from Flutter `DeepLinkRouter`, branch for
 * branch.
 *
 * Flutter passes some targets as go_router `extra`; here they travel in the
 * location's query, so they survive process death: the reader's segment
 * (`segment`), the mala preset (`presetId`), the poem (`poemId`) and where
 * the page was opened from (`from`).
 */
object DeepLinkRouter {
    /** Flutter `MainTab.me.index`. */
    const val ME_TAB = 3

    /** Flutter `MainTab.connect.index`. */
    const val CONNECT_TAB = 2

    /** Where a page was opened from, as Flutter's `GroupViewSource` / `MalaOpenSource` / `NavigationSource`. */
    const val FROM_DEEP_LINK = "deep_link"
    const val FROM_DEEP_LINK_PARENT = "deep_link_parent"

    /** `https://webuddhist.com/open…`, the app's own App Link. */
    fun isFirstPartyAppLink(link: Link): Boolean =
        (link.scheme == "https" || link.scheme == "http") &&
            link.host == "webuddhist.com" &&
            (link.path == "/open" || link.path.startsWith("/open/"))

    /** The custom scheme, or an Airbridge tracking link host. */
    fun isAirbridgeLink(link: Link): Boolean =
        link.scheme == "webuddhist" ||
            link.host == "join.webuddhist.com" ||
            link.host.endsWith(".airbridge.io") ||
            link.host.endsWith(".abr.ge")

    /** Where [link] leads, or null when it is not one of the app's links. */
    fun resolve(link: Link): DeepLinkDestination? = when {
        isFirstPartyAppLink(link) -> firstParty(link)
        link.scheme == "webuddhist" -> scheme(link)
        isAirbridgeLink(link) -> DeepLinkDestination(AppRoutes.HOME)
        else -> null
    }

    /**
     * Opens [link]. With [openAsBase] the destination replaces the stack
     * instead of opening on top (a space entry link opened signed out, so the
     * guard sees the event page itself). Returns false for a link the app
     * does not handle.
     */
    fun route(
        link: Link,
        navigation: DeepLinkNavigation,
        source: String,
        analytics: DeepLinkAnalytics? = null,
        baseLocation: String? = null,
        planOpener: PlanOpener? = null,
        reelOpener: ((String) -> Unit)? = null,
        openAsBase: Boolean = false,
    ): Boolean {
        val destination = resolve(link) ?: return false
        val planId = destination.planId
        if (planId != null && planOpener != null) {
            planOpener.open(planId, destination.dayNumber, destination.planLanguage)
            track(analytics, source, destination, link)
            return true
        }
        when {
            openAsBase -> navigation.go(destination.location)
            destination.opensOnTop && baseLocation != null -> {
                navigation.go(baseLocation)
                pushWithParent(navigation, destination)
            }
            destination.opensOnTop -> pushWithParent(navigation, destination)
            else -> navigation.go(destination.location)
        }
        destination.tabIndex?.let(navigation::selectTab)
        // A reel link lands on Home; the opener then shows it in the Learn feed.
        destination.reelId?.let { id -> reelOpener?.invoke(id) }
        track(analytics, source, destination, link)
        return true
    }

    private fun pushWithParent(navigation: DeepLinkNavigation, destination: DeepLinkDestination) {
        destination.parentLocation?.let(navigation::push)
        navigation.push(destination.location)
    }

    private fun track(analytics: DeepLinkAnalytics?, source: String, destination: DeepLinkDestination, link: Link) {
        analytics?.deepLinkOpened(
            DeepLinkOpened(
                source = source,
                routeKind = destination.routeKind,
                targetId = destination.targetId,
                utmSource = link.param("utm_source"),
                utmMedium = link.param("utm_medium"),
                utmCampaign = link.param("utm_campaign"),
            ),
        )
    }

    private fun firstParty(link: Link): DeepLinkDestination {
        val s = link.pathSegments
        fun at(i: Int) = s.getOrNull(i)
        val kind = if (s.size >= 2 && s[0] == "open") s[1] else null

        if (s.size >= 3 && kind == "series") {
            return DeepLinkDestination("${AppRoutes.HOME}/series/${encodeComponent(s[2])}", routeKind = "series", targetId = s[2], opensOnTop = true)
        }
        if (s.size >= 3 && kind == "reader") return reader(s[2], link)
        if (kind == "reader") {
            val textId = link.query["textId"]
            if (!textId.isNullOrEmpty()) return reader(textId, link)
        }
        if (kind == "more") return DeepLinkDestination(AppRoutes.HOME, routeKind = "more", tabIndex = ME_TAB)
        if (s.size >= 3 && kind == "plan") {
            val planId = s[2]
            // /open/plan/{planId}/day/{dayNumber}?lang={language}
            val day = if (s.size >= 5 && s[3] == "day") s[4].toIntOrNull() else null
            return DeepLinkDestination(
                AppRoutes.PRACTICE_MY_PRACTICES,
                routeKind = "plan",
                targetId = planId,
                planId = planId,
                dayNumber = day,
                planLanguage = link.query["lang"],
                opensOnTop = true,
            )
        }
        if (s.size >= 5 && kind == "group" && at(3) == "recitation-collections") {
            val groupId = s[2]
            val collectionId = s[4]
            return DeepLinkDestination(
                "${AppRoutes.HOME}/group/${encodeComponent(groupId)}/recitation-collections/${encodeComponent(collectionId)}",
                parentLocation = AppRoutes.groupProfilePath(encodeComponent(groupId), FROM_DEEP_LINK_PARENT),
                routeKind = "group_collection",
                targetId = collectionId,
                opensOnTop = true,
            )
        }
        if (s.size >= 3 && kind == "group") {
            // Not encoded, as in Flutter.
            return DeepLinkDestination(AppRoutes.groupProfilePath(s[2], FROM_DEEP_LINK), routeKind = "group", targetId = s[2], opensOnTop = true)
        }
        if (s.size >= 3 && kind == "events") return event(s[2])
        if (s.size >= 3 && kind == "reels" && s[2].isNotEmpty()) {
            return DeepLinkDestination(AppRoutes.HOME, routeKind = "reel", targetId = s[2], reelId = s[2])
        }
        if (s.size >= 3 && kind == "group-accumulator") {
            val accumulatorId = s[2]
            val groupId = link.query["group"]
            return DeepLinkDestination(
                "${AppRoutes.HOME}/group-accumulator/${encodeComponent(accumulatorId)}",
                parentLocation = groupId?.takeIf { it.isNotEmpty() }?.let { AppRoutes.groupProfilePath(encodeComponent(it), FROM_DEEP_LINK_PARENT) },
                routeKind = "group_accumulator",
                targetId = accumulatorId,
                opensOnTop = true,
                tabIndex = CONNECT_TAB,
            )
        }
        if (s.size >= 3 && kind == "mala") {
            return DeepLinkDestination(
                AppRoutes.withQuery(AppRoutes.MALA, "presetId" to s[2], AppRoutes.SOURCE_QUERY to FROM_DEEP_LINK),
                routeKind = "mala",
                targetId = s[2],
                opensOnTop = true,
            )
        }
        if (s.size >= 3 && kind == "timer") return DeepLinkDestination(AppRoutes.TIMERS, routeKind = "timer", opensOnTop = true)
        if (s.size >= 3 && kind == "poem") {
            return DeepLinkDestination(AppRoutes.withQuery(AppRoutes.POEMS, "poemId" to s[2]), routeKind = "poem", targetId = s[2], opensOnTop = true)
        }
        return DeepLinkDestination(AppRoutes.HOME)
    }

    private fun reader(textId: String, link: Link) = DeepLinkDestination(
        AppRoutes.withQuery(
            "${AppRoutes.READER}/${encodeComponent(textId)}",
            "segment" to (link.query["segment"] ?: link.query["segmentId"]),
            AppRoutes.SOURCE_QUERY to FROM_DEEP_LINK,
        ),
        routeKind = "reader",
        targetId = textId,
        opensOnTop = true,
    )

    /** The event page, pushed on top: the website's `/open/events/{id}` and Airbridge's `webuddhist://events/{id}`. */
    private fun event(eventId: String) = DeepLinkDestination(
        AppRoutes.groupEventPath(encodeComponent(eventId), FROM_DEEP_LINK),
        routeKind = "event",
        targetId = eventId,
        opensOnTop = true,
    )

    private fun scheme(link: Link): DeepLinkDestination {
        val segments = link.pathSegments.filter { it.isNotEmpty() }
        if (link.host == "events" && segments.isNotEmpty()) return event(segments.first())
        return when (link.host) {
            "open", "home" -> DeepLinkDestination(AppRoutes.HOME)
            "practice" -> DeepLinkDestination(AppRoutes.PRACTICE, routeKind = "practice")
            "more" -> DeepLinkDestination(AppRoutes.HOME, routeKind = "more", tabIndex = ME_TAB)
            "profile" -> DeepLinkDestination(AppRoutes.PROFILE, routeKind = "profile")
            "notifications" -> DeepLinkDestination(AppRoutes.NOTIFICATIONS, routeKind = "notifications")
            else -> DeepLinkDestination(AppRoutes.HOME)
        }
    }
}
