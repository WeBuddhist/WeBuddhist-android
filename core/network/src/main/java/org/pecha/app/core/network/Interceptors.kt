package org.pecha.app.core.network

import android.util.Log
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.TimeZone
import javax.net.ssl.SSLException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Interceptor
import okhttp3.Response
import org.pecha.app.core.error.AppException
import org.pecha.app.core.error.ErrorResponses
import org.pecha.app.core.error.NetworkException

/**
 * Where the bearer token comes from: `AuthService`, which renews it when it
 * is about to expire. Flutter: `TokenProvider` / `getValidAccessToken`.
 */
fun interface TokenProvider {
    /** A valid access token, or null for no session. Never throws. */
    suspend fun token(): String?
}

object NoTokens : TokenProvider {
    override suspend fun token(): String? = null
}

/** What the client does when the server refuses a request's identity. Implemented by `AuthService`. */
interface ReactiveAuth {
    /** A new token to replay the request with, or null (the session may have ended meanwhile). */
    suspend fun refreshAfterRejection(): String?

    /** A 403 `GUEST_NOT_ALLOWED`: the app asks the guest to sign in. The request still fails for its caller. */
    fun guestNotAllowed()
}

object NoReactiveAuth : ReactiveAuth {
    override suspend fun refreshAfterRejection(): String? = null

    override fun guestNotAllowed() = Unit
}

/**
 * Adds `X-Timezone: <IANA id>` to every request; the API uses it to work out
 * "today" in the user's calendar (`/verse-of-day/today`). Falls back to UTC.
 */
class TimezoneInterceptor(private val zoneId: () -> String = { TimeZone.getDefault().id }) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header(HEADER) != null) return chain.proceed(request)
        val zone = runCatching { zoneId() }.getOrNull()?.takeIf { it.isNotBlank() } ?: "UTC"
        return chain.proceed(request.newBuilder().header(HEADER, zone).build())
    }

    companion object {
        const val HEADER = "X-Timezone"
    }
}

/**
 * The bearer, and its renewal when the server refuses it. Flutter:
 * `AuthInterceptor` plus the auth half of `RetryInterceptor`.
 *
 * - Adds the bearer on [ProtectedRoutes] (always) and optional routes (when
 *   there is a token).
 * - A 401, or a 403 to a protected or optional request sent *without* a
 *   bearer (FastAPI's HTTPBearer answers a missing header with 403), gets one
 *   refresh shared with every other caller, then one replay with the new
 *   token. A 403 that carried a bearer is a real permissions answer and goes
 *   to the caller.
 * - A 403 `GUEST_NOT_ALLOWED` tells [ReactiveAuth.guestNotAllowed] and goes
 *   to the caller.
 * - Requests marked [RequestFlags.noAuthRefresh] or [RequestFlags.anonymous]
 *   get their 401 as it is.
 */
