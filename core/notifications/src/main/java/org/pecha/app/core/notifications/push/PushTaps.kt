package org.pecha.app.core.notifications.push

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.pecha.app.core.analytics.EntryAnalytics
import org.pecha.app.core.analytics.PushAppState
import org.pecha.app.core.navigation.AppRoutes

/** What a push tap can do to the app's navigation: Flutter `GoRouter.go` / `push` and the tab setter. */
interface PushNavigation {
    /** Replaces the stack with [location]. */
    fun go(location: String)

    /** Pushes [location] on top. */
    fun push(location: String)

    /** Shows the bottom-bar tab at [index] (Flutter `MainTab` index). */
    fun selectTab(index: Int)

    /** Where the app is now; a change while a room loads means the user moved on. */
    fun currentLocation(): String?
}

/** The event and space a chat room belongs to. */
data class PushRoom(val eventId: String?, val groupId: String?)

/** Loads a chat room by id (Flutter `groupChatRepository.getRoom`), bound by the chat port; null when it fails. */
fun interface PushRoomLookup {
    suspend fun room(roomId: String): PushRoom?
}

/**
 * The one way a push tap navigates, however it was tapped: a banner shown
 * in the foreground, or the OS notification from the background or after
 * the app was closed. Ported from Flutter `PushMessageNavigator`.
 *
 * Nothing opens until the app has [attach]ed its navigation and is
 * [setReady] (off the splash): the splash guard would send the route away
 * and forget it (Flutter `runWhenOffSplash`). Taps that come before wait.
 *
 * Main thread only.
 */
