package org.pecha.app.core.error

import java.io.IOException
import kotlinx.serialization.json.JsonObject

/**
 * Typed errors that datasources throw. Repositories catch them and turn them
 * into a [Failure] with [ExceptionMapper.map]. Ported from Flutter
 * `lib/core/error/exceptions.dart`.
 *
 * They extend [IOException] so OkHttp interceptors can throw them and
 * Retrofit passes them to the caller unchanged.
 */
sealed class AppException(override val message: String) : IOException(message)

/** [notSent]: the request never left the phone (no connection was made), so resending it cannot repeat it. */
class NetworkException(message: String, val notSent: Boolean = false) : AppException(message)

/** [statusCode]: the HTTP status, when the server answered (5xx or an unexpected one). */
class ServerException(message: String, val statusCode: Int? = null) : AppException(message)

class CacheException(message: String) : AppException(message)

/**
 * 400 and 409. [code] is the server's machine code, such as
 * `GUEST_NAME_REQUIRED`; [statusCode] tells a conflict (409: already
 * bookmarked, a time block at that time) from a refusal (400).
 */
class ValidationException(message: String, val code: String? = null, val statusCode: Int? = null) : AppException(message)

/** 401. */
class AuthenticationException(message: String) : AppException(message)

/**
 * 403. [code] is set for coded refusals such as `GUEST_NOT_ALLOWED` or
 * `GROUP_BANNED`; [detail] is the body's `detail` object, for refusals that
 * carry more, such as a ban's `expires_at`. [sentWithBearer] is false when
 * the request went without a token: the backend answers a missing header
 * with 403 too, which is a session problem rather than a refusal.
 */
class AuthorizationException(
    message: String,
    val code: String? = null,
    val detail: JsonObject? = null,
    val sentWithBearer: Boolean = true,
) : AppException(message)

/** 404, keeping the server's reason when it gave one. */
class NotFoundException(message: String) : AppException(message)

class PairingException(message: String) : AppException(message)

/** 429. [retryAfterSeconds] comes from the `Retry-After` header when present. */
class RateLimitException(message: String, val retryAfterSeconds: Long? = null) : AppException(message)
