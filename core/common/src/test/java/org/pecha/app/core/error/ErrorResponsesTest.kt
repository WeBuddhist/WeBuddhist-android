package org.pecha.app.core.error

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter test/core/network/error_interceptor_code_test.dart, plus the status table. */
class ErrorResponsesTest {
    @Test
    fun `a bare code as detail is kept as the code`() {
        val e = ErrorResponses.toException(400, """{"detail":"EVENT_ENDED"}""") as ValidationException
        assertEquals("EVENT_ENDED", e.code)
        assertEquals("EVENT_ENDED", e.message)
    }

    @Test
    fun `a sentence as detail is the message, not a code`() {
        val e = ErrorResponses.toException(400, """{"detail":"Name is too long"}""") as ValidationException
        assertNull(e.code)
        assertEquals("Name is too long", e.message)
    }

    @Test
    fun `code and message at the top level, or inside detail`() {
        val top = ErrorResponses.toException(409, """{"code":"ACCOUNT_TAKEN","message":"Taken"}""") as ValidationException
        assertEquals("ACCOUNT_TAKEN" to "Taken", top.code to top.message)
        val inner = ErrorResponses.toException(400, """{"detail":{"code":"GUEST_NAME_REQUIRED","message":"Name?"}}""") as ValidationException
        assertEquals("GUEST_NAME_REQUIRED" to "Name?", inner.code to inner.message)
    }

    @Test
    fun `a conflict is told from a refusal by its status`() {
        assertEquals(409, (ErrorResponses.toException(409, null) as ValidationException).statusCode)
        assertEquals(400, (ErrorResponses.toException(400, null) as ValidationException).statusCode)
    }

    @Test
    fun `a 404 keeps the reason the server gave`() {
        assertEquals("not a member of this room", ErrorResponses.toException(404, """{"detail":"not a member of this room"}""").message)
        assertEquals("Resource not found", ErrorResponses.toException(404, null).message)
    }

    @Test
    fun `statuses map to their exception types`() {
        assertTrue(ErrorResponses.toException(401, "{}") is AuthenticationException)
        assertTrue(ErrorResponses.toException(403, "{}") is AuthorizationException)
        assertTrue(ErrorResponses.toException(500, "{}") is ServerException)
        assertEquals("HTTP 418: teapot", ErrorResponses.toException(418, """{"detail":"teapot"}""").message)
    }

    @Test
    fun `a 403 keeps its code so GUEST_NOT_ALLOWED can be recognised`() {
        val e = ErrorResponses.toException(403, """{"detail":"GUEST_NOT_ALLOWED"}""") as AuthorizationException
        assertEquals("GUEST_NOT_ALLOWED", e.code)
    }

    @Test
    fun `a 403 with detail error keeps it as the code, and keeps the detail`() {
        val e = ErrorResponses.toException(
            403,
            """{"detail":{"error":"GROUP_BANNED","message":"Cannot rejoin until 25 Sep 2026","expires_at":"2026-09-25T10:11:15.952092+00:00"}}""",
        ) as AuthorizationException
        assertEquals("GROUP_BANNED", e.code)
        assertEquals("2026-09-25T10:11:15.952092+00:00", e.detail?.get("expires_at")?.jsonPrimitive?.content)
    }

    @Test
    fun `429 reads Retry-After`() {
        val e = ErrorResponses.toException(429, """{"detail":"TOO_MANY_GUEST_SIGNUPS"}""", retryAfter = "120") as RateLimitException
        assertEquals(120L, e.retryAfterSeconds)
    }

    @Test
    fun `server errors read message, then detail, then the first validation msg`() {
        assertEquals("Boom", ErrorResponses.toException(500, """{"message":"Boom"}""").message)
        assertEquals("Down", ErrorResponses.toException(503, """{"detail":"Down"}""").message)
        assertEquals("field required", ErrorResponses.toException(502, """{"detail":[{"msg":"field required"}]}""").message)
        assertEquals("Server error (504)", ErrorResponses.toException(504, "<html>gateway</html>").message)
    }

    @Test fun `a 403 records whether the request carried a token`() {
        assertTrue((ErrorResponses.toException(403, "{}") as AuthorizationException).sentWithBearer)
        assertFalse((ErrorResponses.toException(403, "{}", sentWithBearer = false) as AuthorizationException).sentWithBearer)
    }
}