class AuthInterceptor(
    private val tokens: TokenProvider,
    private val reactive: ReactiveAuth = NoReactiveAuth,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val flags = request.flags
        val path = ProtectedRoutes.apiPath(request.url.encodedPath)
        val routed = path != null && (ProtectedRoutes.isProtected(path) || ProtectedRoutes.isOptional(path))
        // OkHttp runs interceptors on its own threads, so blocking here is fine.
        val token = if (routed && !flags.anonymous) runBlocking { tokens.token() } else null
        if (token == null && path != null && ProtectedRoutes.isProtected(path) && !flags.anonymous) {
            Log.w(TAG, "No token for protected ${request.method} $path")
        }
        val sent = if (token != null) request.withBearer(token) else request
        val response = chain.proceed(sent)
        if (flags.anonymous || flags.noAuthRefresh) return response

        if (response.code == 403 && response.detail() == GUEST_NOT_ALLOWED) {
            Log.i(TAG, "Guest not allowed: $path")
            reactive.guestNotAllowed()
            return response
        }
        val authFailure = response.code == 401 || (response.code == 403 && token == null && routed)
        if (!authFailure) return response

        Log.i(TAG, "Refreshing the token after ${response.code} on ${request.method} ${path ?: request.url.encodedPath}")
        val fresh = runBlocking { reactive.refreshAfterRejection() } ?: return response
        response.close()
        return chain.proceed(request.withBearer(fresh))
    }

    private fun okhttp3.Request.withBearer(token: String) = newBuilder().header("Authorization", "Bearer $token").build()

    /** FastAPI's text `detail`, read without consuming the body the caller gets. */
    private fun Response.detail(): String? = runCatching {
        val json = Json.parseToJsonElement(peekBody(16_384).string()) as? JsonObject
        (json?.get("detail") as? JsonPrimitive)?.takeIf { it.isString }?.content
    }.getOrNull()

    companion object {
        private const val TAG = "AuthInterceptor"

        /** `detail` of that 403 (backend `guest_access`). */
        const val GUEST_NOT_ALLOWED = "GUEST_NOT_ALLOWED"
    }
}

/**
 * Retries timeouts and connection errors, up to 3 times after 1, 2 and 4 s,
 * for any method unless the request is marked [RequestFlags.noRetry]. HTTP
 * error responses are never retried here. Flutter: `RetryInterceptor`'s
 * network half.
 */
class NetworkRetryInterceptor(
    private val delaysMillis: List<Long> = listOf(1_000, 2_000, 4_000),
    private val sleep: (Long) -> Unit = Thread::sleep,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var attempt = 0
        while (true) {
            try {
                return chain.proceed(request)
            } catch (e: IOException) {
                if (request.flags.noRetry || !isRetryable(e) || chain.call().isCanceled() || attempt >= delaysMillis.size) throw e
                sleep(delaysMillis[attempt++])
            }
        }
    }

    private fun isRetryable(e: IOException): Boolean = when (e) {
        is AppException -> false
        is SocketTimeoutException, is ConnectException, is UnknownHostException, is NoRouteToHostException -> true
        is SSLException -> false
        is InterruptedIOException -> e.message?.contains("timeout", ignoreCase = true) == true
        else -> e.message?.let { m -> listOf("reset", "connection", "socket", "stream").any { m.contains(it, true) } } == true
    }
}

/**
 * Turns error responses and network failures into typed [AppException]s.
 * The outermost interceptor, so whatever happens inside reaches the caller
 * typed. Flutter: `ErrorInterceptor`.
 */
class ErrorInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = try {
            chain.proceed(chain.request())
        } catch (e: AppException) {
            throw e
        } catch (e: IOException) {
            throw networkException(e, chain.call().isCanceled())
        }
        if (response.isSuccessful) return response
        val body = response.body.string()
        val retryAfter = response.header("Retry-After")
        response.close()
        throw ErrorResponses.toException(response.code, body, retryAfter, sentWithBearer = response.request.header("Authorization") != null)
    }

    companion object {
        fun networkException(e: IOException, canceled: Boolean): NetworkException = when {
            canceled -> NetworkException("Request cancelled")
            e is SocketTimeoutException || (e is InterruptedIOException && e.message?.contains("timeout", true) == true) ->
                NetworkException("Connection timeout", notSent = isConnectTimeout(e))
            e is UnknownHostException || e is ConnectException || e is NoRouteToHostException ->
                NetworkException("No internet connection", notSent = true)
            e is SSLException -> NetworkException("Invalid SSL certificate")
            else -> NetworkException("Network error")
        }

        /** OkHttp's timeout while connecting ("failed to connect to … after …", "connect timed out"), before anything is sent. */
        private fun isConnectTimeout(e: IOException): Boolean {
            val m = e.message ?: return false
            return m.startsWith("failed to connect", ignoreCase = true) || m.contains("connect timed out", ignoreCase = true)
        }
    }
}
