package org.pecha.app.core.network

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.TimeZone
import javax.net.ssl.SSLException
import okhttp3.Interceptor
import okhttp3.Response
import org.pecha.app.core.error.AppException
import org.pecha.app.core.error.ErrorResponses
import org.pecha.app.core.error.NetworkException

/**
 * Where the bearer token comes from. Part 2 of the core foundation supplies
 * the real one (refreshing when the token is about to expire); until then
 * [NoTokens] is bound. Flutter: `TokenProvider` / `AuthService.getValidAccessToken`.
 */
fun interface TokenProvider {
    /** A valid access token, or null for no session. Never throws. */
    suspend fun token(): String?
}

object NoTokens : TokenProvider {
    override suspend fun token(): String? = null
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
 * Adds the bearer token on [ProtectedRoutes] (always) and optional routes
 * (when there is a token). Flutter: `AuthInterceptor`.
 */
class AuthInterceptor(private val tokens: TokenProvider) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = ProtectedRoutes.apiPath(request.url.encodedPath)
        if (request.flags.anonymous || path == null) return chain.proceed(request)
        val protected = ProtectedRoutes.isProtected(path)
        if (!protected && !ProtectedRoutes.isOptional(path)) return chain.proceed(request)
        // OkHttp runs interceptors on its own threads, so blocking here is fine.
        val token = runCatching { kotlinx.coroutines.runBlocking { tokens.token() } }.getOrNull()
        if (token == null) {
            if (protected) android.util.Log.w(TAG, "No token for protected ${request.method} $path")
            return chain.proceed(request)
        }
        return chain.proceed(request.newBuilder().header("Authorization", "Bearer $token").build())
    }

    private companion object {
        const val TAG = "AuthInterceptor"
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
        throw ErrorResponses.toException(response.code, body, retryAfter)
    }

    companion object {
        fun networkException(e: IOException, canceled: Boolean): NetworkException = when {
            canceled -> NetworkException("Request cancelled")
            e is SocketTimeoutException || (e is InterruptedIOException && e.message?.contains("timeout", true) == true) ->
                NetworkException("Connection timeout")
            e is UnknownHostException || e is ConnectException || e is NoRouteToHostException ->
                NetworkException("No internet connection")
            e is SSLException -> NetworkException("Invalid SSL certificate")
            else -> NetworkException("Network error")
        }
    }
}
