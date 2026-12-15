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
import kotlinx.coroutines.launch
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

/**
 * Whether going from [previous] to [next] changes whose data the app may
 * show: signing in or out (a guest account counts as signed in), or
 * switching between a guest account and a full one, or between accounts.
 * Flutter `user_session_bootstrap.dart`.
 */
fun accountChanged(previous: SessionState, next: SessionState): Boolean {
    fun SessionState.signedIn() = this is SessionState.SignedIn || this is SessionState.GuestAccount
    fun SessionState.userId() = (this as? SessionState.SignedIn)?.userId ?: (this as? SessionState.GuestAccount)?.userId
    if (previous.signedIn() != next.signedIn()) return true
    if (!next.signedIn()) return false
    return previous::class != next::class || previous.userId() != next.userId()
}

/** Moves the Flutter app's session over, once, before anything reads it. */
fun interface SessionMigration {
    suspend fun runOnce()
}

/**
 * The session: the backend's access and refresh tokens, renewed as needed.
 * Ported from Flutter `AuthService`, with the parts of `AuthNotifier` that
 * decide what is stored on sign-in (the local user id, guest mode).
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
    private val firebase: FirebaseSignIn = FirebaseSignIn.Unavailable,
    /** Called when the account changes ([accountChanged]): drops the last account's cached responses. */
    private val onAccountChanged: () -> Unit = {},
) : TokenProvider, ReactiveAuth {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private fun setState(next: SessionState) {
        val previous = _state.value
        _state.value = next
        if (accountChanged(previous, next)) onAccountChanged()
    }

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
            setState(readState())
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
            stored != null && io { prefs.isGuestAccount } -> SessionState.GuestAccount(localUserIdFor(stored.accessToken))
            stored != null -> SessionState.SignedIn(localUserIdFor(stored.accessToken))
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
        forgetPhoneCodes()
        scope.launch { firebase.signOutProviders() }
        setState(SessionState.SignedOut)
    }

    /** The stored tokens as they are, without renewing (debug screen). */
    suspend fun storedTokens(): SessionTokens? = runCatching { tokens.read() }.getOrNull()

    /**
     * Debug only: replaces the access token with one that looks fresh but
     * the server refuses, to exercise the reactive refresh on the next request.
     */
    suspend fun debugCorruptAccessToken() {
        val stored = tokens.read() ?: return
        val parts = stored.accessToken.split('.')
        if (parts.size != 3) return
        tokens.write(stored.withAccessToken("${parts[0]}.${parts[1]}.invalid-signature"))
    }

    /** Puts [state] on the flow. For startup, which decides it from more than the store. */
    fun publish(state: SessionState) {
        setState(state)
    }

    /**
     * The id local data is keyed by for the account in [accessToken]: its
     * backend user id, or, for the account signed in when sign-in moved from
     * Auth0 to Firebase, the id it had then, so data recorded before that
     * update is still found. Flutter: `AuthNotifier._localUserIdFor`.
     */
    suspend fun localUserIdFor(accessToken: String): String? {
        val backendUserId = Jwt.subject(accessToken) ?: return null
        return try {
            io {
                if (prefs.string(AuthPrefs.LEGACY_AUTH0_BACKEND_USER_ID) != backendUserId) {
                    backendUserId
                } else {
                    prefs.string(AuthPrefs.LEGACY_AUTH0_USER_ID)?.ifEmpty { null } ?: backendUserId
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            backendUserId
        }
    }

    // ========== Sign-in ==========

    /**
     * Runs before a guest's sign-in is exchanged, while the guest's session
     * still works: the exchange revokes it, so what the phone still holds for
     * the guest (mala counts not yet sent) must go out first. Best effort,
     * capped at [beforeGuestSignInTimeoutMillis]; never stops the sign-in.
     */
    @Volatile var beforeGuestSignIn: (suspend () -> Unit)? = null
    var beforeGuestSignInTimeoutMillis = 5_000L

    private val phoneLock = Any()

    /** The session an SMS code is becoming, by verification id: Android reading the SMS and the typed code share one exchange. */
    private val phoneSessions = mutableMapOf<String, Deferred<SessionTokens>>()

    /** Verification ids whose code was typed: that sign-in hands the session to the code screen, so the automatic one does not. */
    private val typedPhoneCodes = mutableSetOf<String>()

    @Volatile private var guestMergedIntoAccount = false

    /** Whether the last sign-in was a guest's into an account that already existed. Reads true once, for the note that says so. */
    fun takeGuestMergedIntoAccount(): Boolean = guestMergedIntoAccount.also { guestMergedIntoAccount = false }

    suspend fun loginWithGoogle(host: SignInHost): SessionTokens = login(METHOD_GOOGLE) { firebase.signInWithGoogle(host) }

    /** How a phone sign-in continues after the number was sent. */
    sealed interface PhoneLoginStart {
        class CodeSent(
            val verificationId: String,
            val resendToken: PhoneResendToken?,
            /** The session when Android reads the SMS and signs in by itself; null when it does not, or the code was typed first. */
            val autoSignIn: Deferred<SessionTokens?>?,
        ) : PhoneLoginStart

        /** Android verified the number without a code. */
        class SignedIn(val tokens: SessionTokens) : PhoneLoginStart
    }

    /** Sends an SMS code to [phoneNumber] (E.164). */
    suspend fun requestPhoneCode(host: SignInHost, phoneNumber: String, resendToken: PhoneResendToken? = null): PhoneLoginStart = try {
        initialize()
        val attempt = loginAttempt.incrementAndGet()
        forgetPhoneCodes()
        when (val start = firebase.verifyPhoneNumber(host, phoneNumber, resendToken)) {
            is PhoneVerificationStart.CodeSent ->
                PhoneLoginStart.CodeSent(start.verificationId, start.resendToken, autoSignIn(start.verificationId, start.autoVerified, attempt))
            is PhoneVerificationStart.AutoVerified -> PhoneLoginStart.SignedIn(exchange(METHOD_PHONE, start.proof, attempt))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw loginFailure(e)
    }

    private fun autoSignIn(verificationId: String, autoVerified: Deferred<FirebaseProof?>?, attempt: Int): Deferred<SessionTokens?>? {
        if (autoVerified == null) return null
        return scope.async {
            val proof = autoVerified.await() ?: return@async null
            try {
                val tokens = phoneSession(verificationId) { exchange(METHOD_PHONE, proof, attempt) }.await()
                // The code was typed in meanwhile: that sign-in hands the session over.
                if (synchronized(phoneLock) { verificationId in typedPhoneCodes }) null else tokens
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Automatic phone sign-in did not finish: ${e.javaClass.simpleName}")
                null
            }
        }
    }

    /** The person left the code screen: an automatic sign-in Android may still finish is dropped. */
    fun cancelPhoneSignIn() {
        loginAttempt.incrementAndGet()
        forgetPhoneCodes()
    }

    private fun forgetPhoneCodes() = synchronized(phoneLock) {
        phoneSessions.clear()
        typedPhoneCodes.clear()
    }

    /** Finishes a phone sign-in with the typed code, or joins the sign-in Android already started with it. */
    suspend fun loginWithPhoneCode(verificationId: String, smsCode: String): SessionTokens {
        val running = synchronized(phoneLock) {
            typedPhoneCodes += verificationId
            phoneSessions[verificationId]
        }
        if (running != null) {
            return try {
                running.await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw loginFailure(e)
            }
        }
        return phoneSession(verificationId) { login(METHOD_PHONE) { firebase.signInWithSmsCode(verificationId, smsCode) } }.await()
    }

    /** The exchange running (or done) for [verificationId], or a new one. A failed one is forgotten, so a mistyped code can be followed by the right one. */
    private fun phoneSession(verificationId: String, signIn: suspend () -> SessionTokens): Deferred<SessionTokens> = synchronized(phoneLock) {
        phoneSessions[verificationId] ?: scope.async { signIn() }.also { session ->
            phoneSessions[verificationId] = session
            session.invokeOnCompletion { error ->
                if (error != null) synchronized(phoneLock) { if (phoneSessions[verificationId] === session) phoneSessions.remove(verificationId) }
            }
        }
    }

    private suspend fun login(method: String, signIn: suspend () -> FirebaseProof): SessionTokens = try {
        initialize()
        val attempt = loginAttempt.incrementAndGet()
        val proof = signIn()
        exchange(method, proof, attempt)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw loginFailure(e)
    }

    private suspend fun exchange(method: String, proof: FirebaseProof, attempt: Int): SessionTokens {
        // A guest signing in keeps what they did as a guest: what is sent first
        // goes out on a session that works, then the token goes with the exchange.
        var guestToken = guestTokenForSignIn()
        throwIfLeft(attempt)
        if (guestToken != null) {
            runBeforeGuestSignIn()
            throwIfLeft(attempt)
            // The send may have renewed the guest's session, or found the guest gone.
            guestToken = guestTokenForSignIn()
            throwIfLeft(attempt)
        }
        val session = try {
            exchangeOnce(proof, proof.firstName, proof.lastName, guestToken)
        } catch (e: ProfileNamesRequiredException) {
            // A new account without a first and last name from the provider (phone
            // never shares one): filled in, and the owner names it afterwards. Only
            // on this second try, so an existing account never gets a made-up name.
            throwIfLeft(attempt)
            val names = AccountNames.complete(proof.firstName, proof.lastName)
            exchangeOnce(proof, names.first, names.last, guestToken)
        }
        throwIfLeft(attempt)
        // A new session *before* storing it, so a refresh begun under the old one
        // cannot overwrite or clear the tokens saved here.
        generation.incrementAndGet()
        tokens.write(session)
        // At once: a launch that found the flag beside the account's tokens would
        // renew them as a guest's, fail, and sign the account out.
        runCatching { io { prefs.isGuestAccount = false } }
        // The backend deleted the guest's device key when it took the guest in.
        if (guestToken != null) runCatching { deviceKeys.clear() }.onFailure { Log.w(TAG, "Failed to forget the guest device key: $it") }
        val guestId = guestToken?.let(Jwt::subject)
        val accountId = Jwt.subject(session.accessToken)
        guestMergedIntoAccount = guestId != null && accountId != null && guestId != accountId
        val userId = localUserIdFor(session.accessToken)
        runCatching {
            io {
                prefs.putString(AuthPrefs.SIGN_IN_METHOD, method)
                // Outlives sign-out: marks the "Last used" button next time.
                prefs.putString(AuthPrefs.LAST_SIGN_IN_METHOD, method)
                prefs.isGuestMode = false
                prefs.currentUserId = userId
            }
        }.onFailure { Log.w(TAG, "Failed to store the sign-in markers: $it") }
        setState(SessionState.SignedIn(userId))
        Log.i(TAG, "Signed in with $method; session tokens stored")
        return session
    }

    private suspend fun runBeforeGuestSignIn() {
        val before = beforeGuestSignIn ?: return
        try {
            withTimeoutOrNull(beforeGuestSignInTimeoutMillis) { before() }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Sending guest data before sign-in failed: ${e.javaClass.simpleName}")
        }
    }

    /** One exchange, asked again once on 409 `ACCOUNT_TAKEN_DURING_SIGN_IN` (the second try merges into that account). */
    private suspend fun exchangeOnce(proof: FirebaseProof, firstName: String?, lastName: String?, guestToken: String?): SessionTokens {
        suspend fun exchange() = api.exchangeFirebaseToken(proof.idToken, firstName, lastName, guestToken)
        return try {
            exchange()
        } catch (e: AuthApiException) {
            if (e.statusCode != 409 || e.detail != AuthTokenApi.ACCOUNT_TAKEN_DURING_SIGN_IN) throw e
            Log.i(TAG, "Account taken during sign-in; exchanging once more")
            exchange()
        }
    }

    /** The guest's access token, renewed if need be, or null: a missing one only means nothing is carried over. */
    private suspend fun guestTokenForSignIn(): String? {
        if (!io { prefs.isGuestAccount }) return null
        return try {
            getValidAccessToken()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "No guest token for the sign-in; nothing carried")
            null
        }
    }

    /** The exchange answered for an attempt the person has already left. */
    private fun throwIfLeft(attempt: Int) {
        if (attempt != loginAttempt.get()) throw AuthException("Login was cancelled by user", CANCELLED)
    }

    // ========== Guests ==========

    suspend fun isGuestMode(): Boolean = io { prefs.isGuestMode }

    suspend fun isGuestAccount(): Boolean = io { prefs.isGuestAccount }

    /** Goes on as a guest without an account. */
    suspend fun continueAsGuest() {
        io { prefs.isGuestMode = true }
        setState(SessionState.LocalGuest)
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
            runCatching { io { prefs.currentUserId = guest.userId } }
            setState(SessionState.GuestAccount(guest.userId))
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
        setState(SessionState.LocalGuest)
    }

    /** One readable [AuthException] per failure, carrying no token or number. */
    private fun loginFailure(error: Exception): AuthException = when {
        error is AuthException -> error
        error is FirebaseSignInException && error.isCancelled -> AuthException("Login was cancelled by user", CANCELLED)
        error is FirebaseSignInException && error.code == FirebaseSignInException.NOT_CONFIGURED -> AuthException("Login is not configured", error.code)
        error is FirebaseSignInException -> {
            // The provider's own words, e.g. Google's "[16] Account reauth failed".
            val detail = error.message?.trim().takeUnless { it.isNullOrEmpty() || it == error.code }
            AuthException(if (detail == null) "Sign-in failed (${error.code})" else "Sign-in failed (${error.code}): $detail", error.code)
        }
        // Refused again with names filled in: nothing more the app can add.
        error is ProfileNamesRequiredException -> AuthException("Sign-in was refused (HTTP 422)", "http_422")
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
        const val METHOD_GOOGLE = "google"
        const val METHOD_PHONE = "phone"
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
