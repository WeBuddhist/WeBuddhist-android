package org.pecha.app.core.l10n

import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter test/core/l10n/intl_format_locale_test.dart. */
class FormatLocaleTest {
    @Test
    fun `falls back to en for Tibetan`() {
        assertEquals(Locale.ENGLISH, formatLocale("bo"))
        assertEquals(Locale.ENGLISH, formatLocale("tib"))
    }

    @Test
    fun `keeps every other app locale`() {
        listOf("en", "zh", "zh-Hans", "hi", "mr", "mn", "ne", "th", "my", "vi", "si", "it").forEach {
            assertEquals(it, Locale.forLanguageTag(it.replace('_', '-')), formatLocale(it))
        }
        assertEquals(Locale.forLanguageTag("zh-Hans"), formatLocale("zh_Hans"))
    }

    @Test
    fun `a locale with one-letter day periods gets the 24-hour clock`() {
        // The JVM's locale data may differ from the phone's, so this checks
        // the rule: whatever locale has one-letter day periods gets HH:mm.
        Locale.getAvailableLocales().forEach { locale ->
            val oneLetter = java.text.DateFormatSymbols.getInstance(locale).amPmStrings.any { it.length < 2 }
            val format = clockTimeFormat(locale)
            if (oneLetter) assertEquals("$locale", "HH:mm", (format as SimpleDateFormat).toPattern())
        }
    }

    @Test
    fun `English keeps its 12-hour clock`() {
        val pattern = (clockTimeFormat(Locale.ENGLISH) as SimpleDateFormat).toPattern()
        assertTrue(pattern, pattern.contains("a"))
    }
}
