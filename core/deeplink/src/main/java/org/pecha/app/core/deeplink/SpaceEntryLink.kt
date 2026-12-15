package org.pecha.app.core.deeplink

import org.pecha.app.core.navigation.AppRoutes

/**
 * A link from a practice space's web landing page into one of its events
 * (#1274): the pamphlet's QR code opens the landing page, whose "Get the
 * app" button is an Airbridge (deferred) link carrying
 * `webuddhist://events/{eventId}?space={spaceId}&lang={code}`.
 *
 * `space` tells it apart from the plain event link (the website's live event
 * button): only a link naming the space makes the user a member and joins
 * them to the event. `lang` is optional. Ported from Flutter `SpaceEntryLink`.
 */
data class SpaceEntryLink(
    val eventId: String,
    val spaceId: String,
    /** The content language picked on the landing page, spelled as the app spells it; null when none or unknown. */
    val language: String? = null,
) {
    /** The event page this link opens. */
    val location: String get() = AppRoutes.groupEventPath(encodeComponent(eventId), DeepLinkRouter.FROM_DEEP_LINK)

    companion object {
        /** [link] as a space entry link, or null when it is not one. */
        fun from(link: Link): SpaceEntryLink? {
            if (link.scheme != "webuddhist" || link.host != "events") return null
            val eventId = link.pathSegments.firstOrNull { it.isNotEmpty() } ?: return null
            val spaceId = link.param("space") ?: return null
            return SpaceEntryLink(eventId, spaceId, language(link.param("lang")))
        }

        /** [code] as one of the app's content languages, ignoring case and `_` for `-`. */
        private fun language(code: String?): String? {
            val wanted = code?.replace('_', '-')?.lowercase() ?: return null
            return CONTENT_LANGUAGES.firstOrNull { it.lowercase() == wanted }
        }

        /**
         * Flutter `AppConfig.supportedLanguages` plus the Tibetan adaptation
         * and transliteration codes: content languages, not the 13 UI ones.
         */
        val CONTENT_LANGUAGES = listOf("en", "zh", "zh-Hans", "bo", "hi", "mr", "mn", "ne", "th", "my", "vi", "si", "tib", "tibphono")
    }
}
