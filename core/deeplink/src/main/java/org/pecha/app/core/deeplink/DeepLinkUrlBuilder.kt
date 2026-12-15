package org.pecha.app.core.deeplink

import java.net.URLEncoder

/** The app's share links, `https://webuddhist.com/open/…`. Ported from Flutter `DeepLinkUrlBuilder`. */
object DeepLinkUrlBuilder {
    private const val BASE = "https://webuddhist.com"

    private fun open(vararg segments: String, query: List<Pair<String, String?>> = emptyList()): String {
        val path = (listOf("open") + segments).joinToString("/") { encodeComponent(it) }
        val q = query.filter { !it.second.isNullOrEmpty() }.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        return "$BASE/$path" + if (q.isEmpty()) "" else "?$q"
    }

    fun homeLink() = open()

    /** The reader at the very first segment: no segment or language. */
    fun readerLink(textId: String) = open("reader", textId)

    fun seriesLink(seriesId: String) = open("series", seriesId)

    fun planLink(planId: String) = open("plan", planId)

    /**
     * A day of a plan: `/open/plan/{planId}/day/{dayNumber}?lang={language}`.
     * [language] is the plan's content language, so the recipient's app finds
     * the enrollment even when its language differs from the sharer's.
     */
    fun planDayLink(planId: String, dayNumber: Int, language: String? = null) =
        open("plan", planId, "day", dayNumber.toString(), query = listOf("lang" to language))

    fun readerSegmentLink(textId: String, segmentId: String, language: String? = null) =
        open("reader", textId, query = listOf("segment" to segmentId, "lang" to language))

    fun moreLink() = open("more")

    fun groupLink(groupId: String) = open("group", groupId)

    fun eventLink(eventId: String) = open("events", eventId)

    /** A reel in the Learn feed: the app opens For you on it. */
    fun reelLink(reelId: String) = open("reels", reelId)

    /**
     * A group accumulation: `/open/group-accumulator/{accumulatorId}?group={groupId}`.
     * [groupId] lets the app push the group page beneath it, so Back goes
     * accumulation → group → Connect.
     */
    fun groupAccumulatorLink(accumulatorId: String, groupId: String) =
        open("group-accumulator", accumulatorId, query = listOf("group" to groupId))

    fun malaLink(presetId: String) = open("mala", presetId)

    fun timerLink(timerId: String) = open("timer", timerId)

    fun groupRecitationCollectionLink(groupId: String, collectionId: String) =
        open("group", groupId, "recitation-collections", collectionId)

    fun poemLink(poemId: String) = open("poem", poemId)
}
