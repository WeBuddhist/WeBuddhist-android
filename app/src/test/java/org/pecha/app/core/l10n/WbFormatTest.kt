package org.pecha.app.core.l10n

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** Ported from Flutter test/core/l10n/intl_format_locale_test.dart. */
class WbFormatTest {
    @Test
    fun `Tibetan formats in English, every other language in itself`() {
        assertEquals(Locale.ENGLISH, WbFormat.formatLocale("bo"))
        assertEquals("mr", WbFormat.formatLocale("mr").language)
        assertEquals(Locale.forLanguageTag("zh-Hans"), WbFormat.formatLocale("zh-Hans"))
    }

    @Test
    fun `numbers format`() {
        assertEquals("1,316", WbFormat.number(1316, "bo"))
        assertEquals("1,316", WbFormat.number(1316, "en"))
    }

    @Test
    fun `one-letter day periods switch to the 24-hour clock`() {
        assertEquals("jm", WbFormat.clockSkeleton(Locale.ENGLISH))
        assertEquals("jm", WbFormat.clockSkeleton(arrayOf("AM", "PM")))
        // intl's Marathi: "६:०० p" reads as a typo
        assertEquals("Hm", WbFormat.clockSkeleton(arrayOf("a", "p")))
    }
}
