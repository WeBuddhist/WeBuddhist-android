package org.pecha.app.core.auth

import android.util.Log
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.pecha.app.core.network.ReactiveAuth
import org.pecha.app.core.network.TokenProvider

class AuthException(message: String, val code: String? = null, val retryAfterSeconds: Long? = null) : Exception(message)

/** Who is using the app. */
sealed interface SessionState {
    /** Not read yet (before [AuthService.initialize]). */
    data object Loading : SessionState

    data object SignedOut : SessionState

    /** A guest without a backend account (only the guest-mode flag). */
    data object LocalGuest : SessionState

    /** A guest whose backend account's tokens are the session. */
    data class GuestAccount(val userId: String?) : SessionState

    data class SignedIn(val userId: String?) : SessionState
}

sealed interface SessionEvent {
    /** The session ended without the person signing out (a refused refresh). */
    data object Expired : SessionEvent

    /** The backend keeps what was asked for to full accounts (403 `GUEST_NOT_ALLOWED`): ask the guest to sign in. */
    data object GuestNotAllowed : SessionEvent
}

/** Moves the Flutter app's session over, once, before anything reads it. */
fun interface SessionMigration {
    suspend fun runOnce()
}

/**
 * The session: the backend's access and refresh tokens, renewed as needed.
 * Ported from Flutter `AuthService` (session, refresh and guest parts; the
 * Firebase sign-ins come with part 3 of the core foundation plan).
 *
 * - The bearer is renewed ahead of a request when it has under
 *   [Jwt.MIN_TTL_SECONDS] left, and after the server refuses it
 *   ([refreshAfterRejection], from the HTTP client).
 * - One refresh at a time: every caller shares the call in flight, which runs
 *   in its own scope so a caller that gives up does not cancel it for others.
 * - A *generation* bumped on every sign-in and sign-out, so a refresh that
 *   began under one session can neither store its token in the next nor
 *   end it.
 * - A 401 to the refresh token ends the session; another 4xx is a refusal
 *   that keeps the tokens; 5xx, timeouts and no connection are transient.
 *   A guest account whose refresh is refused is brought back from the
 *   device key first.
 */
