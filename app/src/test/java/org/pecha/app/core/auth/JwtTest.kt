package org.pecha.app.core.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JwtTest {
    @Test
    fun `a token with an hour left is fresh`() = assertFalse(Jwt.isExpired(jwt(3600)))

    @Test
    fun `a token within two minutes of expiry counts as expired`() = assertTrue(Jwt.isExpired(jwt(60)))

    @Test
    fun `an unreadable token counts as expired`() {
        assertTrue(Jwt.isExpired("not-a-jwt"))
        assertTrue(Jwt.isExpired("a.b.c"))
    }

    @Test
    fun `subject is the user id, or null`() {
        assertEquals("u-9", Jwt.subject(jwt(sub = "u-9")))
        assertNull(Jwt.subject("x.y.z"))
    }
}
