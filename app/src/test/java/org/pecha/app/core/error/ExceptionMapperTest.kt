package org.pecha.app.core.error

import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ExceptionMapperTest {
    @Test
    fun `each exception maps to its failure with the context prefix`() {
        assertEquals(NetworkFailure("Plans: offline"), ExceptionMapper.map(NetworkException("offline"), "Plans"))
        assertEquals(ValidationFailure("bad", "CODE"), ExceptionMapper.map(ValidationException("bad", "CODE")))
        assertEquals(AuthorizationFailure("Forbidden", "GUEST_NOT_ALLOWED"), ExceptionMapper.map(AuthorizationException("Forbidden", "GUEST_NOT_ALLOWED")))
        assertEquals(NotFoundFailure("gone"), ExceptionMapper.map(NotFoundException("gone")))
        assertEquals(UnknownFailure("x: boom"), ExceptionMapper.map(IllegalStateException("boom"), "x"))
    }

    @Test
    fun `a raw IO error is a network failure, never raw text`() {
        assertEquals(NetworkFailure("Network error"), ExceptionMapper.map(SocketTimeoutException("timeout")))
    }

    @Test
    fun `outcome maps throws and rethrows cancellation`() {
        assertEquals(Outcome.Success(1), outcome { 1 })
        assertEquals(Outcome.Error(ServerFailure("Load: down")), outcome("Load") { throw ServerException("down") })
        assertThrows(CancellationException::class.java) { outcome { throw CancellationException("stop") } }
    }
}
