package org.pecha.app.core.error

import retrofit2.HttpException

/**
 * The one place repositories turn exceptions into failures. Ported from
 * Flutter `lib/core/error/exception_mapper.dart`.
 */
object ExceptionMapper {
    /** Maps [exception] to its [Failure], prefixing the message with "[context]: ". */
    fun map(exception: Throwable, context: String? = null): Failure {
        val prefix = if (context != null) "$context: " else ""
        return when (val e = unwrap(exception)) {
            is AuthenticationException -> AuthenticationFailure(prefix + e.message)
            is AuthorizationException -> AuthorizationFailure(prefix + e.message, e.code, e.detail)
            is NotFoundException -> NotFoundFailure(prefix + e.message)
            is NetworkException -> NetworkFailure(prefix + e.message)
            is ServerException -> ServerFailure(prefix + e.message)
            is ValidationException -> ValidationFailure(prefix + e.message, e.code)
            is RateLimitException -> RateLimitFailure(prefix + e.message, e.retryAfterSeconds)
            is CacheException -> CacheFailure(prefix + e.message)
            is PairingException -> PairingFailure(prefix + e.message)
            is java.io.IOException -> NetworkFailure(prefix + "Network error")
            else -> UnknownFailure(prefix + (e.message ?: e.toString()))
        }
    }

    /**
     * Error responses normally arrive as [AppException] from the error
     * interceptor. A Retrofit [HttpException] only appears if a call bypassed
     * it; it is converted the same way so it never shows as raw text.
     */
    private fun unwrap(exception: Throwable): Throwable = when (exception) {
        is HttpException -> ErrorResponses.toException(
            status = exception.code(),
            body = exception.response()?.errorBody()?.string(),
            retryAfter = exception.response()?.headers()?.get("Retry-After"),
        )
        else -> exception
    }
}
