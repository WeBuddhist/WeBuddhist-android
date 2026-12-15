package org.pecha.app.core.error

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class LoadErrorKindTest {
    private fun http(code: Int) = HttpException(Response.error<Any>(code, "".toResponseBody()))

    @Test
    fun `typed errors say their kind`() {
        assertEquals(LoadErrorKind.Connection, loadErrorKindOf(NetworkException("x")))
        assertEquals(LoadErrorKind.Connection, loadErrorKindOf(NetworkFailure("x")))
        assertEquals(LoadErrorKind.Connection, loadErrorKindOf(UnknownHostException()))
        assertEquals(LoadErrorKind.Connection, loadErrorKindOf(SocketTimeoutException()))
        assertEquals(LoadErrorKind.Missing, loadErrorKindOf(NotFoundFailure("x")))
        assertEquals(LoadErrorKind.SignedOut, loadErrorKindOf(AuthenticationException("x")))
        assertEquals(LoadErrorKind.Forbidden, loadErrorKindOf(AuthorizationFailure("x")))
        assertEquals(LoadErrorKind.RateLimited, loadErrorKindOf(RateLimitException("x")))
    }

    @Test
    fun `an HTTP error says its kind by status, anything else is the server's`() {
        assertEquals(LoadErrorKind.Missing, loadErrorKindOf(http(404)))
        assertEquals(LoadErrorKind.SignedOut, loadErrorKindOf(http(401)))
        assertEquals(LoadErrorKind.Forbidden, loadErrorKindOf(http(403)))
        assertEquals(LoadErrorKind.RateLimited, loadErrorKindOf(http(429)))
        assertEquals(LoadErrorKind.Server, loadErrorKindOf(http(500)))
        assertEquals(LoadErrorKind.Server, loadErrorKindOf(ServerFailure("Gateway timeout (504)")))
        assertEquals(LoadErrorKind.Server, loadErrorKindOf(IllegalStateException("boom")))
        assertEquals(LoadErrorKind.Server, loadErrorKindOf(null))
    }
}
