package org.pecha.app.core.deeplink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Flutter `deep_link_url_builder_test`, and that each link routes back to its page. */
class DeepLinkUrlBuilderTest {
    private fun firstParty(url: String) = DeepLinkRouter.isFirstPartyAppLink(Link.parse(url)!!)

    @Test
    fun `builds the accumulator link with its group`() {
        val url = DeepLinkUrlBuilder.groupAccumulatorLink(accumulatorId = "acc-1", groupId = "grp-1")
        assertEquals("https://webuddhist.com/open/group-accumulator/acc-1?group=grp-1", url)
        assertTrue(firstParty(url))
    }

    @Test
    fun `builds reel and poem links`() {
        assertEquals("https://webuddhist.com/open/reels/reel-9", DeepLinkUrlBuilder.reelLink("reel-9"))
        assertEquals("https://webuddhist.com/open/poem/poem-42", DeepLinkUrlBuilder.poemLink("poem-42"))
        assertTrue(firstParty(DeepLinkUrlBuilder.poemLink("poem-42")))
    }

    @Test
    fun `builds plan day and reader segment links with their language`() {
        assertEquals("https://webuddhist.com/open/plan/p1/day/3?lang=bo", DeepLinkUrlBuilder.planDayLink("p1", 3, "bo"))
        assertEquals("https://webuddhist.com/open/plan/p1/day/3", DeepLinkUrlBuilder.planDayLink("p1", 3, ""))
        assertEquals("https://webuddhist.com/open/reader/t1?segment=s1&lang=en", DeepLinkUrlBuilder.readerSegmentLink("t1", "s1", "en"))
        assertEquals("https://webuddhist.com/open", DeepLinkUrlBuilder.homeLink())
    }

    @Test
    fun `every link routes back to its page`() {
        val cases = mapOf(
            DeepLinkUrlBuilder.seriesLink("s1") to "/home/series/s1",
            DeepLinkUrlBuilder.readerLink("t1") to "/reader/t1?from=deep_link",
            DeepLinkUrlBuilder.groupLink("g1") to "/home/group/g1?from=deep_link",
            DeepLinkUrlBuilder.eventLink("e1") to "/home/events/e1?from=deep_link",
            DeepLinkUrlBuilder.malaLink("m1") to "/mala?presetId=m1&from=deep_link",
            DeepLinkUrlBuilder.timerLink("x") to "/home/timers",
            DeepLinkUrlBuilder.groupRecitationCollectionLink("g1", "c1") to "/home/group/g1/recitation-collections/c1",
            DeepLinkUrlBuilder.moreLink() to "/home",
            DeepLinkUrlBuilder.planLink("p1") to "/practice/my-practices",
        )
        cases.forEach { (url, location) -> assertEquals(url, location, DeepLinkRouter.resolve(Link.parse(url)!!)?.location) }
    }
}
