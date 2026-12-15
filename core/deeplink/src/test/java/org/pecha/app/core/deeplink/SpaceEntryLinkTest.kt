package org.pecha.app.core.deeplink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Flutter `space_entry_link_test`. */
class SpaceEntryLinkTest {
    private fun from(url: String) = SpaceEntryLink.from(Link.parse(url)!!)

    @Test
    fun `reads the event, space and language`() {
        val link = from("webuddhist://events/evt1?space=itcc&lang=bo")
        assertEquals(SpaceEntryLink("evt1", "itcc", "bo"), link)
        assertEquals("/home/events/evt1?from=deep_link", link?.location)
    }

    @Test
    fun `has no language when the link has none`() {
        assertNull(from("webuddhist://events/evt1?space=itcc&lang=")?.language)
    }

    @Test
    fun `spells the language as the app does`() {
        fun language(lang: String) = from("webuddhist://events/evt1?space=itcc&lang=$lang")?.language
        assertEquals("bo", language("BO"))
        assertEquals("zh-Hans", language("zh_hans"))
        assertEquals("zh-Hans", language("zh-Hans"))
    }

    @Test
    fun `drops a language the app does not know, keeping the link`() {
        listOf("tibetan", "fr", "bo-CN").forEach { lang ->
            val link = from("webuddhist://events/evt1?space=itcc&lang=$lang")
            assertEquals(lang, "itcc", link?.spaceId)
            assertNull(lang, link?.language)
        }
    }

    @Test
    fun `is not one without a space`() {
        assertNull(from("webuddhist://events/evt1?lang=bo"))
    }

    @Test
    fun `is not one for other links`() {
        listOf("webuddhist://events?space=itcc", "webuddhist://home?space=itcc", "https://webuddhist.com/open/events/evt1?space=itcc")
            .forEach { assertNull(it, from(it)) }
    }
}
