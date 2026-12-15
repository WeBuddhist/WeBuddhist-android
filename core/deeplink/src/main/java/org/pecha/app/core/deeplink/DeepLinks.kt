package org.pecha.app.core.deeplink

import android.util.Log

/**
 * Where links come in, and when they are opened. Ported from Flutter
 * `AppLinksDeepLinkService` (links the OS opens the app with) and
 * `AirbridgeDeepLinkService` (links the Airbridge SDK hands over).
 *
 * Nothing opens until the app has [attach]ed its navigation and is
 * [setReady] (off the splash): while the splash is up the guard sends every
 * route to it and forgets where it was going (Flutter `runWhenOffSplash`).
 * Links that come before wait, in order, and open on top of the screen the
 * splash exits to, so Back returns there.
 *
 * Main thread only.
 */
class DeepLinks(private val clock: () -> Long = System::currentTimeMillis) {
    private var navigation: DeepLinkNavigation? = null
    private var ready = false
    private val waiting = ArrayDeque<Waiting>()

    /** Records `deep_link_opened`; null until an analytics layer exists. */
    var analytics: DeepLinkAnalytics? = null

    /** Opens a plan from a link the OS delivered: resets to Home (set by the plans feature). */
    var planOpener: PlanOpener? = null

    /** Opens a plan from a link tapped inside the app: pushes on top, so Back returns to the post. */
    var inAppPlanOpener: PlanOpener? = null

    /** Shows a shared reel in the Learn feed (set by the Learn feature). */
    var reelOpener: ((String) -> Unit)? = null

    /**
     * Handles a space entry link before its event opens; true when the event
     * page should replace the stack (Flutter `SpaceEntryCoordinator.prepare`,
     * set when the space and event features are ported).
     */
    var spaceEntryHandler: ((SpaceEntryLink) -> Boolean)? = null

    private var lastAppLink: Link? = null
    private var lastAppLinkAt = 0L
    private val opened = mutableListOf<OpenedLink>()

    fun attach(navigation: DeepLinkNavigation) {
        this.navigation = navigation
        drain()
    }

    fun detach() {
        navigation = null
        ready = false
    }

    /** Whether the app is off the splash. Links that waited open now. */
    fun setReady(ready: Boolean) {
        this.ready = ready
        drain()
    }

    /**
     * A link the OS opened the app with (an `ACTION_VIEW` intent). An
     * Airbridge web link opens the app link it carries at once, without
     * waiting for the SDK's round trip; other links than the app's own
     * `https://webuddhist.com/open…` are the Airbridge SDK's to report.
     */
    fun onAppLink(value: String?) {
        val link = Link.parse(value) ?: return
        val carried = carriedDeepLink(link)
        if (carried != null) {
            onAirbridgeLink(carried.raw, fromWebLink = true)
            return
        }
        if (!DeepLinkRouter.isFirstPartyAppLink(link)) {
            log("Ignoring non-first-party app link: $link")
            return
        }
        if (waiting.any { it is Waiting.AppLink && it.link == link } || wasRecentlyDispatched(link)) {
            log("Ignoring a repeat of $link")
            return
        }
        run(Waiting.AppLink(link))
    }

    /**
     * A link the Airbridge SDK handed over (a deep link or a deferred one).
     * [fromWebLink]: it came from an Airbridge web link the OS opened the app
     * with ([onAppLink]), not from the SDK.
     */
    fun onAirbridgeLink(value: String?, fromWebLink: Boolean = false) {
        val link = Link.parse(value)
        if (link == null) {
            log("Ignoring invalid Airbridge deep link: $value")
            return
        }
        if (!DeepLinkRouter.isAirbridgeLink(link)) {
            log("Ignoring non-Airbridge deep link callback: $link")
            return
        }
        if (isCopyOfOpenedLink(link, fromWebLink)) {
            log("Skipping a deep link that just opened: $link")
            return
        }
        run(Waiting.Airbridge(link))
    }

    /**
     * A first-party link tapped inside the app (a post's link card, a chat
     * message): pushed on top of the current screen, so Back returns to
     * where it was tapped. No repeat window: the same link may well be opened
     * twice. False when it is not the app's link, so the caller can fall
     * back to a browser.
     */
    fun openInApp(value: String): Boolean {
        val navigation = navigation ?: return false
        val link = Link.parse(value) ?: return false
        if (!DeepLinkRouter.isFirstPartyAppLink(link)) return false
        return DeepLinkRouter.route(
            link,
            navigation,
            source = "in_app",
            analytics = analytics,
            planOpener = inAppPlanOpener,
            reelOpener = reelOpener,
        )
    }

