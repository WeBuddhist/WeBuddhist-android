package org.pecha.app.feature.auth.ui

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Flutter `phone_login_screen_test` (`composeE164`), and the country list. */
class PhoneNumbersTest {
    @Test
    fun `joins the country code and the national number`() {
        assertEquals("+919876543210", composeE164("91", "98765 43210"))
        assertEquals("+14155550100", composeE164("1", "(415) 555-0100"))
    }

    @Test
    fun `drops a leading trunk zero`() {
        assertEquals("+447700900123", composeE164("44", "07700 900123"))
    }

    @Test
    fun `takes a number typed with its own plus as complete`() {
        assertEquals("+14155550100", composeE164("91", "+1 415 555 0100"))
    }

    @Test
    fun `refuses what cannot be a phone number`() {
        listOf("", "000", "12", "1234567890123456", "+0123456789").forEach { assertNull(it, composeE164("91", it)) }
    }

    @Test
    fun `input filters keep what Flutter's formatters keep`() {
        assertEquals("+91 (98) 765-43", filterPhoneInput("+91 (98) 765-43abc"))
        assertEquals(20, filterPhoneInput("1".repeat(30)).length)
        assertEquals("123456", filterCodeInput("12a3 4567"))
    }

    @Test
    fun `countries default to the phone's region, else India`() {
        assertEquals("NP", Countries.default("np").code)
        assertEquals("IN", Countries.default(null).code)
        assertEquals("IN", Countries.default("ZZ").code)
        assertEquals("977", Countries.of("NP")!!.dialCode)
        assertEquals("1", Countries.of("US")!!.dialCode)
    }

    @Test
    fun `flags come from the regional indicator letters`() {
        assertEquals("🇮🇳", Countries.of("IN")!!.flag)
    }

    @Test
    fun `names fall back to English where the locale has none`() {
        assertEquals("India", Countries.of("IN")!!.name(Locale.ENGLISH))
        assertEquals(Countries.all.size, Countries.all.map { it.code }.toSet().size)
    }
}
