package org.pecha.app.core.l10n

import org.junit.Assert.assertEquals
import org.junit.Test

class TibetanDigitsTest {
    @Test
    fun `converts every digit`() = assertEquals("༠༡༢༣༤༥༦༧༨༩", toTibetanDigits("0123456789"))

    @Test
    fun `keeps other characters`() = assertEquals("༡.༥k ད༢", toTibetanDigits("1.5k ད2"))

    @Test
    fun `takes numbers`() = assertEquals("༡༣༡༦", toTibetanDigits(1316))

    @Test
    fun `converts back`() = assertEquals("108 days", fromTibetanDigits("༡༠༨ days"))
}
