package org.pecha.app.core.error

import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.UnknownHostException
import retrofit2.HttpException

/** Why something could not be loaded, as the person should be told it. Ported from Flutter `LoadErrorKind`. */
enum class LoadErrorKind {
    /** The phone could not reach the server: "check your connection". */
    Connection,

    /** The server answered with an error, or the app is set up wrong: worth trying again later. */
    Server,

    /** There is nothing there: "no content". */
    Missing,

    /** The server refused the session or the app's key (401). Shown as the service's fault. */
    SignedOut,

    /** The person may not see or do this (403). */
    Forbidden,

    /** Too many requests in a short time (429): "wait a moment". */
    RateLimited,
}

/**
 * The [LoadErrorKind] of [error]: an [AppException], a [Failure], a Retrofit
 * [HttpException], a socket or timeout error, or anything else thrown. Only
 * a missing resource, a failed connection, a refused session or permission,
 * or a rate limit says so; every other error is the server's or the setup's,
 * never the person's connection. Flutter `loadErrorKindOf`.
 */
fun loadErrorKindOf(error: Any?): LoadErrorKind = when (error) {
    is NetworkException, is NetworkFailure,
    is UnknownHostException, is ConnectException, is SocketException, is InterruptedIOException,
    -> LoadErrorKind.Connection
    is NotFoundException, is NotFoundFailure -> LoadErrorKind.Missing
    is AuthenticationException, is AuthenticationFailure -> LoadErrorKind.SignedOut
    is AuthorizationException, is AuthorizationFailure -> LoadErrorKind.Forbidden
    is RateLimitException, is RateLimitFailure -> LoadErrorKind.RateLimited
    is HttpException -> when (error.code()) {
        404 -> LoadErrorKind.Missing
        401 -> LoadErrorKind.SignedOut
        403 -> LoadErrorKind.Forbidden
        429 -> LoadErrorKind.RateLimited
        else -> LoadErrorKind.Server
    }
    else -> LoadErrorKind.Server
}
