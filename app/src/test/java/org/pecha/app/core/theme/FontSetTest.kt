package org.pecha.app.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Font choice per language, from Flutter font_config.dart `getConfig`. */
class FontSetTest {
    @Test
    fun `Tibetan and its adaptation code use the Tibetan fonts`() {
        listOf("bo", "BO", "tib").forEach { assertEquals(it, FontSet.Tibetan, fontSetFor(it)) }
    }

    @Test
    fun `English, transliteration, unknown and missing codes use the English fonts`() {
        listOf("en", "tibphono", "hi", "mr", "my", "si", "it", "xx", null)
            .forEach { assertEquals("$it", FontSet.English, fontSetFor(it)) }
    }

    @Test
    fun `only the exact zh code is Traditional, as in Flutter`() {
        assertEquals(FontSet.ChineseTraditional, fontSetFor("zh"))
        assertEquals(FontSet.English, fontSetFor("zh-Hant"))
    }

    @Test
    fun `zh content with Simplified characters uses the Simplified fonts`() {
        assertEquals(FontSet.ChineseSimplified, fontSetFor("zh", text = "愿一切众生离苦得乐"))
        assertEquals(FontSet.ChineseTraditional, fontSetFor("zh", text = "願一切眾生離苦得樂"))
    }

    @Test
    fun `isTibetanLanguage matches bo and tib only`() {
        assertTrue(isTibetanLanguage("bo"))
        assertTrue(isTibetanLanguage("TIB"))
        assertFalse(isTibetanLanguage("bo-CN"))
        assertFalse(isTibetanLanguage(null))
    }

    @Test
    fun `content line height is 1_9 for Tibetan, 1_5 compact, 1_5 otherwise`() {
        assertEquals(1.9f, WbText.lineHeight("bo"))
        assertEquals(1.5f, WbText.lineHeight("bo", compact = true))
        assertEquals(1.5f, WbText.lineHeight("en"))
    }
}