class AuthService(
    private val tokens: SessionTokenStore,
    private val api: AuthTokenApi,
    private val deviceKeys: GuestDeviceKeyStore,
    private val prefs: AuthPrefs,
    private val migration: SessionMigration = SessionMigration {},
    private val now: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val refreshTimeoutMillis: Long = 20_000,
) : TokenProvider, ReactiveAuth {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<SessionEvent> = _events.asSharedFlow()

    /** Bumped on every sign-in and sign-out. */
    private val generation = AtomicInteger()

    /** Bumped when a sign-in starts or the session ends, so a sign-in the person left is dropped. */
    private val loginAttempt = AtomicInteger()

    private val inflightLock = Any()
    private var inflight: Deferred<String>? = null

    private val initLock = Mutex()

    @Volatile private var initialized = false

    /** Moves the Flutter session over (first launch only) and reads who is signed in. Safe to call often. */
    suspend fun initialize() {
        if (initialized) return
        initLock.withLock {
            if (initialized) return
            migration.runOnce()
            _state.value = readState()
            initialized = true
        }
    }

    private suspend fun readState(): SessionState {
        val stored = try {
            tokens.read()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Indeterminate: keep who the markers say, and let a refresh decide.
            Log.w(TAG, "Could not read the session at startup: ${e.javaClass.simpleName}")
            val id = io { prefs.currentUserId }
            return if (io { prefs.isGuestAccount }) SessionState.GuestAccount(id) else if (id != null) SessionState.SignedIn(id) else SessionState.SignedOut
        }
        return when {
            stored != null && io { prefs.isGuestAccount } -> SessionState.GuestAccount(Jwt.subject(stored.accessToken))
            stored != null -> SessionState.SignedIn(Jwt.subject(stored.accessToken))
            io { prefs.isGuestMode } -> SessionState.LocalGuest
            else -> SessionState.SignedOut
        }
    }

    // ========== Session ==========

    /** For the HTTP client: a valid bearer, or null. Never throws (except cancellation). */
    override suspend fun token(): String? = try {
        getValidAccessToken()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The bearer, renewed first when within [Jwt.MIN_TTL_SECONDS] of expiry. Throws [AuthException] `no_session` without one. */
    suspend fun getValidAccessToken(): String {
        initialize()
        val stored = readSession()
        if (!Jwt.isExpired(stored.accessToken, now())) return stored.accessToken
        return refresh()
    }

    /** The stored session, with the access token renewed first when about to expire. */
    suspend fun getCredentials(): SessionTokens {
        initialize()
        val stored = readSession()
        if (!Jwt.isExpired(stored.accessToken, now())) return stored
        return stored.withAccessToken(refresh())
    }

    /** The server refused the current access token: get a new one whatever its expiry says. */
    suspend fun forceRefreshAccessToken(): String {
        initialize()
        return refresh()
    }

    private suspend fun readSession(): SessionTokens = tokens.read() ?: throw AuthException("No session", NO_SESSION)

    /** All concurrent callers share one call. */
    private suspend fun refresh(): String {
        val call = synchronized(inflightLock) {
            inflight ?: scope.async { runRefresh() }.also { started ->
                inflight = started
                started.invokeOnCompletion { synchronized(inflightLock) { if (inflight === started) inflight = null } }
            }
        }
        return call.await()
    }

    private suspend fun runRefresh(): String {
        val gen = generation.get()
        val stored = readSession()
        val accessToken = try {
            withTimeoutOrNull(refreshTimeoutMillis) { api.refreshAccessToken(stored.refreshToken) }
                ?: throw AuthException("Refresh timed out")
        } catch (e: AuthApiException) {
            // The person signed out or in again while this was on the wire: the
            // answer is about a session that has ended, and must not end the new one.
            if (gen != generation.get()) throw AuthException("Session changed during refresh")
            if (e.statusCode == 401 && io { prefs.isGuestAccount }) {
                // A guest's refresh token lasts 30 days; then the device key brings the guest back.
                renewGuest(gen)?.let { return it.accessToken }
            }
            if (e.statusCode == 401) {
                // Asking again can never succeed. Remove the dead tokens so later
                // calls and launches see "no session" without another round trip.
                Log.w(TAG, "The backend rejected the refresh token; clearing the session")
                runCatching { tokens.clear() }.onFailure { Log.w(TAG, "Failed to clear rejected tokens: $it") }
                throw AuthException("Refresh token rejected: ${e.detail.orEmpty()}", REFRESH_REJECTED)
            }
            if (e.statusCode in 400..499) throw AuthException("Refresh refused (HTTP ${e.statusCode})", REFRESH_REFUSED)
            throw e // 5xx: the backend is unwell, the session is not.
        }
        if (gen != generation.get()) throw AuthException("Session changed during refresh")
        tokens.write(stored.withAccessToken(accessToken))
        return accessToken
    }

    /**
     * Whether a session is stored. `false` is INDETERMINATE: a store that
     * could not be read is `false` too, so never sign out on it.
     */
    suspend fun hasValidCredentials(): Boolean = try {
        withTimeoutOrNull(10_000) { tokens.read() != null } ?: true.also { Log.w(TAG, "Session check timed out; assuming a session") }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Error checking the stored session: ${e.javaClass.simpleName}")
        false
    }

    // ========== Reactive path (from the HTTP client) ==========

    /**
     * After a 401 (or a bare 403): a new token to replay the request with, or
     * null. Ends the session only on positive evidence it is gone (nothing
     * stored, or a refresh the backend refused); a timeout, 5xx or keystore
     * error keeps it for a later request to try again.
     */
    override suspend fun refreshAfterRejection(): String? = try {
        forceRefreshAccessToken()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val lost = isSessionPermanentlyLost(e) || isTokenRenewalFailed(e)
        // A guest without an account has no session to lose.
        if (lost && (!io { prefs.isGuestMode } || io { prefs.isGuestAccount })) {
            Log.w(TAG, "Session is unrecoverable; ending it")
            handleSessionExpired()
        } else if (!lost) {
            Log.w(TAG, "Token refresh failed transiently; keeping the session: ${e.javaClass.simpleName}")
        }
        null
    }

    override fun guestNotAllowed() {
        _events.tryEmit(SessionEvent.GuestNotAllowed)
    }

    /** A guest account goes on as a guest without one; anyone else is signed out. Flutter: `AuthNotifier.handleSessionExpired`. */
    suspend fun handleSessionExpired() {
        val wasSignedOut = _state.value == SessionState.SignedOut
        if (io { prefs.isGuestAccount }) endGuestAccount() else localLogout()
        if (!wasSignedOut) _events.tryEmit(SessionEvent.Expired)
    }

    /** Signs out on this device: the tokens and every identity marker. The backend has no session to end. */
    suspend fun localLogout() {
        generation.incrementAndGet()
        loginAttempt.incrementAndGet()
        runCatching { tokens.clear() }.onFailure { Log.e(TAG, "Failed to clear session tokens", it) }
        runCatching { io { prefs.clearIdentity() } }.onFailure { Log.w(TAG, "Failed to clear identity markers: $it") }
        _state.value = SessionState.SignedOut
    }

    // ========== Guests ==========

    suspend fun isGuestMode(): Boolean = io { prefs.isGuestMode }

    suspend fun isGuestAccount(): Boolean = io { prefs.isGuestAccount }

    /** Goes on as a guest without an account. */
    suspend fun continueAsGuest() {
        io { prefs.isGuestMode = true }
        _state.value = SessionState.LocalGuest
    }

    /**
     * Signs this device's guest in, making the guest first when the device
     * has none: [name] is needed then, or this fails with [GUEST_NAME_REQUIRED_CODE].
     */
    suspend fun loginAsGuest(name: String? = null): GuestSession {
        try {
            initialize()
            val attempt = loginAttempt.incrementAndGet()
            val guest = requestGuest(name)
            if (attempt != loginAttempt.get()) throw AuthException("Login was cancelled by user", CANCELLED)
            generation.incrementAndGet()
            // Marked first: guest tokens found without the flag would pass for a
            // full account at the next launch. The flag without tokens is nothing.
            io {
                prefs.isGuestMode = true
                prefs.isGuestAccount = true
            }
            tokens.write(guest.tokens)
            _state.value = SessionState.GuestAccount(guest.userId)
            return guest
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw loginFailure(e)
        }
    }

    /**
     * New tokens for the signed-in guest from its device key. Null when the
     * backend no longer knows the guest; throws on a network failure or any
     * other refusal, which leaves the stored session as it is.
     */
    suspend fun renewGuestSession(): SessionTokens? = renewGuest(generation.get())

    private suspend fun renewGuest(gen: Int): SessionTokens? {
        val guest = try {
            requestGuest(null)
        } catch (e: AuthApiException) {
            // Without a name the backend only makes a guest, so asking for one
            // means it has none for this key. Anything else may pass.
            if (e.statusCode != 400 || e.detail != AuthTokenApi.GUEST_NAME_REQUIRED) throw e
            Log.w(TAG, "The backend no longer knows the guest")
            return null
        }
        if (gen != generation.get()) throw AuthException("Session changed during refresh")
        tokens.write(guest.tokens)
        return guest.tokens
    }

    /** `POST /auth/guest` with this device's key. A key the backend refuses as malformed (422) is replaced once. */
    private suspend fun requestGuest(name: String?): GuestSession {
        val key = deviceKeys.readOrCreate()
        return try {
            api.loginGuest(key, name)
        } catch (e: AuthApiException) {
            if (e.statusCode != 422) throw e
            Log.w(TAG, "The backend refused the device key; making a new one")
            api.loginGuest(deviceKeys.replace(), name)
        }
    }

    /**
     * Ends the guest's backend session but keeps guest mode: the guest goes
     * on without an account, and can get one again from the device key.
     */
    suspend fun endGuestAccount() {
        if (!io { prefs.isGuestAccount }) return
        generation.incrementAndGet()
        runCatching { tokens.clear() }.onFailure { Log.w(TAG, "Failed to clear the guest session: $it") }
        runCatching { io { prefs.isGuestAccount = false } }
        _state.value = SessionState.LocalGuest
    }

    /** One readable [AuthException] per failure, carrying no token or number. */
    private fun loginFailure(error: Exception): AuthException = when {
        error is AuthException -> error
        error is AuthApiException && error.statusCode == 400 && error.detail == AuthTokenApi.GUEST_NAME_REQUIRED ->
            AuthException("A new guest needs a name", GUEST_NAME_REQUIRED_CODE)
        error is AuthApiException && error.statusCode == 429 && error.detail == AuthTokenApi.TOO_MANY_GUEST_SIGNUPS ->
            AuthException("Too many guests from this network", TOO_MANY_GUEST_SIGNUPS_CODE, error.retryAfterSeconds)
        error is AuthApiException -> AuthException("Sign-in was refused (HTTP ${error.statusCode})", "http_${error.statusCode}")
        error is IOException -> AuthException("Network error during login", NETWORK)
        else -> AuthException("An unexpected error occurred during login").also { Log.e(TAG, "Unexpected login error", error) }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        private const val TAG = "AuthService"

        /** Nothing is stored, so there is no session. */
        const val NO_SESSION = "no_session"

        /** The backend answered 401 to the refresh token. The session is over. */
        const val REFRESH_REJECTED = "refresh_rejected"

        /** The backend refused the refresh with another 4xx. Terminal only where we know we are online. */
        const val REFRESH_REFUSED = "refresh_refused"

        const val CANCELLED = "cancelled"
        const val NETWORK = "network"
        const val GUEST_NAME_REQUIRED_CODE = "guest_name_required"
        const val TOO_MANY_GUEST_SIGNUPS_CODE = "too_many_guest_signups"

        /** Nothing stored, or a refresh token answered 401. Offline, timeouts and 5xx stay transient. */
        fun isSessionPermanentlyLost(error: Throwable) =
            error is AuthException && (error.code == NO_SESSION || error.code == REFRESH_REJECTED)

        /** Any refused refresh (4xx). Wider: in the reactive path the server just answered, so we are online. */
        fun isTokenRenewalFailed(error: Throwable) =
            error is AuthException && (error.code == REFRESH_REJECTED || error.code == REFRESH_REFUSED)
    }
}
