package org.pecha.app.core.network

/**
 * Per-request switches, Flutter's Dio `extra` flags. Pass as a Retrofit
 * `@Tag` parameter, or `Request.Builder().tag(RequestFlags::class.java, …)`.
 */
data class RequestFlags(
    /** Send without the token even on a protected or optional route (Flutter `anonymous`). */
    val anonymous: Boolean = false,
    /** Don't retry on timeouts or connection errors (Flutter `no_retry`). */
    val noRetry: Boolean = false,
    /** A 401 goes straight to the caller, without a token refresh (Flutter `no_auth_refresh`). */
    val noAuthRefresh: Boolean = false,
    /** Neither read from nor stored in the GET cache (Flutter `no_cache`). */
    val noCache: Boolean = false,
)

internal val okhttp3.Request.flags: RequestFlags
    get() = tag(RequestFlags::class.java) ?: RequestFlags()