class PushTaps(
    private val scope: CoroutineScope,
    private val roomLookup: PushRoomLookup? = null,
    /** Records `push_notification_opened` once a tap is routed. */
    private val analytics: EntryAnalytics? = null,
) {
    private var navigation: PushNavigation? = null
    private var ready = false
    private val waiting = ArrayDeque<Pair<Map<String, String>, PushAppState>>()

    /** Bumped on every routed tap, so a slow room lookup can tell it was superseded. */
    private var generation = 0

    /**
     * Called with the plan id of a PLAN push before My Practices opens, so it
     * can open that plan (Flutter `pendingNotificationNavProvider`). Set by
     * the Practice port.
     */
    var onPlanTap: ((planId: String) -> Unit)? = null

    fun attach(navigation: PushNavigation) {
        this.navigation = navigation
        drain()
    }

    fun detach() {
        navigation = null
        ready = false
    }

    /** Whether the app is off the splash. Taps that waited open now. */
    fun setReady(ready: Boolean) {
        this.ready = ready
        drain()
    }

    /** A tapped push, by its data payload. [appState] is the app's when it was tapped, for analytics. */
    fun open(data: Map<String, String>, appState: PushAppState = PushAppState.BACKGROUND) {
        if (navigation != null && ready && waiting.isEmpty()) route(data, appState) else waiting.addLast(data to appState)
    }

    private fun drain() {
        while (navigation != null && ready) {
            val (data, appState) = waiting.removeFirstOrNull() ?: return
            route(data, appState)
        }
    }

    private fun route(data: Map<String, String>, appState: PushAppState) {
        navigate(data)
        // After the tap was routed, with the payload's own values (Flutter PushMessageNavigator).
        analytics?.pushNotificationOpened(
            appState = appState,
            sessionType = sessionTypeOf(data).ifEmpty { null },
            sourceId = data["source_id"]?.trim()?.ifEmpty { null },
            notificationId = data["notification_id"]?.trim()?.ifEmpty { null },
            campaign = data["campaign"]?.trim()?.ifEmpty { null },
        )
    }

    private fun navigate(data: Map<String, String>) {
        val nav = navigation ?: return
        generation++
        val resolution = resolvePushTap(data)
        val id = resolution.sourceId.orEmpty()
        when (resolution.target) {
            PushTapTarget.PracticeMyPractices -> {
                onPlanTap?.invoke(id)
                nav.selectTab(PRACTICE_TAB)
                nav.go(AppRoutes.HOME)
                nav.push(AppRoutes.PRACTICE_MY_PRACTICES)
            }
            PushTapTarget.SeriesDetail -> nav.goHomeThen("${AppRoutes.HOME}/series/${segment(id)}")
            PushTapTarget.Timers -> nav.goHomeThen(AppRoutes.TIMERS)
            // Top-level routes, outside the /home shell: pushed as they are.
            PushTapTarget.GroupChat -> nav.push(AppRoutes.groupChatPath(segment(id)))
            PushTapTarget.DirectChat -> nav.push("/direct-chat/${segment(id)}")
            PushTapTarget.PostDetail -> nav.goHomeThen("${AppRoutes.HOME}/posts/${segment(id)}")
            PushTapTarget.EventDetail -> nav.goHomeThen(AppRoutes.groupEventPath(segment(id), source = SOURCE))
            PushTapTarget.GroupProfile -> nav.goHomeThen(AppRoutes.groupProfilePath(segment(id), source = SOURCE))
            PushTapTarget.EventPrayerRequests, PushTapTarget.GroupPrayerRequests -> when {
                resolution.resolvesRoom -> openPrayerRequestsFromRoom(id)
                resolution.target == PushTapTarget.EventPrayerRequests -> openEventPrayerRequests(nav, id)
                else -> openGroupPrayerRequests(nav, id)
            }
            PushTapTarget.Practice -> {
                nav.selectTab(PRACTICE_TAB)
                nav.go(AppRoutes.HOME)
            }
            PushTapTarget.Home -> openHome(nav)
        }
    }

    /**
     * A room push names the room; the prayer requests are keyed by its event
     * or space. Dropped when another tap was routed, or the user moved, while
     * the room was loading.
     */
    private fun openPrayerRequestsFromRoom(roomId: String) {
        val nav = navigation ?: return
        val lookup = roomLookup
        if (lookup == null) {
            openHome(nav)
            return
        }
        val tap = generation
        val before = nav.currentLocation()
        scope.launch {
            val room = try {
                lookup.room(roomId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { Log.w(TAG, "Room lookup for a push tap failed: ${e.javaClass.simpleName}") }
                null
            }
            val now = navigation ?: return@launch
            if (tap != generation || now.currentLocation() != before) return@launch
            val eventId = room?.eventId?.trim().orEmpty()
            val groupId = room?.groupId?.trim().orEmpty()
            when {
                eventId.isNotEmpty() -> openEventPrayerRequests(now, eventId)
                groupId.isNotEmpty() -> openGroupPrayerRequests(now, groupId)
                else -> openHome(now)
            }
        }
    }

    /** The event, which then opens its prayer requests, so closing them leaves the event. */
    private fun openEventPrayerRequests(nav: PushNavigation, eventId: String) {
        if (eventId.isEmpty()) return openHome(nav)
        nav.goHomeThen(AppRoutes.withQuery("${AppRoutes.HOME}/events/${segment(eventId)}", PRAYERS_QUERY to "1", AppRoutes.SOURCE_QUERY to SOURCE))
    }

    /** The space, which then opens its prayer requests, so closing them leaves the space. */
    private fun openGroupPrayerRequests(nav: PushNavigation, groupId: String) {
        if (groupId.isEmpty()) return openHome(nav)
        nav.goHomeThen(AppRoutes.withQuery("${AppRoutes.HOME}/group/${segment(groupId)}", PRAYERS_QUERY to "1", AppRoutes.SOURCE_QUERY to SOURCE))
    }

    private fun openHome(nav: PushNavigation) {
        nav.selectTab(HOME_TAB)
        nav.go(AppRoutes.HOME)
    }

    private fun PushNavigation.goHomeThen(location: String) {
        go(AppRoutes.HOME)
        push(location)
    }

    companion object {
        private const val TAG = "PushTaps"

        /** Flutter `MainTab` indices. */
        const val HOME_TAB = 0
        const val PRACTICE_TAB = 1

        /** `from=` for a page opened by a push (Flutter `GroupViewSource.push`). */
        const val SOURCE = "push"

        /** Flutter `eventPrayersQuery` / `groupPrayersQuery`: the page opens its prayer requests. */
        const val PRAYERS_QUERY = "prayers"

        /** An id as one path segment. */
        private fun segment(id: String) = java.net.URLEncoder.encode(id, "UTF-8").replace("+", "%20")
    }
}