    private fun run(item: Waiting) {
        if (navigation != null && ready && waiting.isEmpty()) dispatch(item) else waiting.addLast(item)
    }

    private fun drain() {
        while (navigation != null && ready) dispatch(waiting.removeFirstOrNull() ?: return)
    }

    private fun dispatch(item: Waiting) {
        val navigation = navigation ?: return
        when (item) {
            is Waiting.AppLink -> {
                if (wasRecentlyDispatched(item.link)) return
                val routed = DeepLinkRouter.route(
                    item.link,
                    navigation,
                    source = "app_links",
                    analytics = analytics,
                    planOpener = planOpener,
                    reelOpener = reelOpener,
                )
                if (routed) {
                    lastAppLink = item.link
                    lastAppLinkAt = clock()
                }
            }
            is Waiting.Airbridge -> {
                val openAsBase = SpaceEntryLink.from(item.link)?.let { spaceEntryHandler?.invoke(it) } ?: false
                DeepLinkRouter.route(item.link, navigation, source = "airbridge", analytics = analytics, openAsBase = openAsBase)
            }
        }
    }

    private fun wasRecentlyDispatched(link: Link) = lastAppLink == link && clock() - lastAppLinkAt < DUPLICATE_DISPATCH_WINDOW_MS

    /**
     * Whether [link] is a copy of a link that just opened, which it then
     * stands for; otherwise it is recorded as opened. Each tap on an Airbridge
     * web link opens the app with the link, and the SDK hands the same link
     * over again, later, once its server answers.
     */
    private fun isCopyOfOpenedLink(link: Link, fromWebLink: Boolean): Boolean {
        val key = sameLinkKey(link)
        val now = clock()
        opened.removeAll { now - it.at >= SAME_LINK_WINDOW_MS }
        val copied = opened.indexOfFirst { it.key == key && (it.fromWebLink != fromWebLink || now - it.at < SAME_DELIVERY_WINDOW_MS) }
        if (copied >= 0) {
            if (opened[copied].fromWebLink != fromWebLink) opened.removeAt(copied)
            return true
        }
        opened += OpenedLink(key, fromWebLink, now)
        return false
    }

    private sealed interface Waiting {
        val link: Link

        data class AppLink(override val link: Link) : Waiting

        data class Airbridge(override val link: Link) : Waiting
    }

    private data class OpenedLink(val key: String, val fromWebLink: Boolean, val at: Long)

    private fun log(message: String) {
        Log.d(TAG, message)
    }

    companion object {
        private const val TAG = "DeepLinks"

        /** An OS link again this soon is the same delivery, not a new tap. */
        const val DUPLICATE_DISPATCH_WINDOW_MS = 5_000L

        /**
         * How long after a link opened its copy from the other way in is
         * skipped. A tap of its own (the same way in) always opens.
         */
        const val SAME_LINK_WINDOW_MS = 2 * 60_000L

        /** The same link the same way in this soon is one delivery seen twice, not a second tap. */
        private const val SAME_DELIVERY_WINDOW_MS = 2_000L

        /** The `webuddhist://` link in an Airbridge web link's `deeplink_url`, when it has one. */
        fun carriedDeepLink(link: Link): Link? {
            if (link.scheme != "https" && link.scheme != "http") return null
            if (!DeepLinkRouter.isAirbridgeLink(link)) return null
            val carried = Link.parse(link.query["deeplink_url"]) ?: return null
            return carried.takeIf { it.scheme == "webuddhist" }
        }

        /** [link] without the parameters Airbridge adds for its own tracking, so the web link's copy and the SDK's compare equal. */
        internal fun sameLinkKey(link: Link): String {
            val params = link.query.filterKeys { !isTrackingParam(it) }.map { (k, v) -> "$k=$v" }.sorted()
            return "${link.scheme}://${link.host}${link.path}?${params.joinToString("&")}"
        }

        private fun isTrackingParam(key: String) =
            key.startsWith("airbridge") || key in setOf("tracking_template_id", "ad_type", "deeplink_url", "https_deeplink")
    }
}
