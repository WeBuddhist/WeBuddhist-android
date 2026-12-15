package org.pecha.app.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.LoadErrorKind
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.NotFoundFailure
import org.pecha.app.core.error.RateLimitFailure
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.error.ServerFailure

/** Flutter `error_state_widget_test` (the cause it reads), skeleton counts, durations, image keys. */
class SharedWidgetsTest {
    private fun kind(error: Any) = ErrorStates.kindOf(error)

    @Test
    fun `a server error does not blame the connection`() {
        listOf(
            ServerException("HTTP 422: Server error", 422),
            ServerFailure("getPlans: Server error (500)"),
            Exception("Failed to load segment: HTTP 422: Server error"),
            "Failed to load chants: HTTP 422: Server error",
            "Failed to load feed: 500",
        ).forEach { assertEquals(it.toString(), LoadErrorKind.Server, kind(it)) }
    }

    @Test
    fun `no connection says so, also from an error's text`() {
        listOf(
            NetworkFailure("No internet connection"),
            "Failed to load plans: No internet connection",
            "getPlans: Connection timeout",
            Exception("No internet connection"),
            Exception("Failed to load groups: Connection timeout"),
        ).forEach { assertEquals(it.toString(), LoadErrorKind.Connection, kind(it)) }
    }

    @Test
    fun `nothing there says no content`() {
        listOf(NotFoundFailure("Resource not found"), "Failed to load post: 404", Exception("Resource not found"))
            .forEach { assertEquals(it.toString(), LoadErrorKind.Missing, kind(it)) }
    }

    @Test
    fun `a refused session, permission or rate limit says which`() {
        assertEquals(LoadErrorKind.SignedOut, kind(AuthenticationFailure("Unauthorized")))
        assertEquals(LoadErrorKind.Forbidden, kind("Failed to load group: 403"))
        assertEquals(LoadErrorKind.RateLimited, kind(RateLimitFailure("Too many requests")))
    }

    @Test
    fun `a typed error is not second-guessed by its text`() {
        // "timeout" is in the text, but the type says the server answered.
        assertEquals(LoadErrorKind.Server, kind(ServerFailure("Gateway timeout (504)")))
    }

    @Test
    fun `skeletons fill the screen within their limits`() {
        assertEquals(4, Skeletons.planListRows(360f, null))
        assertEquals(3, Skeletons.planListRows(360f, 300f))
        assertEquals(5, Skeletons.planListRows(360f, 800f))
        assertEquals(8, Skeletons.planListRows(360f, 3000f))
        assertEquals(4, Skeletons.tagGridCards(360f, 100f))
        assertEquals(10, Skeletons.tagGridCards(360f, 800f))
    }

    @Test
    fun `audio times read minutes and seconds`() {
        assertEquals("0:00", formatAudioDuration(0))
        assertEquals("1:05", formatAudioDuration(65_400))
        assertEquals("75:04", formatAudioDuration(4_504_000))
    }

    @Test
    fun `presigned image URLs keep one cache key`() {
        assertEquals("https://x.s3.aws.com/a.webp", stableImageCacheKey("https://x.s3.aws.com/a.webp?X-Amz-Signature=1#f"))
        assertEquals("https://x/a.png", stableImageCacheKey("https://x/a.png"))
    }
}
