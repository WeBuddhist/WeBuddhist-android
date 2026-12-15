package org.pecha.app.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter test/core/theme/simplified_chinese_test.dart. */
class SimplifiedChineseTest {
    @Test
    fun `finds every character issue 1148 showed in the wrong font`() {
        "军诱摇数为证时诚赞叹顶岁萨满".forEach { assertTrue("$it", hasSimplifiedChinese(it.toString())) }
    }

    @Test
    fun `Traditional, shared and other text is not Simplified`() {
        listOf(null, "", "Praise", "བོད་ཡིག", "魔箭雨美女", "軍誘搖數為證時誠讚嘆頂歲薩滿", "<p>皈依發心</p>")
            .forEach { assertFalse("$it", hasSimplifiedChinese(it)) }
    }

    @Test
    fun `the code decides, then the text of Chinese content`() {
        listOf("zh-Hans", "zh-hans", "zh_Hans", "zh-Hans-CN").forEach { assertTrue(it, isSimplifiedChinese(it)) }
        listOf("zh", "zh-Hant", "en", null).forEach { assertFalse("$it", isSimplifiedChinese(it)) }
        assertTrue(isSimplifiedChinese("ZH", text = "军"))
        assertFalse(isSimplifiedChinese("zh", text = "軍"))
        assertFalse(isSimplifiedChinese("en", text = "军"))
    }

    // Flutter checks the theme's family name; here the font set decides it.
    @Test
    fun `each Chinese locale has its own UI font`() {
        assertEquals(FontSet.ChineseSimplified, fontSetFor("zh-Hans"))
        assertEquals(FontSet.ChineseTraditional, fontSetFor("zh"))
    }
}
